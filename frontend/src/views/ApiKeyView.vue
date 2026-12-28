<script setup lang="ts">
import {
  AlertCircle,
  ArrowRight,
  CheckCircle2,
  Eye,
  EyeOff,
  KeyRound,
  LoaderCircle,
  LockKeyhole,
  RefreshCw,
  ShieldCheck,
  Trash2,
} from '@lucide/vue'
import axios from 'axios'
import { computed, onActivated, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  clearApiKey,
  getApiKey,
  getApiKeyVerifiedAt,
  maskApiKey,
  saveApiKey,
  touchApiKeyVerifiedAt,
  verifyApiKey,
} from '../api/auth'
import HelpButton from '../components/HelpButton.vue'
import HelpModal from '../components/HelpModal.vue'
import { useCachedRoute } from '../router/useCachedRoute'
import { usePageRefresh } from '../composables/usePageRefresh'

type AuthState = 'checking' | 'authenticated' | 'unauthenticated' | 'verify-error'

const route = useCachedRoute()
const router = useRouter()

const authState = ref<AuthState>('checking')
const savedKeyPreview = ref('')
const verifiedAt = ref<string | null>(null)
const editingKey = ref(false)
const confirmClear = ref(false)
const showHelpModal = ref(false)

const apiKey = ref('')
const showKey = ref(false)
const submitting = ref(false)
const errorMessage = ref('')
const successMessage = ref('')

let statusCheckVersion = 0
let skipNextActivated = false

const hasRedirectTarget = computed(() => {
  const target = route.query.redirect
  return typeof target === 'string' && target.startsWith('/') && !target.startsWith('//') && target.split('?')[0] !== '/api-key'
})

const returnPath = computed(() => (hasRedirectTarget.value ? String(route.query.redirect) : '/'))

const statusBadge = computed(() => {
  if (authState.value === 'authenticated') return { label: '已认证', tone: 'ok' as const }
  if (authState.value === 'checking') return { label: '校验中', tone: 'checking' as const }
  if (authState.value === 'verify-error') return { label: '校验异常', tone: 'warn' as const }
  return { label: '未认证', tone: 'idle' as const }
})

const showForm = computed(() => authState.value === 'unauthenticated' || authState.value === 'verify-error' || editingKey.value)

function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return '—'
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return iso
  return new Intl.DateTimeFormat('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  }).format(date)
}

async function syncAuthStatus(options?: { keepMessages?: boolean }) {
  const version = ++statusCheckVersion
  submitting.value = false
  confirmClear.value = false
  const storedKey = getApiKey().trim()

  if (!options?.keepMessages) {
    errorMessage.value = ''
    successMessage.value = ''
  }

  if (!storedKey) {
    savedKeyPreview.value = ''
    verifiedAt.value = null
    editingKey.value = false
    authState.value = 'unauthenticated'
    return
  }

  savedKeyPreview.value = maskApiKey(storedKey)
  verifiedAt.value = getApiKeyVerifiedAt()
  authState.value = 'checking'

  try {
    await verifyApiKey(storedKey)
    if (version !== statusCheckVersion) return
    verifiedAt.value = touchApiKeyVerifiedAt()
    authState.value = 'authenticated'
  } catch (error) {
    if (version !== statusCheckVersion) return
    if (axios.isAxiosError(error) && (error.response?.status === 401 || error.response?.status === 403)) {
      clearApiKey()
      savedKeyPreview.value = ''
      verifiedAt.value = null
      editingKey.value = false
      confirmClear.value = false
      authState.value = 'unauthenticated'
      errorMessage.value = '当前保存的访问密钥已失效，请重新输入。'
    } else {
      authState.value = 'verify-error'
      errorMessage.value = '无法验证当前已保存的密钥，请检查网络或服务端状态。'
    }
  }
}

