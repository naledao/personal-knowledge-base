<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  AlertCircle,
  CheckCircle2,
  LoaderCircle,
  Plus,
  RefreshCw,
  SlidersHorizontal,
} from '@lucide/vue'
import {
  deleteStudyProfile,
  extractStudyProfileError,
  getStudyScopeWeights,
  listStudyProfiles,
  resetStudyScopeWeights,
  saveStudyProfile,
  setDefaultStudyProfile,
  type QuizScopeSource,
  type StudyProfileDetail,
  type StudyScopeWeightSummary,
} from '../api/studyProfiles'
import '../components/study-profiles/workspace.css'
import ProfileSwitch from '../components/study-profiles/ProfileSwitch.vue'
import ProfileConfig from '../components/study-profiles/ProfileConfig.vue'
import ProfileWeights from '../components/study-profiles/ProfileWeights.vue'
import HelpButton from '../components/HelpButton.vue'
import HelpModal from '../components/HelpModal.vue'
import { usePageRefresh } from '../composables/usePageRefresh'

type HelpKey = 'overview' | 'profileCode' | 'scopeSource' | 'topics' | 'techStackRule' | 'explainStyleRule' | 'weights' | 'postQuizAction' | 'quizPhrasingPreference'

const HELP_CONTENT: Record<HelpKey, { title: string; items: string[] }> = {
  overview: {
    title: '学习与出题画像说明',
    items: [
      '学习画像用于配置 MCP 出题（prepare_quiz_question）与解答（get_answer_explain_rules）的默认范围、技术栈偏好和讲解风格。',
      '可维护多套画像（如 Java 面试、AI 工程、通用知识库等），并随时切换默认激活画像。',
      '配置持久化存储在数据库中，MCP 客户端与网页端实时共享同一份配置。',
    ],
  },
  profileCode: {
    title: '画像标识（profileCode）',
    items: [
      '用于在 MCP 工具调用中指定画像的唯一编码，仅允许字母、数字、连字符（-）和下划线（_），需以字母或数字开头。',
      '例如：java-fullstack-interview、ai-agent、general。创建后不可更改标识。',
    ],
  },
  scopeSource: {
    title: '出题范围来源',
    items: [
      '自定义大纲（profile）：从下方维护的自定义大纲条目中随机抽选考察方向。',
      '知识库分类（kb_category）：直接从当前知识库已有的一级分类名称中随机抽选。',
      '知识库专题（kb_topic）：直接从当前知识库已有的专题标题中随机抽选。',
    ],
  },
  topics: {
    title: '自定义出题大纲',
    items: [
      '每行输入一个考察方向或知识点名称，保存时会自动去除空行和重复项。',
      '当出题范围来源为「自定义大纲」时，全部条目初始权重均为 1；每抽中一次权重加 1，权重越小抽中概率越大。',
    ],
  },
  techStackRule: {
    title: '默认技术栈偏好',
    items: [
      '当 AI 解答题目或讲解原理时，将优先遵循此处声明的技术栈约束（例如后端默认 Java 生态、前端默认 Vue 生态）。',
      '留空表示不限定技术栈，由 AI 根据场景选择主流方案。',
    ],
  },
  weights: {
    title: '出题权重与抽中概率说明',
    items: [
      '出题范围内的每一项初始权重统一为 1，初始阶段所有方向抽中概率完全一致。',
      '每抽中一次某个方向（含用户手动指定且命中当前范围），该方向权重加 1、累计抽中次数加 1。',
      '抽中概率采用相对平方反比（方案 B）：以当前最小权重为基准计算差值 Δ，得分 = 1 / (1 + min(Δ, 10))²，权重越小的方向抽中概率越高。',
      '点击「重置权重」可将当前范围来源下的全部条目恢复为初始权重 1，开启新一轮均匀复习。',
    ],
  },
  explainStyleRule: {
    title: '额外讲解风格补充',
    items: [
      '在默认「直觉类比 → 核心机制 → 结构化图解 → 工程落地」四步讲解法基础上追加的个性化要求。',
      '例如强调生产故障排查、源码关键路径或对比表格。',
    ],
  },
  postQuizAction: {
    title: '出题后动作',
    items: [
      '用于告诉 AI 在通过 prepare_quiz_question 或 quiz_question 完成出题后要执行的后续动作。',
      '随当前画像保存，与对话中的「我要设置」实时同步。',
      '留空表示无额外动作（保持默认只出题行为）；最多支持 4000 字符，且仍须遵守绝不输出答案的红线。',
    ],
  },
  quizPhrasingPreference: {
    title: '出题表述偏好',
    items: [
      '用于告诉 AI 在通过 prepare_quiz_question 或 quiz_question 出题时的语气、题干表达风格或表述习惯。',
      '随当前画像保存，与对话中的「我要设置」实时同步。',
      '留空表示无额外偏好（按默认出题规范执行）；最多支持 4000 字符，且仍须遵守绝不输出答案的红线。',
    ],
  },
}

