<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import {
  AlertCircle,
  CheckCircle2,
  CircleHelp,
  LoaderCircle,
  Plus,
  RefreshCw,
  Save,
  SlidersHorizontal,
  Star,
  Trash2,
  X,
} from '@lucide/vue'
import {
  deleteStudyProfile,
  extractStudyProfileError,
  listStudyProfiles,
  saveStudyProfile,
  setDefaultStudyProfile,
  type QuizScopeSource,
  type StudyProfileDetail,
} from '../api/studyProfiles'

type HelpKey = 'overview' | 'profileCode' | 'scopeSource' | 'topics' | 'techStackRule' | 'explainStyleRule'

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
      '当出题范围来源为「自定义大纲」时，服务端会基于高精度时间戳在全部条目中等概率抽选。',
    ],
  },
  techStackRule: {
    title: '默认技术栈偏好',
    items: [
      '当 AI 解答题目或讲解原理时，将优先遵循此处声明的技术栈约束（例如后端默认 Java 生态、前端默认 Vue 生态）。',
      '留空表示不限定技术栈，由 AI 根据场景选择主流方案。',
    ],
  },
  explainStyleRule: {
    title: '额外讲解风格补充',
    items: [
      '在默认「直觉类比 → 核心机制 → 结构化图解 → 工程落地」四步讲解法基础上追加的个性化要求。',
      '例如强调生产故障排查、源码关键路径或对比表格。',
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

function openHelp(key: HelpKey) {
  activeHelpKey.value = key
}

function closeHelp() {
  activeHelpKey.value = null
}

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

function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && activeHelpKey.value) {
    closeHelp()
  }
}

onMounted(() => {
  window.addEventListener('keydown', handleKeydown)
  void loadProfiles()
})

onUnmounted(() => {
  window.removeEventListener('keydown', handleKeydown)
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
            <button
              type="button"
              class="help-icon-btn"
              aria-label="查看学习画像说明"
              title="查看学习画像说明"
              @click="openHelp('overview')"
            >
              <CircleHelp :size="17" />
            </button>
          </div>
        </div>
        <div class="head-actions">
          <button type="button" class="ghost-btn" :disabled="loading" @click="loadProfiles()">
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

        <form class="profile-editor" @submit.prevent="handleSave">
          <div class="editor-grid">
            <div class="field">
              <div class="label-with-help">
                <label for="profile-code-input">画像标识</label>
                <button type="button" class="help-icon-btn" aria-label="查看画像标识说明" @click="openHelp('profileCode')">
                  <CircleHelp :size="15" />
                </button>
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
              <button type="button" class="help-icon-btn" aria-label="查看出题范围来源说明" @click="openHelp('scopeSource')">
                <CircleHelp :size="15" />
              </button>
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
              <button type="button" class="help-icon-btn" aria-label="查看自定义出题大纲说明" @click="openHelp('topics')">
                <CircleHelp :size="15" />
              </button>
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
              <button type="button" class="help-icon-btn" aria-label="查看默认技术栈偏好说明" @click="openHelp('techStackRule')">
                <CircleHelp :size="15" />
              </button>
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
              <button type="button" class="help-icon-btn" aria-label="查看额外讲解风格说明" @click="openHelp('explainStyleRule')">
                <CircleHelp :size="15" />
              </button>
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
      </div>
    </div>

    <div v-if="activeHelp" class="help-modal-backdrop" role="dialog" aria-modal="true" @click.self="closeHelp">
      <div class="help-modal">
        <div class="help-modal-head">
          <h2>{{ activeHelp.title }}</h2>
          <button type="button" class="help-icon-btn" aria-label="关闭说明" @click="closeHelp">
            <X :size="16" />
          </button>
        </div>
        <ul class="help-modal-list">
          <li v-for="(line, idx) in activeHelp.items" :key="idx">{{ line }}</li>
        </ul>
      </div>
    </div>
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
.help-icon-btn { width: 24px; height: 24px; border-radius: 999px; border: 1px solid #e2e8f0; background: #fff; color: #64748b; display: inline-grid; place-items: center; cursor: pointer; padding: 0; }
.help-icon-btn:hover { color: #2563eb; border-color: #93c5fd; background: #eff6ff; }
.field input[type='text'], .field select, .field textarea { width: 100%; box-sizing: border-box; border: 1px solid #cbd5e1; border-radius: 10px; padding: 9px 11px; font-size: 13px; color: #0f172a; background: #fff; font-family: inherit; }
.field input:disabled { background: #f1f5f9; color: #64748b; }
.field textarea { resize: vertical; line-height: 1.55; }
.editor-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding-top: 4px; }
.checkbox-row { display: inline-flex; align-items: center; gap: 8px; font-size: 13px; color: #334155; cursor: pointer; }
.help-modal-backdrop { position: fixed; inset: 0; background: rgba(15, 23, 42, 0.4); display: grid; place-items: center; padding: 16px; z-index: 60; }
.help-modal { width: min(440px, 100%); background: #fff; border-radius: 14px; border: 1px solid #e2e8f0; padding: 16px 18px; box-shadow: 0 18px 40px rgba(15, 23, 42, 0.16); }
.help-modal-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 10px; }
.help-modal-head h2 { margin: 0; font-size: 15px; color: #0f172a; }
.help-modal-list { margin: 0; padding-left: 18px; display: flex; flex-direction: column; gap: 8px; font-size: 13px; line-height: 1.6; color: #334155; }
.is-spin { animation: spin 0.9s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 820px) {
  .study-layout, .editor-grid { grid-template-columns: 1fr; }
  .study-card { padding: 14px; }
}
</style>