async function submitKey() {
  const key = apiKey.value.trim()
  if (!key || submitting.value) return
  const version = ++statusCheckVersion
  submitting.value = true
  confirmClear.value = false
  errorMessage.value = ''
  successMessage.value = ''
  const isReplacing = authState.value === 'authenticated'
  try {
    await verifyApiKey(key)
    if (version !== statusCheckVersion) return
    saveApiKey(key)
    apiKey.value = ''
    showKey.value = false
    savedKeyPreview.value = maskApiKey(key)
    verifiedAt.value = getApiKeyVerifiedAt()
    authState.value = 'authenticated'
    editingKey.value = false
    confirmClear.value = false
    if (hasRedirectTarget.value && !isReplacing) {
      await router.replace(returnPath.value)
      return
    }
    successMessage.value = isReplacing ? '新访问密钥认证成功，已更新保存。' : '认证成功，访问密钥已保存到本机。'
  } catch (error) {
    if (version !== statusCheckVersion) return
    if (axios.isAxiosError(error)) {
      errorMessage.value = error.response?.status === 401 || error.response?.status === 403
        ? '密钥无效，请检查后重试。'
        : '验证失败，请检查网络或服务端状态。'
    } else {
      errorMessage.value = '操作失败，请稍后重试。'
    }
  } finally {
    if (version === statusCheckVersion) {
      submitting.value = false
    }
  }
}

function toggleEditKey() {
  if (submitting.value) return
  editingKey.value = !editingKey.value
  confirmClear.value = false
  errorMessage.value = ''
  apiKey.value = ''
  showKey.value = false
}

function handleClearKey() {
  statusCheckVersion++
  submitting.value = false
  clearApiKey()
  savedKeyPreview.value = ''
  verifiedAt.value = null
  apiKey.value = ''
  showKey.value = false
  editingKey.value = false
  confirmClear.value = false
  errorMessage.value = ''
  successMessage.value = ''
  authState.value = 'unauthenticated'
}

function goToTarget() {
  void router.replace(returnPath.value)
}

async function handlePageRefresh() {
  if (submitting.value) return
  await syncAuthStatus()
}

usePageRefresh(handlePageRefresh)

onMounted(() => {
  skipNextActivated = true
  void syncAuthStatus()
})

onActivated(() => {
  if (skipNextActivated) {
    skipNextActivated = false
    return
  }
  void syncAuthStatus()
})
</script>