const SCOPE_OPTIONS: { value: QuizScopeSource; label: string }[] = [
  { value: 'profile', label: '自定义大纲 (profile)' },
  { value: 'kb_category', label: '知识库分类 (kb_category)' },
  { value: 'kb_topic', label: '知识库专题 (kb_topic)' },
]

const profiles = ref<StudyProfileDetail[]>([])
const loading = ref(false)
const saving = ref(false)
const actingCode = ref<string | null>(null)
const isCreating = ref(false)
const selectedCode = ref<string>('')
const successMessage = ref('')
const errorMessage = ref('')
const activeHelpKey = ref<HelpKey | null>(null)
const weightSummary = ref<StudyScopeWeightSummary | null>(null)
const weightsLoading = ref(false)
const weightsResetting = ref(false)
const weightsError = ref('')
const weightsSuccess = ref('')
const weightKeyword = ref('')
const weightSortOrder = ref<'asc' | 'desc'>('asc')
let weightRequestSeq = 0

const form = reactive({
  profileCode: '',
  name: '',
  isDefault: false,
  scopeSource: 'profile' as QuizScopeSource,
  topicsText: '',
  techStackRule: '',
  explainStyleRule: '',
  quizPhrasingPreference: '',
  postQuizAction: '',
})

const parsedTopics = computed(() => {
  const seen = new Set<string>()
  const result: string[] = []
  for (const rawLine of form.topicsText.split(/\r?\n/)) {
    const trimmed = rawLine.trim()
    if (trimmed && !seen.has(trimmed)) {
      seen.add(trimmed)
      result.push(trimmed)
    }
  }
  return result
})

const activeHelp = computed(() => (activeHelpKey.value ? HELP_CONTENT[activeHelpKey.value] : null))

const filteredWeightItems = computed(() => {
  const items = weightSummary.value?.items ?? []
  const q = weightKeyword.value.trim().toLowerCase()
  const matched = q ? items.filter((item) => item.topicName.toLowerCase().includes(q)) : [...items]
  if (weightSortOrder.value === 'desc') {
    return matched.sort((a, b) => b.weight - a.weight || b.drawCount - a.drawCount)
  }
  return matched.sort((a, b) => a.weight - b.weight || b.drawProbability - a.drawProbability)
})

const maxWeightProbability = computed(() => {
  const items = weightSummary.value?.items ?? []
  return items.reduce((max, item) => Math.max(max, item.drawProbability), 0)
})

async function loadScopeWeights(profileCode = selectedCode.value, scopeSource = form.scopeSource, refreshTopics = false) {
  weightsSuccess.value = ''
  if (!profileCode || isCreating.value) {
    weightSummary.value = null
    weightsError.value = ''
    return
  }
  const reqId = ++weightRequestSeq
  weightsLoading.value = true
  weightsError.value = ''
  try {
    const [data, latestProfiles] = await Promise.all([
      getStudyScopeWeights(profileCode, scopeSource),
      refreshTopics ? listStudyProfiles() : null,
    ])
    if (reqId !== weightRequestSeq || selectedCode.value !== profileCode || form.scopeSource !== scopeSource) return
    if (latestProfiles) {
      const latest = latestProfiles.find((profile) => profile.profileCode === profileCode)
      const cached = profiles.value.find((profile) => profile.profileCode === profileCode)
      if (!latest || !cached) {
        weightsError.value = '当前画像不存在，请刷新画像列表。'
        return
      }
      const latestText = latest.topics.join('\n')
      // 在请求返回后比较，保护刷新期间输入的内容。缓存只更新大纲，作为下次比较的基准。
      const edited = form.topicsText !== cached.topics.join('\n')
      if (form.topicsText !== latestText && (!edited || window.confirm('自定义出题大纲有未保存的修改，是否用服务端最新大纲覆盖？'))) {
        form.topicsText = latestText
      }
      cached.topics = latest.topics
    }
    weightSummary.value = data
  } catch (err) {
    if (reqId === weightRequestSeq) {
      weightsError.value = extractStudyProfileError(err, refreshTopics ? '刷新大纲和出题权重失败。' : '加载出题权重失败。')
    }
  } finally {
    if (reqId === weightRequestSeq) {
      weightsLoading.value = false
    }
  }
}

