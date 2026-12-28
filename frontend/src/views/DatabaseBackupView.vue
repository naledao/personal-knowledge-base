<script setup lang="ts">
import {
  AlertCircle,
  ArrowRight,
  CheckCircle2,
 Cloud,
  CloudUpload,
  Database,
  LoaderCircle,
  RefreshCw,
} from '@lucide/vue'
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import {
  backupDatabaseToJianguoyun,
  extractJianguoyunError,
  getJianguoyunStatus,
  importEsHistory,
  getHistoryImportProgress,
  type HistoryImportProgress,
  type HistoryImportSubmission,
  type JianguoyunAuthStatus,
  type JianguoyunDatabaseBackupResult,
} from '../api/jianguoyun'
import HelpButton from '../components/HelpButton.vue'
import HelpModal from '../components/HelpModal.vue'
import { usePageRefresh } from '../composables/usePageRefresh'

const status = ref<JianguoyunAuthStatus | null>(null)
const loading = ref(true)
const backingUp = ref(false)
const errorMessage = ref('')
const backupResult = ref<JianguoyunDatabaseBackupResult | null>(null)
const customDirectory = ref('backups/database')
const showHelpModal = ref(false)
const showImportHelp = ref(false)
const importingHistory = ref(false)
const importResult = ref<HistoryImportSubmission | null>(null)
const importError = ref('')

const importProgress = ref<HistoryImportProgress | null>(null)
const importActive = computed(() => ['QUEUED', 'RUNNING'].includes(importProgress.value?.state ?? ''))
const importLabels: Record<HistoryImportProgress['state'], string> = {
  IDLE: '尚未导入', QUEUED: '排队中', RUNNING: '导入中', SUCCEEDED: '导入完成',
  PARTIAL: '部分失败', FAILED: '导入失败', INTERRUPTED: '已中断，请重新导入',
}
let pollTimer: ReturnType<typeof setTimeout> | undefined
let disposed = false
let statusRequest: Promise<void> | null = null
function loadImportProgress(silent = false): Promise<void> {
  if (statusRequest) return statusRequest
  clearTimeout(pollTimer)
  statusRequest = (async () => {
    try {
      const progress = await getHistoryImportProgress()
      if (!disposed) { importProgress.value = progress; importError.value = '' }
    } catch (err) {
      if (!disposed) {
        if (silent) throw err
        importError.value = extractJianguoyunError(err, '无法查询导入进度。')
      }
    } finally {
      statusRequest = null
      if (!disposed && importActive.value) pollTimer = setTimeout(() => void loadImportProgress(), 2000)
    }
  })()
  return statusRequest
}

// 导入独立于坚果云连接，进行中禁止重复提交。
async function handleHistoryImport() {
  if (importingHistory.value || importActive.value || importProgress.value?.enabled === false) return
  importingHistory.value = true
  importResult.value = null
  importError.value = ''
  try {
    importResult.value = await importEsHistory()
    if (statusRequest) await statusRequest
    await loadImportProgress()
  } catch (err) {
    importError.value = extractJianguoyunError(err, '历史题目导入提交失败，请稍后重试。')
  } finally {
    importingHistory.value = false
  }
}

const targetBackupDirectory = computed(() => {
  const base = (status.value?.basePath || '/我的坚果云/knowledge-interview').replace(/\/+$/, '')
  const sub = customDirectory.value.trim().replace(/^\/+|\/+$/g, '')
  return sub ? `${base}/${sub}` : base
})

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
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

async function loadStatus(silent = false) {
  if (!silent) {
    loading.value = true
    errorMessage.value = ''
  }
  try {
    const data = await getJianguoyunStatus()
    if (backingUp.value) return
    status.value = data
    errorMessage.value = ''
  } catch (err) {
    if (silent) throw err
    status.value = null
    errorMessage.value = extractJianguoyunError(err, '无法获取坚果云连接状态。')
  } finally {
    if (!silent) loading.value = false
  }
}

async function handleBackupDatabase() {
  if (backingUp.value || !status.value?.connected) return
  backingUp.value = true
  errorMessage.value = ''
  try {
    backupResult.value = await backupDatabaseToJianguoyun(customDirectory.value)
  } catch (err) {
    errorMessage.value = extractJianguoyunError(err, '数据库备份上传失败，请稍后重试。')
  } finally {
    backingUp.value = false
  }
}

