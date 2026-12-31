<script setup lang="ts">
import {
  AlertCircle,
  CheckCircle2,
  Cloud,
  CloudOff,
  Download,
  ExternalLink,
  Eye,
  EyeOff,
  FileText,
  FolderCheck,
  FolderOpen,
  LoaderCircle,
  Plug,
  RefreshCw,
  Save,
  Unlink,
} from '@lucide/vue'
import { computed, onMounted, reactive, ref } from 'vue'
import {
  disconnectJianguoyun,
  downloadJianguoyunFile,
  extractJianguoyunError,
  getJianguoyunStatus,
  listJianguoyunFiles,
  saveJianguoyunConfig,
  testJianguoyunConnection,
  type JianguoyunAuthStatus,
  type JianguoyunConnectionCheckResult,
  type JianguoyunDirectoryListing,
  type JianguoyunRemoteFile,
} from '../api/jianguoyun'
import HelpButton from '../components/HelpButton.vue'
import HelpModal from '../components/HelpModal.vue'
import { usePageRefresh } from '../composables/usePageRefresh'

const JIANGUOYUN_PORTAL_URL = 'https://www.jianguoyun.com/'

const status = ref<JianguoyunAuthStatus | null>(null)
const checkResult = ref<JianguoyunConnectionCheckResult | null>(null)
const loading = ref(true)
const testing = ref(false)
const saving = ref(false)
const disconnecting = ref(false)
const confirmDisconnect = ref(false)
const showPassword = ref(false)
const showGuideModal = ref(false)
const showInfoModal = ref(false)
const showFilesHelpModal = ref(false)
const directoryListing = ref<JianguoyunDirectoryListing | null>(null)
const filesLoading = ref(false)
const filesError = ref('')
const downloadError = ref('')
const downloadingPaths = reactive<Record<string, boolean>>({})
let filesRequestSeq = 0
const errorMessage = ref('')
const successMessage = ref('')

const form = reactive({
  serverUrl: 'https://dav.jianguoyun.com/dav/',
  username: '',
  appPassword: '',
  basePath: '/我的坚果云/knowledge-interview',
})