async function handleResetWeights() {
  if (!selectedCode.value || isCreating.value || weightsResetting.value || weightsLoading.value) return
  if (!window.confirm('确定将当前范围来源下的全部出题权重重置为初始值 1 吗？')) return
  clearNotice()
  weightsSuccess.value = ''
  weightsResetting.value = true
  weightsError.value = ''
  try {
    weightSummary.value = await resetStudyScopeWeights(selectedCode.value, form.scopeSource)
    weightsSuccess.value = '已重置当前出题范围权重。'
  } catch (err) {
    weightsError.value = extractStudyProfileError(err, '重置出题权重失败。')
  } finally {
    weightsResetting.value = false
  }
}

function openHelp(key: HelpKey) {
  activeHelpKey.value = key
}

/** 帮助弹窗开关状态，关闭时清空当前帮助键 */
const helpOpen = computed({
  get: () => activeHelpKey.value !== null,
  set: (open: boolean) => {
    if (!open) activeHelpKey.value = null
  },
})

function clearNotice() {
  successMessage.value = ''
  errorMessage.value = ''
}

function fillForm(profile: StudyProfileDetail) {
  isCreating.value = false
  selectedCode.value = profile.profileCode
  form.profileCode = profile.profileCode
  form.name = profile.name
  form.isDefault = profile.isDefault
  form.scopeSource = profile.scopeSource
  form.topicsText = profile.topics.join('\n')
  form.techStackRule = profile.techStackRule
  form.explainStyleRule = profile.explainStyleRule
  form.quizPhrasingPreference = profile.quizPhrasingPreference ?? ''
  form.postQuizAction = profile.postQuizAction ?? ''
  void loadScopeWeights(profile.profileCode, profile.scopeSource)
}

function selectProfile(profile: StudyProfileDetail) {
  if (!isCreating.value && selectedCode.value === profile.profileCode) return
  clearNotice()
  fillForm(profile)
}

function startCreate() {
  clearNotice()
  ++weightRequestSeq
  weightsLoading.value = false
  isCreating.value = true
  selectedCode.value = ''
  form.profileCode = ''
  form.name = ''
  form.isDefault = false
  form.scopeSource = 'profile'
  form.topicsText = ''
  form.techStackRule = ''
  form.explainStyleRule = ''
  form.quizPhrasingPreference = ''
  form.postQuizAction = ''
  weightSummary.value = null
  weightsError.value = ''
}

async function loadProfiles(preferredCode?: string) {
  loading.value = true
  errorMessage.value = ''
  try {
    const list = await listStudyProfiles()
    profiles.value = list
    const target =
      (preferredCode && list.find((p) => p.profileCode === preferredCode)) ||
      (selectedCode.value && list.find((p) => p.profileCode === selectedCode.value)) ||
      list.find((p) => p.isDefault) ||
      list[0]
    if (target) {
      fillForm(target)
    }
  } catch (err) {
    errorMessage.value = extractStudyProfileError(err, '加载学习画像失败。')
  } finally {
    loading.value = false
  }
}

async function handleSave() {
  clearNotice()
  const code = form.profileCode.trim()
  const name = form.name.trim()
  if (!code) {
    errorMessage.value = '请填写画像标识。'
    return
  }
  if (!name) {
    errorMessage.value = '请填写画像名称。'
    return
  }
  saving.value = true
  try {
    const saved = await saveStudyProfile(code, {
      name,
      isDefault: form.isDefault,
      scopeSource: form.scopeSource,
      topics: parsedTopics.value,
      techStackRule: form.techStackRule.trim(),
      explainStyleRule: form.explainStyleRule.trim(),
      quizPhrasingPreference: form.quizPhrasingPreference.trim(),
      postQuizAction: form.postQuizAction.trim(),
    })
    successMessage.value = `已保存画像「${saved.name}」。`
    await loadProfiles(saved.profileCode)
  } catch (err) {
    errorMessage.value = extractStudyProfileError(err, '保存学习画像失败。')
  } finally {
    saving.value = false
  }
}