function refreshStatus() {
  void loadStatus()
  void loadImportProgress()
}

async function handlePageRefresh() {
  if (loading.value || backingUp.value || importingHistory.value) return
  const silentStatus = status.value !== null && !errorMessage.value
  const silentProgress = importProgress.value !== null && !importError.value
  const results = await Promise.allSettled([
    loadStatus(silentStatus),
    loadImportProgress(silentProgress),
  ])
  const firstRejected = results.find((item) => item.status === 'rejected')
  if (firstRejected && firstRejected.status === 'rejected') {
    throw firstRejected.reason
  }
}

usePageRefresh(handlePageRefresh)

onMounted(refreshStatus)
onUnmounted(() => {
  disposed = true
  clearTimeout(pollTimer)
})
</script>

<template>
  <section class="backup-page" aria-labelledby="db-backup-page-title">
    <div class="backup-card">
      <header class="card-head">
        <div class="head-title">
          <div class="brand-badge" :class="{ 'is-ok': status?.connected }">
            <Database :size="22" />
          </div>
          <div class="title-row">
            <h1 id="db-backup-page-title">数据库备份</h1>
            <span v-if="loading" class="status-pill is-idle">检查中…</span>
            <span v-else class="status-pill" :class="status?.connected ? 'is-ok' : 'is-idle'">
              {{ status?.connected ? '坚果云已连接' : '未连接坚果云' }}
            </span>
            <HelpButton label="查看数据库备份说明" @click="showHelpModal = true" />
          </div>
        </div>
        <button type="button" class="ghost-btn" :disabled="loading || backingUp" @click="refreshStatus">
          <RefreshCw :size="15" :class="{ 'is-spin': loading }" />
          <span>刷新状态</span>
        </button>
      </header>

      <div v-if="errorMessage" class="alert is-error" role="alert">
        <AlertCircle :size="16" />
        <span>{{ errorMessage }}</span>
      </div>

      <div v-if="loading" class="loading-box">
        <LoaderCircle :size="20" class="is-spin" />
        <span>正在加载坚果云连接状态…</span>
      </div>

      <template v-else-if="status?.connected">
        <div class="backup-meta">
          <div class="meta-row">
            <span class="meta-label">绑定账号</span>
            <span class="meta-value">{{ status.username }}</span>
          </div>
          <div class="meta-row">
            <span class="meta-label">目标目录</span>
            <code class="meta-value">{{ targetBackupDirectory }}</code>
          </div>
        </div>

        <div class="form-field">
          <label for="backup-dir-input">备份子目录</label>
          <input
            id="backup-dir-input"
            v-model="customDirectory"
            type="text"
            placeholder="backups/database"
            autocomplete="off"
          />
        </div>

        <div v-if="backupResult" class="backup-success" role="status">
          <div class="backup-success-head">
            <CheckCircle2 :size="16" />
            <span>数据库已成功导出并上传至坚果云</span>
          </div>
          <dl class="backup-summary">
            <div><dt>文件名</dt><dd><code>{{ backupResult.fileName }}</code></dd></div>
            <div><dt>远程路径</dt><dd><code>{{ backupResult.remotePath }}</code></dd></div>
            <div><dt>数据规模</dt><dd>{{ backupResult.tableCount }} 张表 · {{ backupResult.totalRows }} 条记录 · {{ formatBytes(backupResult.sizeBytes) }}</dd></div>
            <div><dt>备份时间</dt><dd>{{ formatDateTime(backupResult.backedUpAt) }}</dd></div>
          </dl>
        </div>

        <div class="action-bar">
          <button
            type="button"
            class="primary-btn"
            :disabled="backingUp"
            @click="handleBackupDatabase"
          >
            <LoaderCircle v-if="backingUp" :size="16" class="is-spin" />
            <CloudUpload v-else :size="16" />
            <span>{{ backingUp ? '正在导出并上传备份…' : '立即备份数据库到坚果云' }}</span>
          </button>
        </div>
      </template>

      <div v-else class="disconnected-box">
        <RouterLink to="/jianguoyun" class="primary-btn link-btn">
          <Cloud :size="16" />
          <span>前往坚果云认证</span>
          <ArrowRight :size="15" />
        </RouterLink>
      </div>
    </div>

    <div class="backup-card">
      <header class="card-head">
        <div class="head-title">
          <div class="brand-badge"><Database :size="22" /></div>
          <div class="title-row">
            <h2>ES 历史题目导入</h2>
            <HelpButton label="查看历史题目导入说明" @click="showImportHelp = true" />
          </div>
        </div>
      </header>
      <div v-if="importError" class="alert is-error" role="alert">
        <AlertCircle :size="16" />
        <span>{{ importError }}</span>
      </div>
      <div v-if="importProgress" class="import-progress" role="status">
        <div v-if="!importProgress.enabled">混合搜索未启用</div>
        <div v-else>{{ typeof importProgress.esDocumentCount === 'number' ? `ES 已索引 ${importProgress.esDocumentCount} 题` : 'ES 题数暂不可用' }}</div>
        <span class="status-pill" :class="importProgress.state === 'SUCCEEDED' ? 'is-ok' : 'is-idle'">{{ importLabels[importProgress.state] }}</span>
        <progress v-if="importProgress.total !== null && importProgress.total > 0" :value="importProgress.processed" :max="importProgress.total" aria-label="历史题目导入进度" />
        <div>总数 {{ importProgress.total ?? '—' }} · 已处理 {{ importProgress.processed }} · 成功 {{ importProgress.succeeded }} · 失败 {{ importProgress.failed }}</div>
        <div v-if="importProgress.state === 'QUEUED'">提交时前方任务：{{ importProgress.tasksAheadAtSubmit }}</div>
        <div v-if="importProgress.message && importProgress.state === 'FAILED'">{{ importProgress.message }}</div>
        <div v-if="importProgress.failedIds.length">失败题目 ID：{{ importProgress.failedIds.join('、') }}</div>
      </div>
      <div v-if="importResult && !importProgress" class="backup-success" role="status">
        <div class="backup-success-head">
          <CheckCircle2 :size="16" />
          <span>{{ importResult.message }}（前方任务：{{ importResult.pendingTasksAhead }}）</span>
        </div>
      </div>
      <div class="action-bar">
        <button type="button" class="primary-btn" :disabled="importingHistory || importActive || !importProgress?.enabled" @click="handleHistoryImport">
          <LoaderCircle v-if="importingHistory" :size="16" class="is-spin" />
          <Database v-else :size="16" />
          <span>{{ importingHistory ? '正在提交…' : '导入历史题目' }}</span>
        </button>
      </div>
    </div>
    <HelpModal v-model:open="showImportHelp" title="ES 历史题目导入说明">
      <ul class="help-list">
        <li>用于初始化或重建全部现存题目的 ES 索引，并重试历史待同步记录。</li>
        <li>需要启用混合搜索，无需连接坚果云；与备份任务共用后台串行队列。</li>
        <li>提交成功仅表示任务已受理，不代表导入已经完成。</li>
        <li>ES 题数为当前索引中可搜索的文档数量，随状态刷新更新，查询失败不影响导入操作。</li>
        <li>仅保留最近一次导入进度；服务重启会中断进行中的导入，重新导入将从头开始。</li>
      </ul>
      <template #footer>
        <button type="button" class="primary-btn" @click="showImportHelp = false">我知道了</button>
      </template>
    </HelpModal>

    <HelpModal v-model:open="showHelpModal" title="数据库备份说明">
      <ul class="help-list">
        <li>将当前 MySQL 数据库的全部表结构与数据导出为 SQL 文件，并自动上传至坚果云。</li>
        <li>每次备份会自动生成带时间戳的 <code>.sql</code> 文件（包含建表语句与全部记录），不会覆盖历史备份。</li>
        <li>备份子目录为相对于坚果云工作目录的路径，默认保存至 <code>backups/database</code>。</li>
        <li>未连接坚果云时，请先前往「坚果云认证」完成连接配置。</li>
      </ul>
      <template #footer>
        <button type="button" class="primary-btn" @click="showHelpModal = false">我知道了</button>
      </template>
    </HelpModal>
  </section>