<template>
  <section class="api-key-page" aria-labelledby="api-key-title">
    <div class="key-card">
      <header class="card-head">
        <div class="key-icon" :class="`is-${statusBadge.tone}`" aria-hidden="true">
          <ShieldCheck v-if="authState === 'authenticated'" :size="24" :stroke-width="1.9" />
          <LockKeyhole v-else :size="24" :stroke-width="1.9" />
        </div>
        <div class="title-row">
          <h1 id="api-key-title">访问密钥设置</h1>
          <span class="status-pill" :class="`is-${statusBadge.tone}`">{{ statusBadge.label }}</span>
          <HelpButton label="查看访问密钥说明" @click="showHelpModal = true" />
        </div>
      </header>

      <div v-if="successMessage" class="banner is-success" role="status">
        <CheckCircle2 :size="17" aria-hidden="true" />
        <span>{{ successMessage }}</span>
      </div>
      <div v-if="errorMessage" class="banner is-error" role="alert">
        <AlertCircle :size="17" aria-hidden="true" />
        <span>{{ errorMessage }}</span>
      </div>

      <div v-if="authState === 'checking'" class="checking-box" role="status">
        <LoaderCircle :size="20" class="key-spinner" aria-hidden="true" />
        <span>正在验证当前访问密钥状态…</span>
      </div>

      <template v-else>
        <div v-if="authState === 'authenticated'" class="auth-summary">
          <div class="summary-grid">
            <div class="summary-item">
              <span class="summary-label">认证状态</span>
              <strong class="summary-value is-ok">
                <CheckCircle2 :size="15" aria-hidden="true" />
                <span>已通过验证</span>
              </strong>
            </div>
            <div class="summary-item">
              <span class="summary-label">当前密钥</span>
              <strong class="summary-value mono">{{ savedKeyPreview }}</strong>
            </div>
            <div class="summary-item summary-item-full">
              <span class="summary-label">最近验证时间</span>
              <strong class="summary-value">{{ formatDateTime(verifiedAt) }}</strong>
            </div>
          </div>

          <div class="action-bar">
            <button type="button" class="primary-btn" @click="goToTarget">
              <span>{{ hasRedirectTarget ? '继续前往原页面' : '进入知识库' }}</span>
              <ArrowRight :size="16" aria-hidden="true" />
            </button>
            <button type="button" class="secondary-btn" :disabled="submitting" @click="toggleEditKey">
              <KeyRound :size="15" aria-hidden="true" />
              <span>{{ editingKey ? '取消更换' : '更换密钥' }}</span>
            </button>
            <button type="button" class="ghost-btn" :disabled="submitting" @click="syncAuthStatus()">
              <RefreshCw :size="15" aria-hidden="true" />
              <span>重新校验</span>
            </button>
            <button
              v-if="!confirmClear"
              type="button"
              class="danger-ghost-btn"
              :disabled="submitting"
              @click="confirmClear = true"
            >
              <Trash2 :size="15" aria-hidden="true" />
              <span>清除密钥</span>
            </button>
          </div>
        </div>

        <div v-else-if="authState === 'verify-error'" class="auth-summary is-warn">
          <div class="summary-item summary-item-full">
            <span class="summary-label">本机已保存密钥</span>
            <strong class="summary-value mono">{{ savedKeyPreview }}</strong>
          </div>
          <div class="action-bar">
            <button type="button" class="secondary-btn" :disabled="submitting" @click="syncAuthStatus()">
              <RefreshCw :size="15" aria-hidden="true" />
              <span>重新校验</span>
            </button>
            <button
              v-if="!confirmClear"
              type="button"
              class="danger-ghost-btn"
              :disabled="submitting"
              @click="confirmClear = true"
            >
              <Trash2 :size="15" aria-hidden="true" />
              <span>清除密钥</span>
            </button>
          </div>
        </div>

        <div v-if="confirmClear && (authState === 'authenticated' || authState === 'verify-error')" class="confirm-box">
          <span>确认清除本机保存的访问密钥？</span>
          <button type="button" class="danger-btn" :disabled="submitting" @click="handleClearKey">确认清除</button>
          <button type="button" class="ghost-btn" :disabled="submitting" @click="confirmClear = false">取消</button>
        </div>

        <form v-if="showForm" class="key-form" @submit.prevent="submitKey">
          <p v-if="authState !== 'authenticated'" class="key-description">请输入访问密钥以继续。</p>
          <label for="api-key-input">{{ editingKey ? '新 API Key' : 'API Key' }}</label>
          <div class="key-input-row">
            <input
              id="api-key-input"
              v-model="apiKey"
              :type="showKey ? 'text' : 'password'"
              :placeholder="editingKey ? '请输入新的 API Key' : '请输入 API Key'"
              autocomplete="off"
              autocapitalize="off"
              spellcheck="false"
              required
            />
            <button
              type="button"
              class="visibility-button"
              :aria-label="showKey ? '隐藏密钥' : '显示密钥'"
              :aria-pressed="showKey"
              @click="showKey = !showKey"
            >
              <EyeOff v-if="showKey" :size="17" aria-hidden="true" />
              <Eye v-else :size="17" aria-hidden="true" />
              {{ showKey ? '隐藏' : '显示' }}
            </button>
          </div>
          <button class="submit-button" type="submit" :disabled="submitting || !apiKey.trim()">
            <LoaderCircle v-if="submitting" :size="18" class="key-spinner" aria-hidden="true" />
            <ShieldCheck v-else :size="18" aria-hidden="true" />
            {{ submitting ? '正在验证…' : editingKey ? '验证并更新' : '验证并继续' }}
            <ArrowRight v-if="!submitting" :size="17" aria-hidden="true" />
          </button>
        </form>
      </template>
    </div>

    <HelpModal v-model:open="showHelpModal" title="访问密钥说明">
      <ul class="help-list">
        <li>访问密钥验证通过后仅保存在当前设备浏览器本地，请勿在公共设备使用。</li>
        <li>刷新或重新进入本页时，会自动校验本机密钥状态并回显认证结果。</li>
        <li>若密钥在服务端变更或已失效，本页会自动清除失效凭据并提示重新输入。</li>
      </ul>
      <template #footer>
        <button type="button" class="primary-btn" @click="showHelpModal = false">我知道了</button>
      </template>
    </HelpModal>
  </section>
