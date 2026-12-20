<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  AlertCircle,
  CheckCircle2,
  LoaderCircle,
  Plus,
  RefreshCw,
  Save,
  SlidersHorizontal,
  Star,
  ArrowUpDown,
  RotateCcw,
  Trash2,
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
import {
  extractMcpSetupError,
  getPostQuizActionSettings,
  getQuizPhrasingPreferenceSettings,
  updatePostQuizActionSettings,
  updateQuizPhrasingPreferenceSettings,
} from '../api/mcpSetup'
import HelpButton from '../components/HelpButton.vue'
import HelpModal from '../components/HelpModal.vue'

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
    title: '出题后动作（全局 MCP 设置）',
    items: [
      '用于告诉 AI 在通过 prepare_quiz_question 或 quiz_question 完成出题后要执行的后续动作。',
      '该配置属于全局 MCP 设置，所有学习画像共用一份，与对话中的「我要设置」实时同步。',
      '留空表示无额外动作（保持默认只出题行为）；最多支持 4000 字符，且仍须遵守绝不输出答案的红线。',
    ],
  },
  quizPhrasingPreference: {
    title: '出题表述偏好（全局 MCP 设置）',
    items: [
      '用于告诉 AI 在通过 prepare_quiz_question 或 quiz_question 出题时的语气、题干表达风格或表述习惯。',
      '该配置属于全局 MCP 设置，所有学习画像共用一份，与对话中的「我要设置」实时同步。',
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

function formatProbability(probability: number): string {
  return `${(probability * 100).toFixed(2)}%`
}

function formatDrawnTime(value: string | null): string {
  if (!value) return '—'
  return value.replace('T', ' ').slice(5, 16)
}

async function loadScopeWeights(profileCode = selectedCode.value, scopeSource = form.scopeSource) {
  if (!profileCode || isCreating.value) {
    weightSummary.value = null
    weightsError.value = ''
    return
  }
  const reqId = ++weightRequestSeq
  weightsLoading.value = true
  weightsError.value = ''
  try {
    const data = await getStudyScopeWeights(profileCode, scopeSource)
    if (reqId === weightRequestSeq) {
      weightSummary.value = data
    }
  } catch (err) {
    if (reqId === weightRequestSeq) {
      weightsError.value = extractStudyProfileError(err, '加载出题权重失败。')
    }
  } finally {
    if (reqId === weightRequestSeq) {
      weightsLoading.value = false
    }
  }
}

async function handleResetWeights() {
  if (!selectedCode.value || isCreating.value || weightsResetting.value) return
  if (!window.confirm('确定将当前范围来源下的全部出题权重重置为初始值 1 吗？')) return
  clearNotice()
  weightsResetting.value = true
  weightsError.value = ''
  try {
    weightSummary.value = await resetStudyScopeWeights(selectedCode.value, form.scopeSource)
    successMessage.value = '已重置当前出题范围权重。'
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

function scopeLabel(source: QuizScopeSource): string {
  if (source === 'kb_category') return '知识库分类'
  if (source === 'kb_topic') return '知识库专题'
  return '自定义大纲'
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
  void loadScopeWeights(profile.profileCode, profile.scopeSource)
}

function startCreate() {
  clearNotice()
  isCreating.value = true
  selectedCode.value = ''
  form.profileCode = ''
  form.name = ''
  form.isDefault = false
  form.scopeSource = 'profile'
  form.topicsText = ''
  form.techStackRule = ''
  form.explainStyleRule = ''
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

const postQuizActionLoading = ref(false)
const postQuizActionSaving = ref(false)
const postQuizActionSaved = ref('')
const postQuizActionDraft = ref('')
const postQuizActionError = ref('')
const postQuizActionSuccess = ref('')

async function loadPostQuizAction() {
  postQuizActionLoading.value = true
  postQuizActionError.value = ''
  try {
    const res = await getPostQuizActionSettings()
    postQuizActionSaved.value = res.postQuizAction ?? ''
    postQuizActionDraft.value = res.postQuizAction ?? ''
  } catch (err) {
    postQuizActionError.value = extractMcpSetupError(err, '加载出题后动作设置失败。')
  } finally {
    postQuizActionLoading.value = false
  }
}

async function handleSavePostQuizAction() {
  postQuizActionError.value = ''
  postQuizActionSuccess.value = ''
  if (postQuizActionDraft.value.trim().length > 4000) {
    postQuizActionError.value = '出题后动作不能超过 4000 字符。'
    return
  }
  postQuizActionSaving.value = true
  try {
    const res = await updatePostQuizActionSettings(postQuizActionDraft.value)
    postQuizActionSaved.value = res.postQuizAction ?? ''
    postQuizActionDraft.value = res.postQuizAction ?? ''
    postQuizActionSuccess.value = res.postQuizAction ? '已保存出题后动作设置。' : '已清空出题后动作设置。'
  } catch (err) {
    postQuizActionError.value = extractMcpSetupError(err, '保存出题后动作设置失败。')
  } finally {
    postQuizActionSaving.value = false
  }
}

async function handleClearPostQuizAction() {
  postQuizActionDraft.value = ''
  await handleSavePostQuizAction()
}

const quizPhrasingLoading = ref(false)
const quizPhrasingSaving = ref(false)
const quizPhrasingSaved = ref('')
const quizPhrasingDraft = ref('')
const quizPhrasingError = ref('')
const quizPhrasingSuccess = ref('')

async function loadQuizPhrasingPreference() {
  quizPhrasingLoading.value = true
  quizPhrasingError.value = ''
  try {
    const res = await getQuizPhrasingPreferenceSettings()
    quizPhrasingSaved.value = res.quizPhrasingPreference ?? ''
    quizPhrasingDraft.value = res.quizPhrasingPreference ?? ''
  } catch (err) {
    quizPhrasingError.value = extractMcpSetupError(err, '加载出题表述偏好设置失败。')
  } finally {
    quizPhrasingLoading.value = false
  }
}

async function handleSaveQuizPhrasingPreference() {
  quizPhrasingError.value = ''
  quizPhrasingSuccess.value = ''
  if (quizPhrasingDraft.value.trim().length > 4000) {
    quizPhrasingError.value = '出题表述偏好不能超过 4000 字符。'
    return
  }
  quizPhrasingSaving.value = true
  try {
    const res = await updateQuizPhrasingPreferenceSettings(quizPhrasingDraft.value)
    quizPhrasingSaved.value = res.quizPhrasingPreference ?? ''
    quizPhrasingDraft.value = res.quizPhrasingPreference ?? ''
    quizPhrasingSuccess.value = res.quizPhrasingPreference ? '已保存出题表述偏好设置。' : '已清空出题表述偏好设置。'
  } catch (err) {
    quizPhrasingError.value = extractMcpSetupError(err, '保存出题表述偏好设置失败。')
  } finally {
    quizPhrasingSaving.value = false
  }
}

async function handleClearQuizPhrasingPreference() {
  quizPhrasingDraft.value = ''
  await handleSaveQuizPhrasingPreference()
}

async function refreshAll() {
  await Promise.all([loadProfiles(), loadQuizPhrasingPreference(), loadPostQuizAction()])
}

onMounted(() => {
  void refreshAll()
})
</script>

<template>
  <section class="study-page" aria-labelledby="study-page-title">
    <div class="study-card">
      <header class="page-head">
        <div class="head-title">
          <span class="brand-badge" aria-hidden="true">
            <SlidersHorizontal :size="21" />
          </span>
          <div class="title-row">
            <h1 id="study-page-title">学习与出题画像</h1>
            <HelpButton label="查看学习画像说明" @click="openHelp('overview')" />
          </div>
        </div>
        <div class="head-actions">
          <button type="button" class="ghost-btn" :disabled="loading" @click="refreshAll()">
            <RefreshCw :size="15" :class="{ 'is-spin': loading }" />
            <span>刷新</span>
          </button>
          <button type="button" class="primary-btn" @click="startCreate">
            <Plus :size="15" />
            <span>新建画像</span>
          </button>
        </div>
      </header>

      <div v-if="successMessage" class="banner is-success" role="status">
        <CheckCircle2 :size="17" />
        <span>{{ successMessage }}</span>
      </div>
      <div v-if="errorMessage" class="banner is-error" role="alert">
        <AlertCircle :size="17" />
        <span>{{ errorMessage }}</span>
      </div>

      <div v-if="loading && profiles.length === 0" class="loading-box">
        <LoaderCircle :size="20" class="is-spin" />
        <span>正在加载学习画像…</span>
      </div>

      <div v-else class="study-layout">
        <aside class="profile-list" aria-label="学习画像列表">
          <div
            v-for="item in profiles"
            :key="item.profileCode"
            class="profile-item"
            :class="{ 'is-active': !isCreating && selectedCode === item.profileCode }"
            @click="fillForm(item)"
          >
            <div class="profile-item-top">
              <strong class="profile-name">{{ item.name }}</strong>
              <span v-if="item.isDefault" class="default-pill">默认</span>
            </div>
            <div class="profile-meta">
              <code>{{ item.profileCode }}</code>
              <span>{{ scopeLabel(item.scopeSource) }}</span>
              <span v-if="item.scopeSource === 'profile'">{{ item.topics.length }} 项</span>
            </div>
            <div class="profile-item-actions" @click.stop>
              <button
                v-if="!item.isDefault"
                type="button"
                class="mini-btn"
                :disabled="actingCode === item.profileCode"
                @click="handleSetDefault(item.profileCode)"
              >
                <Star :size="13" />
                <span>设为默认</span>
              </button>
              <button
                type="button"
                class="mini-btn is-danger"
                :disabled="profiles.length <= 1 || actingCode === item.profileCode"
                @click="handleDelete(item)"
              >
                <Trash2 :size="13" />
                <span>删除</span>
              </button>
            </div>
          </div>
        </aside>

        <div class="editor-column">
        <form class="profile-editor" @submit.prevent="handleSave">
          <div class="editor-grid">
            <div class="field">
              <div class="label-with-help">
                <label for="profile-code-input">画像标识</label>
                <HelpButton size="sm" label="查看画像标识说明" @click="openHelp('profileCode')" />
              </div>
              <input
                id="profile-code-input"
                v-model="form.profileCode"
                type="text"
                :disabled="!isCreating"
                placeholder="例如 ai-agent"
                autocomplete="off"
                required
              />
            </div>

            <div class="field">
              <label for="profile-name-input">画像名称</label>
              <input
                id="profile-name-input"
                v-model="form.name"
                type="text"
                placeholder="例如 AI Agent 专项"
                autocomplete="off"
                required
              />
            </div>
          </div>

          <div class="field">
            <div class="label-with-help">
              <label for="scope-source-select">出题范围来源</label>
              <HelpButton size="sm" label="查看出题范围来源说明" @click="openHelp('scopeSource')" />
            </div>
            <select id="scope-source-select" v-model="form.scopeSource">
              <option v-for="opt in SCOPE_OPTIONS" :key="opt.value" :value="opt.value">
                {{ opt.label }}
              </option>
            </select>
          </div>

          <div class="field">
            <div class="label-with-help">
              <label for="topics-textarea">自定义出题大纲（{{ parsedTopics.length }} 项）</label>
              <HelpButton size="sm" label="查看自定义出题大纲说明" @click="openHelp('topics')" />
            </div>
            <textarea
              id="topics-textarea"
              v-model="form.topicsText"
              rows="8"
              placeholder="每行一个方向，例如：Redis"
            />
          </div>

          <div class="field">
            <div class="label-with-help">
              <label for="tech-stack-input">默认技术栈偏好</label>
              <HelpButton size="sm" label="查看默认技术栈偏好说明" @click="openHelp('techStackRule')" />
            </div>
            <textarea
              id="tech-stack-input"
              v-model="form.techStackRule"
              rows="2"
              placeholder="例如：后端默认 Java 生态，前端默认 Vue 生态"
            />
          </div>

          <div class="field">
            <div class="label-with-help">
              <label for="explain-style-input">额外讲解风格补充</label>
              <HelpButton size="sm" label="查看额外讲解风格说明" @click="openHelp('explainStyleRule')" />
            </div>
            <textarea
              id="explain-style-input"
              v-model="form.explainStyleRule"
              rows="2"
              placeholder="可选"
            />
          </div>

          <div class="editor-footer">
            <label class="checkbox-row">
              <input v-model="form.isDefault" type="checkbox" />
              <span>设为默认激活画像</span>
            </label>
            <button type="submit" class="primary-btn" :disabled="saving">
              <LoaderCircle v-if="saving" :size="15" class="is-spin" />
              <Save v-else :size="15" />
              <span>{{ isCreating ? '创建画像' : '保存修改' }}</span>
            </button>
          </div>
        </form>

        <section v-if="!isCreating && selectedCode" class="weight-card" aria-labelledby="weight-panel-title">
          <div class="weight-head">
            <div class="label-with-help">
              <h2 id="weight-panel-title">出题权重分布</h2>
              <HelpButton size="sm" label="查看出题权重说明" @click="openHelp('weights')" />
            </div>
            <div class="weight-actions">
              <button type="button" class="mini-btn" :disabled="weightsLoading" @click="loadScopeWeights()">
                <RefreshCw :size="13" :class="{ 'is-spin': weightsLoading }" />
                <span>刷新</span>
              </button>
              <button
                type="button"
                class="mini-btn is-danger"
                :disabled="weightsResetting || !weightSummary || weightSummary.totalCount === 0"
                @click="handleResetWeights"
              >
                <LoaderCircle v-if="weightsResetting" :size="13" class="is-spin" />
                <RotateCcw v-else :size="13" />
                <span>重置权重</span>
              </button>
            </div>
          </div>

          <div v-if="weightsError" class="banner is-error" role="alert">
            <AlertCircle :size="15" />
            <span>{{ weightsError }}</span>
          </div>

          <div v-if="weightSummary" class="weight-stats">
            <span class="stat-pill">共 {{ weightSummary.totalCount }} 项</span>
            <span class="stat-pill">累计抽题 {{ weightSummary.totalDraws }} 次</span>
            <span v-if="weightSummary.totalCount > 0" class="stat-pill">权重 {{ weightSummary.minWeight }} ~ {{ weightSummary.maxWeight }}</span>
          </div>

          <div v-if="weightSummary && weightSummary.totalCount > 0" class="weight-toolbar">
            <input
              v-model="weightKeyword"
              type="search"
              class="weight-search"
              placeholder="筛选方向"
              aria-label="筛选出题方向"
            />
            <button
              type="button"
              class="mini-btn"
              @click="weightSortOrder = weightSortOrder === 'asc' ? 'desc' : 'asc'"
            >
              <ArrowUpDown :size="13" />
              <span>{{ weightSortOrder === 'asc' ? '低权重优先' : '高权重优先' }}</span>
            </button>
          </div>

          <div v-if="weightsLoading && !weightSummary" class="weight-empty">
            <LoaderCircle :size="16" class="is-spin" />
            <span>加载权重分布…</span>
          </div>
          <div v-else-if="!weightSummary || weightSummary.totalCount === 0" class="weight-empty">
            <span>当前范围暂无条目</span>
          </div>
          <div v-else-if="filteredWeightItems.length === 0" class="weight-empty">
            <span>无匹配方向</span>
          </div>
          <div v-else class="weight-table-wrap">
            <table class="weight-table">
              <thead>
                <tr>
                  <th>方向</th>
                  <th>权重</th>
                  <th>已抽</th>
                  <th>抽中概率</th>
                  <th>最近抽中</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in filteredWeightItems" :key="item.topicName">
                  <td class="col-topic">{{ item.topicName }}</td>
                  <td><span class="weight-badge">{{ item.weight }}</span></td>
                  <td>{{ item.drawCount }}</td>
                  <td class="col-prob">
                    <div class="prob-cell">
                      <span>{{ formatProbability(item.drawProbability) }}</span>
                      <span class="prob-bar">
                        <span
                          class="prob-fill"
                          :style="{ width: `${maxWeightProbability > 0 ? Math.max(4, (item.drawProbability / maxWeightProbability) * 100) : 0}%` }"
                        />
                      </span>
                    </div>
                  </td>
                  <td class="col-time">{{ formatDrawnTime(item.lastDrawnAt) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        </div>
      </div>
    </div>

    <div class="study-card post-quiz-card">
      <header class="post-quiz-head">
        <div class="label-with-help">
          <h2 id="quiz-phrasing-title">出题表述偏好</h2>
          <span class="global-pill">全局 MCP 设置</span>
          <HelpButton size="sm" label="查看出题表述偏好说明" @click="openHelp('quizPhrasingPreference')" />
        </div>
        <span class="char-counter">{{ quizPhrasingDraft.length }} / 4000</span>
      </header>

      <div v-if="quizPhrasingSuccess" class="banner is-success" role="status">
        <CheckCircle2 :size="17" />
        <span>{{ quizPhrasingSuccess }}</span>
      </div>
      <div v-if="quizPhrasingError" class="banner is-error" role="alert">
        <AlertCircle :size="17" />
        <span>{{ quizPhrasingError }}</span>
      </div>

      <form class="post-quiz-form" @submit.prevent="handleSaveQuizPhrasingPreference">
        <div class="field">
          <textarea
            id="quiz-phrasing-textarea"
            v-model="quizPhrasingDraft"
            rows="3"
            maxlength="4000"
            :disabled="quizPhrasingLoading || quizPhrasingSaving"
            placeholder="留空表示无额外偏好"
          />
        </div>
        <div class="post-quiz-footer">
          <button
            type="button"
            class="ghost-btn"
            :disabled="quizPhrasingLoading || quizPhrasingSaving || (!quizPhrasingDraft && !quizPhrasingSaved)"
            @click="handleClearQuizPhrasingPreference"
          >
            <Trash2 :size="14" />
            <span>清空</span>
          </button>
          <button
            type="submit"
            class="primary-btn"
            :disabled="quizPhrasingLoading || quizPhrasingSaving"
          >
            <LoaderCircle v-if="quizPhrasingSaving" :size="15" class="is-spin" />
            <Save v-else :size="15" />
            <span>保存设置</span>
          </button>
        </div>
      </form>
    </div>

    <div class="study-card post-quiz-card">
      <header class="post-quiz-head">
        <div class="label-with-help">
          <h2 id="post-quiz-action-title">出题后动作</h2>
          <span class="global-pill">全局 MCP 设置</span>
          <HelpButton size="sm" label="查看出题后动作说明" @click="openHelp('postQuizAction')" />
        </div>
        <span class="char-counter">{{ postQuizActionDraft.length }} / 4000</span>
      </header>

      <div v-if="postQuizActionSuccess" class="banner is-success" role="status">
        <CheckCircle2 :size="17" />
        <span>{{ postQuizActionSuccess }}</span>
      </div>
      <div v-if="postQuizActionError" class="banner is-error" role="alert">
        <AlertCircle :size="17" />
        <span>{{ postQuizActionError }}</span>
      </div>

      <form class="post-quiz-form" @submit.prevent="handleSavePostQuizAction">
        <div class="field">
          <textarea
            id="post-quiz-action-textarea"
            v-model="postQuizActionDraft"
            rows="3"
            maxlength="4000"
            :disabled="postQuizActionLoading || postQuizActionSaving"
            placeholder="留空表示无额外动作"
          />
        </div>
        <div class="post-quiz-footer">
          <button
            type="button"
            class="ghost-btn"
            :disabled="postQuizActionLoading || postQuizActionSaving || (!postQuizActionDraft && !postQuizActionSaved)"
            @click="handleClearPostQuizAction"
          >
            <Trash2 :size="14" />
            <span>清空</span>
          </button>
          <button
            type="submit"
            class="primary-btn"
            :disabled="postQuizActionLoading || postQuizActionSaving"
          >
            <LoaderCircle v-if="postQuizActionSaving" :size="15" class="is-spin" />
            <Save v-else :size="15" />
            <span>保存设置</span>
          </button>
        </div>
      </form>
    </div>

    <HelpModal v-model:open="helpOpen" :title="activeHelp?.title ?? ''">
      <ul v-if="activeHelp" class="help-modal-list">
        <li v-for="(line, idx) in activeHelp.items" :key="idx">{{ line }}</li>
      </ul>
    </HelpModal>
  </section>
</template>

<style scoped>
.study-page { max-width: 1040px; margin: 0 auto; padding: 6px 0 28px; }
.study-card { background: #fff; border: 1px solid #e2e8f0; border-radius: 16px; padding: 20px; box-shadow: 0 4px 20px rgba(15, 23, 42, 0.04); }
.page-head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 18px; }
.head-title { display: flex; align-items: center; gap: 12px; }
.brand-badge { width: 40px; height: 40px; border-radius: 12px; background: #eff6ff; color: #2563eb; display: grid; place-items: center; }
.title-row { display: flex; align-items: center; gap: 8px; }
.title-row h1 { margin: 0; font-size: 20px; font-weight: 700; color: #0f172a; }
.head-actions { display: flex; align-items: center; gap: 8px; }
.ghost-btn, .primary-btn { display: inline-flex; align-items: center; gap: 6px; padding: 8px 14px; border-radius: 10px; font-size: 13px; font-weight: 600; cursor: pointer; border: 1px solid transparent; }
.ghost-btn { background: #f8fafc; border-color: #e2e8f0; color: #334155; }
.ghost-btn:hover:not(:disabled) { background: #f1f5f9; }
.primary-btn { background: #2563eb; color: #fff; }
.primary-btn:hover:not(:disabled) { background: #1d4ed8; }
.ghost-btn:disabled, .primary-btn:disabled { opacity: 0.6; cursor: not-allowed; }
.banner { display: flex; align-items: center; gap: 8px; padding: 10px 14px; border-radius: 10px; font-size: 13px; margin-bottom: 14px; }
.banner.is-success { background: #ecfdf5; color: #047857; border: 1px solid #a7f3d0; }
.banner.is-error { background: #fef2f2; color: #b91c1c; border: 1px solid #fecaca; }
.loading-box { display: flex; align-items: center; justify-content: center; gap: 8px; padding: 48px 0; color: #64748b; font-size: 14px; }
.study-layout { display: grid; grid-template-columns: 290px 1fr; gap: 18px; align-items: start; }
.profile-list { display: flex; flex-direction: column; gap: 10px; }
.profile-item { border: 1px solid #e2e8f0; border-radius: 12px; padding: 12px; cursor: pointer; transition: border-color 0.15s, background 0.15s; background: #fff; }
.profile-item:hover { border-color: #93c5fd; }
.profile-item.is-active { border-color: #2563eb; background: #f8fbff; }
.profile-item-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 6px; }
.profile-name { font-size: 14px; color: #0f172a; }
.default-pill { font-size: 11px; font-weight: 600; color: #1d4ed8; background: #dbeafe; padding: 2px 8px; border-radius: 999px; }
.profile-meta { display: flex; flex-wrap: wrap; gap: 6px; font-size: 12px; color: #64748b; margin-bottom: 10px; }
.profile-meta code { background: #f1f5f9; padding: 1px 6px; border-radius: 6px; color: #334155; }
.profile-item-actions { display: flex; gap: 6px; }
.mini-btn { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; padding: 4px 8px; border-radius: 8px; border: 1px solid #e2e8f0; background: #fff; color: #334155; cursor: pointer; }
.mini-btn:hover:not(:disabled) { background: #f8fafc; }
.mini-btn.is-danger { color: #dc2626; border-color: #fecaca; }
.mini-btn:disabled { opacity: 0.45; cursor: not-allowed; }
.profile-editor { display: flex; flex-direction: column; gap: 14px; border: 1px solid #e2e8f0; border-radius: 12px; padding: 16px; background: #fcfdff; }
.editor-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.field { display: flex; flex-direction: column; gap: 6px; }
.field label { font-size: 13px; font-weight: 600; color: #1e293b; }
.label-with-help { display: flex; align-items: center; gap: 6px; }
.field input[type='text'], .field select, .field textarea { width: 100%; box-sizing: border-box; border: 1px solid #cbd5e1; border-radius: 10px; padding: 9px 11px; font-size: 13px; color: #0f172a; background: #fff; font-family: inherit; }
.field input:disabled { background: #f1f5f9; color: #64748b; }
.field textarea { resize: vertical; line-height: 1.55; }
.editor-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding-top: 4px; }
.checkbox-row { display: inline-flex; align-items: center; gap: 8px; font-size: 13px; color: #334155; cursor: pointer; }
.post-quiz-card { margin-top: 18px; display: flex; flex-direction: column; gap: 12px; }
.post-quiz-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; flex-wrap: wrap; }
.post-quiz-head h2 { margin: 0; font-size: 16px; color: #0f172a; }
.global-pill { font-size: 11px; padding: 2px 8px; border-radius: 999px; background: #eef2ff; color: #3730a3; font-weight: 600; }
.char-counter { font-size: 12px; color: #64748b; font-variant-numeric: tabular-nums; }
.post-quiz-form { display: flex; flex-direction: column; gap: 12px; }
.post-quiz-footer { display: flex; align-items: center; justify-content: flex-end; gap: 10px; }
.help-modal-list { margin: 0; padding-left: 18px; display: flex; flex-direction: column; gap: 8px; font-size: 13px; line-height: 1.6; color: #334155; }
.is-spin { animation: spin 0.9s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
.editor-column { display: flex; flex-direction: column; gap: 14px; min-width: 0; }
.weight-card { display: flex; flex-direction: column; gap: 12px; border: 1px solid #e2e8f0; border-radius: 12px; padding: 16px; background: #fff; }
.weight-head { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; }
.weight-head h2 { margin: 0; font-size: 15px; font-weight: 700; color: #0f172a; }
.weight-actions { display: flex; align-items: center; gap: 6px; }
.weight-stats { display: flex; flex-wrap: wrap; gap: 6px; }
.stat-pill { font-size: 12px; color: #334155; background: #f1f5f9; padding: 3px 9px; border-radius: 999px; font-weight: 600; }
.weight-toolbar { display: flex; align-items: center; gap: 8px; }
.weight-search { flex: 1; min-width: 0; border: 1px solid #cbd5e1; border-radius: 8px; padding: 6px 10px; font-size: 13px; color: #0f172a; background: #fff; }
.weight-empty { display: flex; align-items: center; justify-content: center; gap: 6px; padding: 20px 0; font-size: 13px; color: #64748b; }
.weight-table-wrap { max-height: 340px; overflow: auto; border: 1px solid #e2e8f0; border-radius: 10px; }
.weight-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.weight-table th, .weight-table td { padding: 8px 10px; text-align: left; border-bottom: 1px solid #f1f5f9; white-space: nowrap; }
.weight-table th { position: sticky; top: 0; background: #f8fafc; color: #475569; font-weight: 600; z-index: 1; }
.weight-table tr:last-child td { border-bottom: none; }
.col-topic { white-space: normal; word-break: break-word; color: #0f172a; font-weight: 500; min-width: 140px; }
.weight-badge { display: inline-block; min-width: 24px; text-align: center; padding: 1px 7px; border-radius: 999px; background: #eff6ff; color: #1d4ed8; font-weight: 700; }
.col-prob { min-width: 120px; }
.prob-cell { display: flex; flex-direction: column; gap: 4px; color: #334155; }
.prob-bar { display: block; width: 100%; height: 5px; border-radius: 999px; background: #e2e8f0; overflow: hidden; }
.prob-fill { display: block; height: 100%; border-radius: 999px; background: #2563eb; }
.col-time { color: #64748b; font-size: 12px; }
@media (max-width: 820px) {
  .study-layout, .editor-grid { grid-template-columns: 1fr; }
  .study-card { padding: 14px; }
}
</style>