</template>

<style scoped>
.backup-page {
  flex-direction: column;
  align-items: center;
  gap: 16px;
  display: flex;
  justify-content: center;
  padding: 16px 0 28px;
}

.backup-card {
  width: 100%;
  max-width: 760px;
  background: #ffffff;
  border: 1px solid #dbe5f3;
  border-radius: 16px;
  padding: 24px;
  box-shadow: 0 10px 28px rgba(15, 23, 42, 0.05);
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}

.head-title {
  display: flex;
  align-items: center;
  gap: 12px;
}

.brand-badge {
  width: 44px;
  height: 44px;
  border-radius: 12px;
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

h1, h2 {
  margin: 0;
  font-size: 21px;
  color: #0f172a;
}

.status-pill {
  display: inline-flex;
  align-items: center;
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
}
.status-pill.is-ok {
  background: #dcfce7;
  color: #15803d;
}
.status-pill.is-idle {
  background: #f1f5f9;
  color: #475569;
}

.ghost-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 12px;
  border-radius: 10px;
  border: 1px solid #dbe5f3;
  background: #f8fafc;
  color: #334155;
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}
.ghost-btn:hover:not(:disabled) {
  background: #eef4ff;
  border-color: #bfdbfe;
}
.ghost-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.loading-box {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 18px;
  border-radius: 12px;
  background: #f8fafc;
  color: #475569;
  font-size: 14px;
}