</template>

<style scoped>
.api-key-page { min-height: min(62vh, 520px); display: grid; place-items: center; padding: 12px 0; background: radial-gradient(circle at 50% 15%, #eaf1ff 0%, transparent 58%); }
.key-card { width: min(100%, 480px); padding: 24px 28px; border: 1px solid #dce7f5; border-radius: 16px; background: #fff; box-shadow: 0 16px 44px #1e40af0c, 0 2px 8px #1e293b08; display: flex; flex-direction: column; gap: 16px; }
.card-head { display: flex; align-items: center; gap: 12px; }
.key-icon { display: grid; width: 44px; height: 44px; place-items: center; flex-shrink: 0; border: 1px solid #cfddff; border-radius: 12px; background: linear-gradient(135deg, #eaf2ff, #f0edff); color: #365fcd; }
.key-icon.is-ok { border-color: #bbf7d0; background: linear-gradient(135deg, #dcfce7, #ecfdf5); color: #15803d; }
.key-icon.is-warn { border-color: #fde68a; background: linear-gradient(135deg, #fef3c7, #fffbeb); color: #b45309; }
.title-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; min-width: 0; }
h1 { font-size: 21px; margin: 0; color: #0f172a; }
.status-pill { display: inline-flex; align-items: center; padding: 2px 10px; border-radius: 999px; font-size: 12px; font-weight: 600; background: #f1f5f9; color: #475569; }
.status-pill.is-ok { background: #dcfce7; color: #166534; }
.status-pill.is-checking { background: #eef4ff; color: #1d4ed8; }
.status-pill.is-warn { background: #fef3c7; color: #b45309; }
.banner { display: flex; align-items: flex-start; gap: 8px; padding: 10px 12px; border-radius: 10px; font-size: 13px; line-height: 1.55; }
.banner svg { flex-shrink: 0; margin-top: 2px; }
.banner.is-success { background: #f0fdf4; border: 1px solid #bbf7d0; color: #166534; }
.banner.is-error { background: #fef2f2; border: 1px solid #fecaca; color: #b91c1c; }
.checking-box { display: flex; align-items: center; justify-content: center; gap: 10px; padding: 28px 12px; color: #64748b; font-size: 14px; }
.auth-summary { display: flex; flex-direction: column; gap: 14px; }
.summary-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.summary-item { display: flex; flex-direction: column; gap: 4px; padding: 11px 13px; border: 1px solid #e6edf7; border-radius: 12px; background: #f8fafd; }
.summary-item-full { grid-column: 1 / -1; }
.summary-label { font-size: 12px; color: #64748b; }
.summary-value { display: inline-flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 600; color: #0f172a; word-break: break-all; }
.summary-value.is-ok { color: #15803d; }
.summary-value.mono { font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 13px; }
.action-bar { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.primary-btn, .secondary-btn, .ghost-btn, .danger-ghost-btn, .danger-btn { display: inline-flex; align-items: center; justify-content: center; gap: 6px; min-height: 38px; padding: 8px 13px; border-radius: 10px; font: inherit; font-size: 13.5px; font-weight: 600; cursor: pointer; transition: background .18s, border-color .18s, box-shadow .18s; }
.primary-btn { border: none; background: #2563eb; color: #fff; }
.primary-btn:not(:disabled):hover { background: #1d4ed8; box-shadow: 0 6px 16px rgba(37, 99, 235, .22); }
.secondary-btn { border: 1px solid #cbd5e1; background: #fff; color: #1e293b; }
.secondary-btn:not(:disabled):hover { border-color: #2563eb; color: #1d4ed8; background: #f8fbff; }
.ghost-btn { border: 1px solid #dbe5f3; background: #f8fafd; color: #334155; font-weight: 500; }
.ghost-btn:not(:disabled):hover { background: #eef4ff; color: #1d4ed8; }
.danger-ghost-btn { border: 1px solid #fecaca; background: #fff; color: #b91c1c; }
.danger-ghost-btn:not(:disabled):hover { background: #fef2f2; }
.danger-btn { border: none; background: #dc2626; color: #fff; min-height: 32px; padding: 5px 12px; font-size: 13px; }
.danger-btn:not(:disabled):hover { background: #b91c1c; }
.primary-btn:disabled, .secondary-btn:disabled, .ghost-btn:disabled, .danger-ghost-btn:disabled, .danger-btn:disabled { opacity: 0.58; cursor: not-allowed; }
.confirm-box { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; padding: 8px 10px; border-radius: 10px; background: #fef2f2; border: 1px solid #fecaca; font-size: 13px; color: #991b1b; }
.key-form { display: flex; flex-direction: column; }
.key-description { color: #475569; font-size: 14px; line-height: 1.65; margin: 0 0 14px; }
label { display: block; font-size: 14px; font-weight: 600; color: #334155; margin-bottom: 6px; }
.key-input-row { display: flex; align-items: center; border: 1px solid #cbd5e1; border-radius: 10px; overflow: hidden; background: #fafdff; transition: border-color .2s, box-shadow .2s; }
.key-input-row:focus-within { border-color: #2563eb; box-shadow: 0 0 0 3px rgba(37, 99, 235, .1); }
.key-input-row input { min-width: 0; flex: 1; border: 0; outline: 0; padding: 10px 12px; background: transparent; font: inherit; font-size: 14px; }
.visibility-button { display: inline-flex; align-items: center; gap: 5px; min-height: 36px; border: 0; background: transparent; color: #2563eb; cursor: pointer; padding: 8px 12px; font: inherit; font-size: 13px; white-space: nowrap; }
.visibility-button:hover { background: #eef4ff; }
.submit-button { display: inline-flex; align-items: center; justify-content: center; gap: 8px; width: 100%; min-height: 44px; margin-top: 14px; padding: 10px 14px; background: #2563eb; color: #fff; border: none; border-radius: 10px; font: inherit; font-size: 14px; font-weight: 600; cursor: pointer; transition: background .18s, box-shadow .18s; }
.submit-button:not(:disabled):hover { background: #1d4ed8; box-shadow: 0 6px 18px #2563eb2c; }
.submit-button:disabled { background: #94a3b8; cursor: not-allowed; }
.key-spinner { animation: key-spin 1s linear infinite; }
.help-list { margin: 0; padding-left: 18px; display: grid; gap: 10px; font-size: 13.5px; color: #334155; line-height: 1.65; }
@keyframes key-spin { to { transform: rotate(360deg); } }
@media (max-width: 640px) {
  .api-key-page { min-height: auto; padding: 6px 0; }
  .key-card { padding: 18px 16px; }
  .summary-grid { grid-template-columns: 1fr; }
  h1 { font-size: 19px; }
}
@media (prefers-reduced-motion: reduce) { .key-spinner { animation: none; } }
</style>