async function handleSetDefault(profileCode: string) {
  clearNotice()
  actingCode.value = profileCode
  try {
    const updated = await setDefaultStudyProfile(profileCode)
    successMessage.value = `已将「${updated.name}」设为默认激活画像。`
    await loadProfiles(updated.profileCode)
  } catch (err) {
    errorMessage.value = extractStudyProfileError(err, '切换默认画像失败。')
  } finally {
    actingCode.value = null
  }
}

async function handleDelete(profile: StudyProfileDetail) {
  clearNotice()
  if (profiles.value.length <= 1) return
  if (!window.confirm(`确定删除学习画像「${profile.name}」吗？`)) return
  actingCode.value = profile.profileCode
  try {
    await deleteStudyProfile(profile.profileCode)
    successMessage.value = `已删除画像「${profile.name}」。`
    selectedCode.value = ''
    await loadProfiles()
  } catch (err) {
    errorMessage.value = extractStudyProfileError(err, '删除学习画像失败。')
  } finally {
    actingCode.value = null
  }
}

watch(
  () => form.scopeSource,
  (nextSource) => {
    if (!isCreating.value && selectedCode.value) {
      void loadScopeWeights(selectedCode.value, nextSource)
    }
  },
)

function isFormDirty(cached: StudyProfileDetail | undefined): boolean {
  if (!cached) return false
  return (
    form.name !== cached.name ||
    form.isDefault !== cached.isDefault ||
    form.scopeSource !== cached.scopeSource ||
    form.topicsText !== cached.topics.join('\n') ||
    form.techStackRule !== cached.techStackRule ||
    form.explainStyleRule !== cached.explainStyleRule ||
    form.quizPhrasingPreference !== (cached.quizPhrasingPreference ?? '') ||
    form.postQuizAction !== (cached.postQuizAction ?? '')
  )
}

function mergeProfileIntoForm(cached: StudyProfileDetail, latest: StudyProfileDetail) {
  if (form.name === cached.name) form.name = latest.name
  if (form.isDefault === cached.isDefault) form.isDefault = latest.isDefault
  if (form.scopeSource === cached.scopeSource) form.scopeSource = latest.scopeSource
  if (form.topicsText === cached.topics.join('\n')) form.topicsText = latest.topics.join('\n')
  if (form.techStackRule === cached.techStackRule) form.techStackRule = latest.techStackRule
  if (form.explainStyleRule === cached.explainStyleRule) form.explainStyleRule = latest.explainStyleRule
  if (form.quizPhrasingPreference === (cached.quizPhrasingPreference ?? '')) {
    form.quizPhrasingPreference = latest.quizPhrasingPreference ?? ''
  }
  if (form.postQuizAction === (cached.postQuizAction ?? '')) {
    form.postQuizAction = latest.postQuizAction ?? ''
  }
}

async function handlePageRefresh() {
  if (loading.value || saving.value || actingCode.value !== null || weightsResetting.value) return
  if (profiles.value.length === 0 && !isCreating.value) {
    await loadProfiles()
    return
  }
  const prevSelectedCode = selectedCode.value
  const wasCreating = isCreating.value
  const prevProfiles = profiles.value
  const cached = prevProfiles.find((profile) => profile.profileCode === prevSelectedCode)
  const latestList = await listStudyProfiles()
  // 若请求在途期间发生写操作、重新加载或列表对象已被替换，丢弃本次结果。
  if (loading.value || saving.value || actingCode.value !== null || weightsResetting.value || profiles.value !== prevProfiles) return
  profiles.value = latestList
  // 新建中或用户已切换画像时，仅更新列表，不覆盖当前表单。
  if (wasCreating || isCreating.value || selectedCode.value !== prevSelectedCode) return
  if (!prevSelectedCode) {
    const fallback = latestList.find((p) => p.isDefault) || latestList[0]
    if (fallback) fillForm(fallback)
    return
  }
  const latest = latestList.find((profile) => profile.profileCode === prevSelectedCode)
  if (!latest) {
    if (isFormDirty(cached)) {
      errorMessage.value = '当前画像已在别处删除，已保留当前未保存内容。'
    } else {
      const fallback = latestList.find((p) => p.isDefault) || latestList[0]
      if (fallback) fillForm(fallback)
    }
    return
  }
  if (cached) {
    mergeProfileIntoForm(cached, latest)
  }
  const targetScope = form.scopeSource
  const reqId = ++weightRequestSeq
  const data = await getStudyScopeWeights(prevSelectedCode, targetScope)
  if (reqId === weightRequestSeq && !isCreating.value && selectedCode.value === prevSelectedCode && form.scopeSource === targetScope) {
    weightSummary.value = data
    weightsError.value = ''
  }
}