.backup-meta {
  display: grid;
  gap: 8px;
  padding: 12px 14px;
  border-radius: 12px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
}

.meta-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  font-size: 13px;
  color: #1e293b;
}

.meta-label {
  color: #64748b;
  flex-shrink: 0;
}

.meta-value {
  text-align: right;
  word-break: break-all;
}

code.meta-value,
.backup-summary code,
.help-list code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
}

.form-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.form-field label {
  font-size: 13px;
  font-weight: 600;
  color: #334155;
}

.form-field input {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid #cbd5e1;
  border-radius: 10px;
  background: #fafdff;
  font: inherit;
  font-size: 14px;
  color: #0f172a;
  box-sizing: border-box;
}
.form-field input:focus {
  outline: none;
  border-color: #2563eb;
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.1);
}

.alert {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 12px 14px;
  border-radius: 12px;
  font-size: 13.5px;
  line-height: 1.55;
}
.alert.is-error {
  background: #fef2f2;
  border: 1px solid #fecaca;
  color: #b91c1c;
}
.alert svg {
  flex-shrink: 0;
  margin-top: 2px;
}

.backup-success {
  padding: 14px 16px;
  border-radius: 12px;
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  color: #166534;
}

.backup-success-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 600;
  margin-bottom: 10px;
}

.backup-summary {
  margin: 0;
  display: grid;
  gap: 6px;
  font-size: 13px;
}

.backup-summary div {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.backup-summary dt {
  color: #15803d;
  flex-shrink: 0;
}

.backup-summary dd {
  margin: 0;
  text-align: right;
  color: #14532d;
  word-break: break-all;
}

.action-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.primary-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 42px;
  padding: 10px 18px;
  border: none;
  border-radius: 10px;
  background: #2563eb;
  color: #ffffff;
  font: inherit;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  text-decoration: none;
  transition: background 0.18s, box-shadow 0.18s;
}
.primary-btn:hover:not(:disabled) {
  background: #1d4ed8;
  box-shadow: 0 6px 18px rgba(37, 99, 235, 0.2);
}
.primary-btn:disabled {
  background: #94a3b8;
  cursor: not-allowed;
}

.disconnected-box {
  display: flex;
  align-items: center;
}

.import-progress { display: grid; gap: 10px; margin: 12px 0; font-size: 13px; }
.import-progress progress { width: 100%; height: 12px; }

.help-list {
  margin: 0;
  padding: 16px 20px 16px 36px;
  display: grid;
  gap: 10px;
  font-size: 13.5px;
  color: #334155;
  line-height: 1.65;
}

.is-spin {
  animation: db-spin 1s linear infinite;
}
@keyframes db-spin {
  to { transform: rotate(360deg); }
}

@media (max-width: 640px) {
  .backup-card {
    padding: 18px 16px;
  }
  .meta-row,
  .backup-summary div {
    flex-direction: column;
    align-items: flex-start;
    gap: 2px;
  }
  .meta-value,
  .backup-summary dd {
    text-align: left;
  }
  .primary-btn {
    width: 100%;
  }
}
</style>