const statusBadge = computed(() => {
  if (status.value?.connected) {
    return { label: '已连接', tone: 'ok' as const }
  }
  return { label: '未连接', tone: 'idle' as const }
})

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  if (bytes < 1024 * 1024 * 1024) return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
  return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`
}

function resetRemoteFiles() {
  filesRequestSeq++
  directoryListing.value = null
  filesError.value = ''
  downloadError.value = ''
  Object.keys(downloadingPaths).forEach((key) => { delete downloadingPaths[key] })
  filesLoading.value = false
}

async function loadRemoteFiles() {
  if (!status.value?.connected) {
    resetRemoteFiles()
    return
  }
  const seq = ++filesRequestSeq
  filesLoading.value = true
  filesError.value = ''
  downloadError.value = ''
  try {
    const listing = await listJianguoyunFiles()
    if (seq !== filesRequestSeq || !status.value?.connected) return
    directoryListing.value = listing
  } catch (err) {
    if (seq !== filesRequestSeq || !status.value?.connected) return
    directoryListing.value = null
    filesError.value = extractJianguoyunError(err, '无法读取坚果云工作目录文件。')
  } finally {
    if (seq === filesRequestSeq) {
      filesLoading.value = false
    }
  }
}
async function handleDownloadFile(file: JianguoyunRemoteFile) {
  if (downloadingPaths[file.remotePath]) return
  downloadError.value = ''
  downloadingPaths[file.remotePath] = true
  try {
    await downloadJianguoyunFile(file.relativePath, file.fileName)
  } catch (err) {
    downloadError.value = extractJianguoyunError(err, `下载文件 ${file.fileName} 失败。`)
  } finally {
    delete downloadingPaths[file.remotePath]
  }
}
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

function applyStatusToForm(data: JianguoyunAuthStatus) {
  form.serverUrl = data.serverUrl || 'https://dav.jianguoyun.com/dav/'
  form.username = data.username || ''
  form.appPassword = ''
  form.basePath = data.basePath || '/我的坚果云/knowledge-interview'
}

function mergeStatusIntoForm(prev: JianguoyunAuthStatus, next: JianguoyunAuthStatus) {
  const defaultServer = 'https://dav.jianguoyun.com/dav/'
  const defaultBase = '/我的坚果云/knowledge-interview'
  if (form.serverUrl === (prev.serverUrl || defaultServer)) {
    form.serverUrl = next.serverUrl || defaultServer
  }
  if (form.username === (prev.username || '')) {
    form.username = next.username || ''
  }
  if (form.basePath === (prev.basePath || defaultBase)) {
    form.basePath = next.basePath || defaultBase
  }
}

async function handlePageRefresh() {
  if (loading.value || testing.value || saving.value || disconnecting.value) return
  if (!status.value || errorMessage.value) {
    await loadStatus(false)
    return
  }
  const prevStatus = status.value
  const data = await getJianguoyunStatus()
  if (testing.value || saving.value || disconnecting.value || status.value !== prevStatus) return
  mergeStatusIntoForm(prevStatus, data)
  status.value = data
  errorMessage.value = ''
  if (data.connected) {
    await loadRemoteFiles()
  } else {
    resetRemoteFiles()
  }
}

async function loadStatus(silent = false) {
  if (!silent) {
    loading.value = true
    errorMessage.value = ''
  }
  try {
    const data = await getJianguoyunStatus()
    status.value = data
    if (!silent) {
      applyStatusToForm(data)
      if (data.connected) {
        void loadRemoteFiles()
      } else {
        resetRemoteFiles()
      }
    }
  } catch (err) {
    errorMessage.value = extractJianguoyunError(err, '无法获取坚果云认证状态。')
  } finally {
    loading.value = false
  }
}

function buildPayload() {
  return {
    serverUrl: form.serverUrl.trim() || 'https://dav.jianguoyun.com/dav/',
    username: form.username.trim(),
    appPassword: form.appPassword.trim(),
    basePath: form.basePath.trim() || '/我的坚果云/knowledge-interview',
  }
}

function validateForm(requirePassword: boolean): string | null {
  if (!form.username.trim()) {
    return '请填写坚果云账号邮箱。'
  }
  if (requirePassword && !form.appPassword.trim()) {
    return '请填写坚果云第三方应用密码（非登录密码）。'
  }
  return null
}

async function handleTestConnection() {
  if (testing.value || saving.value) return
  errorMessage.value = ''
  successMessage.value = ''
  const validationError = validateForm(!status.value?.hasAppPassword)
  if (validationError) {
    errorMessage.value = validationError
    return
  }
  testing.value = true
  try {
    const result = await testJianguoyunConnection(buildPayload())
    checkResult.value = result
    successMessage.value = result.message
    if (status.value?.connected) {
      await loadStatus(true)
    }
  } catch (err) {
    checkResult.value = null
    errorMessage.value = extractJianguoyunError(err, '坚果云连接测试失败。')
  } finally {
    testing.value = false
  }
}

async function handleSaveAndConnect() {
  if (saving.value || testing.value) return
  errorMessage.value = ''
  successMessage.value = ''
  confirmDisconnect.value = false
  const validationError = validateForm(!status.value?.hasAppPassword)
  if (validationError) {
    errorMessage.value = validationError
    return
  }
  saving.value = true
  try {
    const res = await saveJianguoyunConfig(buildPayload())
    status.value = res.status
    checkResult.value = res.verification
    applyStatusToForm(res.status)
    if (res.status.connected) {
      void loadRemoteFiles()
    } else {
      resetRemoteFiles()
    }
    successMessage.value = res.verification.message || '坚果云认证成功，配置已保存到数据库。'
  } catch (err) {
    errorMessage.value = extractJianguoyunError(err, '保存坚果云配置失败。')
  } finally {
    saving.value = false
  }
}

async function handleDisconnect() {
  if (disconnecting.value) return
  disconnecting.value = true
  errorMessage.value = ''
  successMessage.value = ''
  try {
    await disconnectJianguoyun()
    confirmDisconnect.value = false
    checkResult.value = null
    resetRemoteFiles()
    await loadStatus()
    successMessage.value = '已断开坚果云连接并清除数据库中的凭据。'
  } catch (err) {
    errorMessage.value = extractJianguoyunError(err, '断开坚果云连接失败。')
  } finally {
    disconnecting.value = false
  }
}

usePageRefresh(handlePageRefresh)

onMounted(() => {
  void loadStatus()
})
</script>

<template>
  <section class="jgy-page">
    <div class="jgy-layout" :class="{ 'has-files': status?.connected }">
      <div class="jgy-card jgy-config-card">
        <header class="card-head">
          <div class="head-title">
            <span class="brand-badge" :class="`is-${statusBadge.tone}`" aria-hidden="true">
              <Cloud v-if="status?.connected" :size="20" />
              <CloudOff v-else :size="20" />
            </span>
            <div class="title-row">
              <h1>坚果云 WebDAV 认证</h1>
              <span class="status-pill" :class="`is-${statusBadge.tone}`">{{ statusBadge.label }}</span>
              <HelpButton label="查看坚果云认证说明" @click="showInfoModal = true" />
            </div>
          </div>
          <button type="button" class="ghost-btn head-refresh-btn" :disabled="loading" @click="loadStatus()">
            <RefreshCw :size="14" :class="{ 'is-spin': loading }" />
            <span>刷新状态</span>
          </button>
        </header>

        <div v-if="successMessage" class="banner is-success" role="status">
          <CheckCircle2 :size="17" />
          <span>{{ successMessage }}</span>
        </div>
        <div v-if="errorMessage" class="banner is-error" role="alert">
          <AlertCircle :size="17" />
          <span>{{ errorMessage }}</span>
        </div>

        <div v-if="loading && !status" class="loading-box">
          <LoaderCircle :size="20" class="is-spin" />
          <span>正在查询坚果云连接状态…</span>
        </div>

        <template v-else>
          <div v-if="status?.connected" class="account-grid">
            <div class="info-item">
              <span class="info-label">已绑定账号</span>
              <strong class="info-value">{{ status.username }}</strong>
            </div>
            <div class="info-item">
              <span class="info-label">同步工作目录</span>
              <strong class="info-value mono">{{ status.basePath }}</strong>
            </div>
            <div class="info-item">
              <span class="info-label">最近校验通过时间</span>
              <strong class="info-value tabular">{{ formatDateTime(status.lastVerifiedAt) }}</strong>
            </div>
            <div class="info-item">
              <span class="info-label">最近配置更新时间</span>
              <strong class="info-value tabular">{{ formatDateTime(status.updatedAt) }}</strong>
            </div>
          </div>

          <div v-if="checkResult && checkResult.rootEntries.length" class="entries-box">
            <div class="entries-head">
              <FolderCheck :size="16" />
              <span>检测到坚果云根目录条目（{{ checkResult.rootEntries.length }} 项）</span>
            </div>
            <div class="entries-chips">
              <span v-for="item in checkResult.rootEntries" :key="item" class="entry-chip">{{ item }}</span>
            </div>
          </div>

          <form class="config-form" @submit.prevent="handleSaveAndConnect">
            <div class="form-field">
              <label for="jgy-server-url">WebDAV 服务器地址 <span class="req">*</span></label>
              <input
                id="jgy-server-url"
                v-model="form.serverUrl"
                type="url"
                placeholder="https://dav.jianguoyun.com/dav/"
                required
              />
            </div>

            <div class="form-grid">
              <div class="form-field">
                <label for="jgy-username">坚果云账号（邮箱）<span class="req">*</span></label>
                <input
                  id="jgy-username"
                  v-model="form.username"
                  type="text"
                  placeholder="例如：yourname@qq.com"
                  autocomplete="username"
                  required
                />
              </div>

              <div class="form-field">
                <div class="label-with-help">
                  <label for="jgy-app-password">
                    第三方应用密码 <span class="req">*</span>
                    <span v-if="status?.hasAppPassword" class="saved-tag">已保存</span>
                  </label>
                  <HelpButton
                    size="sm"
                    label="查看坚果云第三方应用密码获取教程"
                    title="如何获取坚果云第三方应用密码"
                    @click="showGuideModal = true"
                  />
                </div>
                <div class="secret-row">
                  <input
                    id="jgy-app-password"
                    v-model="form.appPassword"
                    :type="showPassword ? 'text' : 'password'"
                    :placeholder="status?.hasAppPassword ? '已保存，留空表示沿用现有密码' : '填写在坚果云安全选项生成的应用密码'"
                    autocomplete="new-password"
                  />
                  <button type="button" class="eye-btn" @click="showPassword = !showPassword">
                    <EyeOff v-if="showPassword" :size="15" />
                    <Eye v-else :size="15" />
                    <span>{{ showPassword ? '隐藏' : '显示' }}</span>
                  </button>
                </div>
              </div>
            </div>

            <div class="form-field">
              <label for="jgy-base-path">同步工作目录</label>
              <input
                id="jgy-base-path"
                v-model="form.basePath"
                type="text"
                placeholder="/我的坚果云/knowledge-interview"
                autocomplete="off"
              />
            </div>

            <div class="action-bar">
              <button type="submit" class="primary-btn" :disabled="saving || testing">
                <LoaderCircle v-if="saving" :size="16" class="is-spin" />
                <Save v-else :size="16" />
                <span>{{ saving ? '正在验证并保存…' : status?.connected ? '验证并更新配置' : '验证并保存连接' }}</span>
              </button>
              <button type="button" class="secondary-btn" :disabled="testing || saving" @click="handleTestConnection">
                <LoaderCircle v-if="testing" :size="16" class="is-spin" />
                <Plug v-else :size="16" />
                <span>{{ testing ? '正在测试连接…' : '仅测试连接' }}</span>
              </button>
              <template v-if="status?.connected">
                <button
                  v-if="!confirmDisconnect"
                  type="button"
                  class="danger-ghost-btn"
                  @click="confirmDisconnect = true"
                >
                  <Unlink :size="16" />
                  <span>断开连接</span>
                </button>
                <div v-else class="confirm-box">
                  <span>确认清除已保存的坚果云凭据？</span>
                  <button type="button" class="danger-btn" :disabled="disconnecting" @click="handleDisconnect">
                    {{ disconnecting ? '处理中…' : '确认断开' }}
                  </button>
                  <button type="button" class="ghost-btn" :disabled="disconnecting" @click="confirmDisconnect = false">
                    取消
                  </button>
                </div>
              </template>
            </div>
          </form>
        </template>
      </div>

      <aside v-if="status?.connected" class="jgy-card jgy-files-card" aria-label="同步工作目录文件">
        <header class="files-head">
          <div class="files-title-group">
            <span class="files-badge" aria-hidden="true">
              <FolderOpen :size="18" />
            </span>
            <div class="files-title-meta">
              <div class="files-title-row">
                <h2>工作目录文件</h2>
                <span v-if="directoryListing?.exists" class="files-count">
                  {{ directoryListing.files.length }} 个文件
                </span>
                <span v-if="directoryListing?.truncated" class="warn-tag">仅展示部分</span>
                <HelpButton
                  size="sm"
                  label="查看工作目录文件说明"
                  title="工作目录文件说明"
                  @click="showFilesHelpModal = true"
                />
              </div>
              <div class="files-dir-path mono">{{ status.basePath }}</div>
            </div>
          </div>
          <button type="button" class="ghost-btn files-refresh-btn" :disabled="filesLoading" @click="loadRemoteFiles">
            <RefreshCw :size="14" :class="{ 'is-spin': filesLoading }" />
            <span>刷新文件</span>
          </button>
        </header>

        <div class="files-body">
          <div v-if="downloadError && !filesError" class="banner is-error files-banner" role="alert">
            <AlertCircle :size="16" />
            <span>{{ downloadError }}</span>
          </div>
          <div v-if="filesError" class="banner is-error files-banner" role="alert">
            <AlertCircle :size="16" />
            <span>{{ filesError }}</span>
          </div>
          <div v-else-if="filesLoading && !directoryListing" class="files-state">
            <LoaderCircle :size="18" class="is-spin" />
            <span>正在读取工作目录文件…</span>
          </div>
          <div v-else-if="directoryListing && !directoryListing.exists" class="files-state">
            <FolderOpen :size="20" class="state-icon" />
            <span>同步工作目录尚未创建</span>
          </div>
          <div v-else-if="directoryListing && directoryListing.files.length === 0" class="files-state">
            <FolderOpen :size="20" class="state-icon" />
            <span>当前工作目录暂无文件</span>
          </div>
          <div v-else-if="directoryListing && directoryListing.files.length" class="files-table-wrap">
            <table class="files-table">
              <thead>
                <tr>
                  <th scope="col">文件 / 路径</th>
                  <th scope="col" class="col-size">大小</th>
                  <th scope="col" class="col-time">更新时间</th>
                  <th scope="col" class="col-action">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="file in directoryListing.files" :key="file.remotePath">
                  <td class="cell-name">
                    <div class="file-name-row">
                      <FileText :size="15" class="file-icon" />
                      <span class="file-name">{{ file.fileName }}</span>
                    </div>
                    <div v-if="file.relativePath !== file.fileName" class="file-path mono">
                      {{ file.relativePath }}
                    </div>
                  </td>
                  <td class="col-size tabular">{{ formatBytes(file.sizeBytes) }}</td>
                  <td class="col-time tabular">{{ formatDateTime(file.lastModified) }}</td>
                  <td class="col-action">
                    <button
                      type="button"
                      class="file-download-btn"
                      :disabled="!!downloadingPaths[file.remotePath]"
                      :aria-label="`下载 ${file.fileName}`"
                      @click="handleDownloadFile(file)"
                    >
                      <LoaderCircle v-if="downloadingPaths[file.remotePath]" :size="13" class="is-spin" />
                      <Download v-else :size="13" />
                      <span>{{ downloadingPaths[file.remotePath] ? '下载中' : '下载' }}</span>
                    </button>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </aside>
    </div>

    <HelpModal
      v-model:open="showGuideModal"
      title="如何获取坚果云第三方应用密码"
      close-label="关闭教程"
    >
      <p class="guide-intro">
        坚果云原生支持标准 WebDAV 协议，免费版与付费版均可直接生成第三方应用密码（无需开发者资质或绑定银行卡）。
      </p>

      <ol class="guide-steps">
        <li>
          <strong>登录坚果云网页端</strong>
          <p>打开坚果云官网并登录你的坚果云账号。</p>
          <a :href="JIANGUOYUN_PORTAL_URL" target="_blank" rel="noopener noreferrer" class="guide-link-btn">
            <ExternalLink :size="14" />
            <span>前往坚果云官网</span>
          </a>
        </li>
        <li>
          <strong>进入「安全选项」</strong>
          <p>点击页面右上角你的账户名 → 选择 <strong>【账户信息】</strong> → 切换到 <strong>【安全选项】</strong> 标签页。</p>
        </li>
        <li>
          <strong>生成第三方应用密码</strong>
          <p>
            找到「第三方应用管理」，点击 <strong>【添加应用密码】</strong>，应用名称填写如
            <code>knowledge-interview</code>，点击 <strong>【生成密码】</strong> 后复制密码并点完成。
          </p>
        </li>
        <li>
          <strong>回到本页完成验证与保存</strong>
          <p>
            服务器地址保持 <code>https://dav.jianguoyun.com/dav/</code>，填入你的坚果云账号邮箱和刚刚生成的
            <strong>第三方应用密码</strong>，点击「验证并保存连接」即可。
          </p>
        </li>
      </ol>
      <template #footer>
        <button type="button" class="primary-btn" @click="showGuideModal = false">我知道了</button>
      </template>
    </HelpModal>
    <HelpModal v-model:open="showInfoModal" title="坚果云认证说明">
      <ul class="info-help-list">
        <li>通过坚果云第三方应用密码接入 WebDAV，配置持久化到数据库，保存前会自动验证账号与工作目录。</li>
        <li>坚果云 WebDAV 必须使用「第三方应用密码」而非主登录密码。</li>
        <li>同步工作目录默认初始化在「我的坚果云」下，保存时若目录不存在会自动创建。</li>
        <li>若后端配置了 <code>JIANGUOYUN_ENCRYPTION_KEY</code>，应用密码将以 AES-256-GCM 加密入库。</li>
      </ul>
      <template #footer>
        <button type="button" class="primary-btn" @click="showInfoModal = false">我知道了</button>
      </template>
    </HelpModal>
    <HelpModal v-model:open="showFilesHelpModal" title="工作目录文件说明">
      <ul class="info-help-list">
        <li>支持只读查看与下载当前已绑定同步工作目录（含 <code>backups/database</code> 等子目录）内的文件元数据，按更新时间倒序排列。</li>
        <li>接口不会返回或回显任何第三方应用密码与认证凭据。</li>
        <li>为避免触发坚果云 WebDAV 限流，最多递归 5 层子目录、查询 30 个目录、展示 500 个文件；超出时会显示「仅展示部分」标记。</li>
        <li>若目录读取失败（如应用密码失效或限流），不影响账号状态展示与配置表单保存。</li>
      </ul>
      <template #footer>
        <button type="button" class="primary-btn" @click="showFilesHelpModal = false">我知道了</button>
      </template>
    </HelpModal>
  </section>
</template>

<style scoped>
.jgy-page {
  width: 100%;
  padding: 6px 0 24px;
}

.jgy-layout {
  display: grid;
  grid-template-columns: minmax(0, 720px);
  justify-content: center;
  gap: 18px;
  width: 100%;
}

.jgy-layout.has-files {
  grid-template-columns: minmax(0, 0.85fr) minmax(0, 1.15fr);
  justify-content: stretch;
  align-items: start;
}

.jgy-card {
  width: 100%;
  min-width: 0;
  background: #ffffff;
  border: 1px solid #dbe5f3;
  border-radius: 16px;
  padding: 20px;
  box-shadow: 0 10px 28px rgba(15, 23, 42, 0.05);
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.head-title {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.brand-badge {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  background: #eef4ff;
  color: #2563eb;
}
.brand-badge.is-ok {
  background: #dcfce7;
  color: #15803d;
}

.title-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

h1 {
  margin: 0;
  font-size: 18.5px;
  line-height: 1.3;
  color: #0f172a;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
  background: #f1f5f9;
  color: #475569;
}
.status-pill.is-ok {
  background: #dcfce7;
  color: #166534;
}

.head-refresh-btn {
  margin-left: auto;
  min-height: 34px;
  padding: 5px 11px;
  font-size: 12.5px;
  white-space: nowrap;
}

.banner {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 10px 13px;
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.55;
}
.banner svg {
  flex-shrink: 0;
  margin-top: 2px;
}
.banner.is-success {
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  color: #166534;
}
.banner.is-error {
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #b91c1c;
}

.loading-box {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  padding: 36px 16px;
  color: #64748b;
  font-size: 14px;
}

.account-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.info-item {
  background: #f8fafd;
  border: 1px solid #e6edf7;
  border-radius: 10px;
  padding: 9px 11px;
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}
.info-label {
  font-size: 11.5px;
  color: #64748b;
}
.info-value {
  font-size: 13px;
  font-weight: 600;
  color: #0f172a;
  overflow-wrap: anywhere;
}
.info-value.mono,
.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}
.info-value.mono {
  font-size: 12px;
}

.entries-box {
  background: #f8fafd;
  border: 1px solid #e6edf7;
  border-radius: 10px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 7px;
}
.entries-head {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 12.5px;
  font-weight: 600;
  color: #1e293b;
}
.entries-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.entry-chip {
  padding: 2px 9px;
  border-radius: 999px;
  background: #eef4ff;
  color: #1d4ed8;
  font-size: 12px;
  font-weight: 500;
}

.config-form {
  border: 1px solid #dbe5f3;
  border-radius: 12px;
  padding: 15px;
  background: #f8fafd;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.jgy-layout.has-files .form-grid {
  grid-template-columns: minmax(0, 1fr);
}

.form-field {
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-width: 0;
}

.form-field label {
  font-size: 12.5px;
  font-weight: 600;
  color: #334155;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.label-with-help {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.req {
  color: #dc2626;
}

.saved-tag {
  padding: 1px 7px;
  border-radius: 999px;
  background: #dcfce7;
  color: #166534;
  font-size: 11px;
  font-weight: 600;
}

.form-field input {
  width: 100%;
  min-width: 0;
  min-height: 38px;
  padding: 8px 11px;
  border: 1px solid #cbd5e1;
  border-radius: 10px;
  background: #ffffff;
  color: #0f172a;
  font: inherit;
  font-size: 13.5px;
  outline: none;
  transition: border-color 0.18s, box-shadow 0.18s;
}
.form-field input:focus {
  border-color: #2563eb;
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.12);
}

.secret-row {
  display: flex;
  align-items: stretch;
  gap: 8px;
}
.secret-row input {
  flex: 1;
}

.eye-btn {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 0 11px;
  border: 1px solid #cbd5e1;
  border-radius: 10px;
  background: #ffffff;
  color: #2563eb;
  font: inherit;
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
}
.eye-btn:hover {
  background: #eef4ff;
  border-color: #93c5fd;
}

.action-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 9px;
  padding-top: 2px;
}

.confirm-box {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 6px 10px;
  border-radius: 10px;
  background: #fef2f2;
  border: 1px solid #fecaca;
  font-size: 13px;
  color: #991b1b;
}

.primary-btn,
.secondary-btn,
.ghost-btn,
.danger-ghost-btn,
.danger-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 36px;
  padding: 7px 13px;
  border-radius: 10px;
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  transition: background 0.18s, border-color 0.18s, box-shadow 0.18s;
}

.primary-btn {
  border: none;
  background: #2563eb;
  color: #ffffff;
}
.primary-btn:not(:disabled):hover {
  background: #1d4ed8;
  box-shadow: 0 6px 16px rgba(37, 99, 235, 0.22);
}

.secondary-btn {
  border: 1px solid #cbd5e1;
  background: #ffffff;
  color: #1e293b;
}
.secondary-btn:not(:disabled):hover {
  border-color: #2563eb;
  color: #1d4ed8;
  background: #f8fbff;
}

.ghost-btn {
  border: 1px solid #dbe5f3;
  background: #f8fafd;
  color: #334155;
  font-weight: 500;
}
.ghost-btn:not(:disabled):hover {
  background: #eef4ff;
  color: #1d4ed8;
}

.danger-ghost-btn {
  border: 1px solid #fecaca;
  background: #ffffff;
  color: #b91c1c;
}
.danger-ghost-btn:not(:disabled):hover {
  background: #fef2f2;
}

.danger-btn {
  border: none;
  background: #dc2626;
  color: #ffffff;
  min-height: 30px;
  padding: 5px 11px;
  font-size: 12.5px;
}
.danger-btn:not(:disabled):hover {
  background: #b91c1c;
}

button:disabled {
  opacity: 0.58;
  cursor: not-allowed;
}

.jgy-files-card {
  gap: 14px;
}
.files-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}
.files-title-group {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
  flex: 1;
}
.files-badge {
  width: 38px;
  height: 38px;
  border-radius: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  background: #eef4ff;
  color: #2563eb;
}
.files-title-meta {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}
.files-title-row {
  display: flex;
  align-items: center;
  gap: 7px;
  flex-wrap: wrap;
  color: #0f172a;
}
.files-title-row h2 {
  margin: 0;
  font-size: 16.5px;
  line-height: 1.3;
  font-weight: 600;
}
.files-dir-path {
  font-size: 12px;
  color: #64748b;
  overflow-wrap: anywhere;
}
.files-count {
  display: inline-flex;
  align-items: center;
  padding: 1px 8px;
  border-radius: 999px;
  background: #e2e8f0;
  color: #334155;
  font-size: 11.5px;
  font-weight: 600;
}
.warn-tag {
  display: inline-flex;
  align-items: center;
  padding: 1px 8px;
  border-radius: 999px;
  background: #fef3c7;
  color: #92400e;
  font-size: 11.5px;
  font-weight: 600;
}
.files-refresh-btn {
  margin-left: auto;
  min-height: 34px;
  padding: 5px 11px;
  font-size: 12.5px;
  white-space: nowrap;
}
.files-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-height: 0;
}
.files-banner {
  margin: 0;
}
.files-state {
  min-height: 220px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 24px 14px;
  border-radius: 12px;
  background: #f8fafd;
  border: 1px dashed #cbd5e1;
  color: #64748b;
  font-size: 13px;
}
.state-icon {
  color: #94a3b8;
}
.files-table-wrap {
  min-height: 0;
  max-height: 520px;
  overflow: auto;
  border-radius: 12px;
  border: 1px solid #e2e8f0;
  background: #ffffff;
}
.files-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}
.files-table th,
.files-table td {
  padding: 10px 12px;
  text-align: left;
  border-bottom: 1px solid #f1f5f9;
  vertical-align: top;
}
.files-table tbody tr:last-child td {
  border-bottom: none;
}
.files-table tbody tr:hover {
  background: #f8fbff;
}
.files-table thead th {
  position: sticky;
  top: 0;
  z-index: 1;
  background: #f8fafc;
  box-shadow: inset 0 -1px 0 #e2e8f0;
  color: #475569;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}
.cell-name {
  min-width: 170px;
}
.file-name-row {
  display: flex;
  align-items: center;
  gap: 7px;
  color: #0f172a;
  font-weight: 500;
  overflow-wrap: anywhere;
}
.file-icon {
  flex-shrink: 0;
  color: #2563eb;
}
.file-path {
  margin-top: 2px;
  padding-left: 22px;
  font-size: 11.5px;
  color: #64748b;
  overflow-wrap: anywhere;
}
.files-table .col-size {
  width: 82px;
  text-align: right;
  white-space: nowrap;
  color: #334155;
}
.col-time {
  width: 144px;
  white-space: nowrap;
  color: #475569;
}
.files-table .col-action {
  width: 78px;
  text-align: right;
  white-space: nowrap;
}
.file-download-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  min-height: 28px;
  padding: 4px 9px;
  border: 1px solid #cbd5e1;
  border-radius: 8px;
  background: #ffffff;
  color: #1d4ed8;
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  transition: background 0.18s, border-color 0.18s;
}
.file-download-btn:not(:disabled):hover {
  background: #eef4ff;
  border-color: #93c5fd;
}
.tabular {
  font-variant-numeric: tabular-nums;
}

.guide-intro {
  margin: 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  color: #1e40af;
  font-size: 13px;
  line-height: 1.6;
}
.guide-steps {
  margin: 0;
  padding-left: 20px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  color: #0f172a;
  font-size: 13.5px;
}
.guide-steps li p {
  margin: 4px 0 0;
  font-size: 13px;
  line-height: 1.65;
  color: #475569;
}
.guide-steps code {
  padding: 1px 5px;
  border-radius: 4px;
  background: #f1f5f9;
  color: #0f172a;
  font-size: 12px;
}
.guide-link-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
  padding: 6px 12px;
  border-radius: 8px;
  background: #eef4ff;
  border: 1px solid #bfdbfe;
  color: #1d4ed8;
  font-size: 12.5px;
  font-weight: 600;
  text-decoration: none;
}
.guide-link-btn:hover {
  background: #dbeafe;
}
.is-spin {
  animation: jgy-spin 1s linear infinite;
}
@keyframes jgy-spin {
  to {
    transform: rotate(360deg);
  }
}

.info-help-list {
  margin: 0;
  padding-left: 18px;
  display: grid;
  gap: 10px;
  font-size: 13.5px;
  color: #334155;
  line-height: 1.65;
}
.info-help-list code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}

@media (max-width: 960px) {
  .jgy-layout.has-files {
    grid-template-columns: minmax(0, 1fr);
  }
  .jgy-layout.has-files .form-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .files-state {
    min-height: 150px;
  }
  .files-table-wrap {
    max-height: 420px;
  }
}

@media (max-width: 640px) {
  .jgy-card {
    padding: 16px;
  }
  .account-grid,
  .form-grid,
  .jgy-layout.has-files .form-grid {
    grid-template-columns: 1fr;
  }
}
@media (prefers-reduced-motion: reduce) {
  .is-spin {
    animation: none;
  }
}
</style>