async function refreshAll() {
  await loadProfiles()
}

usePageRefresh(handlePageRefresh)

onMounted(() => {
  void refreshAll()
})
</script>

<template>
  <section class="study-page" aria-labelledby="study-page-title">
    <header class="page-head">
      <div class="head-title"><span class="brand-badge" aria-hidden="true"><SlidersHorizontal :size="21" /></span><div class="title-row"><h1 id="study-page-title">学习与出题画像</h1><HelpButton label="查看学习画像说明" @click="openHelp('overview')" /></div></div>
      <div class="head-actions">
        <button type="button" class="ghost-btn" :disabled="loading" @click="refreshAll()"><RefreshCw :size="15" :class="{ 'is-spin': loading }" />刷新</button>
        <button type="button" class="ghost-btn" @click="startCreate"><Plus :size="15" />新建画像</button>
      </div>
    </header>
    <div class="study-card">
      <div v-if="loading && profiles.length === 0 && !isCreating" class="loading-box"><LoaderCircle :size="20" class="is-spin" />正在加载学习画像…</div>
      <div v-else-if="profiles.length === 0 && !isCreating" class="profile-empty">
        <div v-if="errorMessage" class="banner is-error" role="alert"><AlertCircle :size="17" />{{ errorMessage }}</div>
        <div v-else class="weight-empty">暂无学习画像</div>
        <div class="head-actions">
          <button type="button" class="ghost-btn" @click="loadProfiles()"><RefreshCw :size="15" />重试</button>
          <button type="button" class="primary-btn" @click="startCreate"><Plus :size="15" />新建画像</button>
        </div>
      </div>
      <template v-else>
        <ProfileSwitch :profiles="profiles" :selected-code="selectedCode" :is-creating="isCreating" :acting-code="actingCode" @select="selectProfile" @set-default="handleSetDefault" @remove="handleDelete" />
        <div class="study-layout">
          <div class="config-column">
            <ProfileConfig v-model:profile-code="form.profileCode" v-model:name="form.name" v-model:is-default="form.isDefault" v-model:scope-source="form.scopeSource" v-model:topics-text="form.topicsText" v-model:tech-stack-rule="form.techStackRule" v-model:explain-style-rule="form.explainStyleRule" v-model:quiz-phrasing-preference="form.quizPhrasingPreference" v-model:post-quiz-action="form.postQuizAction" :is-creating="isCreating" :saving="saving" :parsed-topics="parsedTopics" :scope-options="SCOPE_OPTIONS" @save="handleSave" @help="openHelp" />
            <div v-if="successMessage" class="banner is-success" role="status"><CheckCircle2 :size="17" />{{ successMessage }}</div>
            <div v-if="errorMessage" class="banner is-error" role="alert"><AlertCircle :size="17" />{{ errorMessage }}</div>
          </div>
          <ProfileWeights v-if="!isCreating && selectedCode" v-model:keyword="weightKeyword" v-model:sort-order="weightSortOrder" :weight-summary="weightSummary" :weights-loading="weightsLoading" :weights-resetting="weightsResetting" :weights-error="weightsError" :weights-success="weightsSuccess" :filtered-weight-items="filteredWeightItems" :max-weight-probability="maxWeightProbability" @refresh="loadScopeWeights(selectedCode, form.scopeSource, true)" @reset="handleResetWeights" @help="openHelp" />
          <section v-else class="weight-card"><h2 class="panel-title">出题权重分布</h2><div class="weight-empty">暂无权重数据</div></section>
        </div>
      </template>
    </div>
    <HelpModal v-model:open="helpOpen" :title="activeHelp?.title ?? ''"><ul v-if="activeHelp" class="study-profile-help-list"><li v-for="(line, idx) in activeHelp.items" :key="idx">{{ line }}</li></ul></HelpModal>
  </section>
</template>
