import axios, { type AxiosError } from 'axios'
import router from '../router'
import { clearApiKey, getApiKey } from './auth'

/** 坚果云 WebDAV 认证与配置状态（对应后端 JianguoyunAuthStatus）。 */
export interface JianguoyunAuthStatus {
  connected: boolean
  serverUrl: string
  username: string
  hasAppPassword: boolean
  basePath: string
  lastVerifiedAt: string | null
  updatedAt: string | null
}

/** 坚果云连接校验结果（对应后端 JianguoyunConnectionCheckResult）。 */
export interface JianguoyunConnectionCheckResult {
  connected: boolean
  statusCode: number
  basePathReady: boolean
  basePathCreated: boolean
  rootEntries: string[]
  message: string
}

/** 保存或测试坚果云连接请求体。 */
export interface SaveJianguoyunConfigRequest {
  serverUrl: string
  username: string
  appPassword: string
  basePath: string
}

/** 保存并连接响应体。 */
export interface JianguoyunSaveResult {
  status: JianguoyunAuthStatus
  verification: JianguoyunConnectionCheckResult
}

interface ProblemDetailBody {
  detail?: string
  title?: string
  errorCode?: string
}

const client = axios.create({ baseURL: `${import.meta.env.BASE_URL}api`, timeout: 25000 })

client.interceptors.request.use((config) => {
  const key = getApiKey()
  if (key) config.headers.set('Authorization', `Bearer ${key}`)
  return config
})

let redirectingToKey = false
client.interceptors.response.use(
  (response) => response,
  (error: AxiosError) => {
    if (error.response?.status === 401) {
      clearApiKey()
      if (!redirectingToKey && router.currentRoute.value.name !== 'api-key') {
        redirectingToKey = true
        const redirect = router.currentRoute.value.fullPath
        void router.replace({ name: 'api-key', query: { redirect } }).finally(() => {
          redirectingToKey = false
        })
      }
    }
    return Promise.reject(error)
  },
)

/** 查询当前坚果云绑定状态与配置摘要。 */
export async function getJianguoyunStatus(): Promise<JianguoyunAuthStatus> {
  const { data } = await client.get<JianguoyunAuthStatus>('/jianguoyun/auth/status')
  return data
}

/** 测试坚果云 WebDAV 连通性。 */
export async function testJianguoyunConnection(
  payload?: SaveJianguoyunConfigRequest,
): Promise<JianguoyunConnectionCheckResult> {
  const { data } = await client.post<JianguoyunConnectionCheckResult>('/jianguoyun/auth/test', payload)
  return data
}

/** 校验账号与应用密码、自动准备目录并持久化保存到数据库。 */
export async function saveJianguoyunConfig(
  payload: SaveJianguoyunConfigRequest,
): Promise<JianguoyunSaveResult> {
  const { data } = await client.put<JianguoyunSaveResult>('/jianguoyun/auth/config', payload)
  return data
}

/** 解绑当前坚果云账号并清除本地持久化配置。 */
export async function disconnectJianguoyun(): Promise<void> {
  await client.delete('/jianguoyun/auth')
}

/** 提取后端 ProblemDetail 可读错误信息。 */
export function extractJianguoyunError(err: unknown, fallback = '操作失败，请稍后重试。'): string {
  if (axios.isAxiosError(err)) {
    if (err.response?.status === 401) {
      return 'API Key 未配置或已失效，请先完成 API Key 验证。'
    }
    const body = err.response?.data as ProblemDetailBody | undefined
    if (body?.detail) return body.detail
    if (body?.title) return body.title
    if (!err.response) return '无法连接后端服务，请确认后端已启动。'
  }
  return err instanceof Error && err.message ? err.message : fallback
}

/** 坚果云 WebDAV 远程文件元数据（对应后端 JianguoyunRemoteFile）。 */
export interface JianguoyunRemoteFile {
  fileName: string
  relativePath: string
  remotePath: string
  sizeBytes: number
  contentType: string
  lastModified: string | null
  etag: string
}

/** 坚果云工作目录文件列表（对应后端 JianguoyunDirectoryListing）。 */
export interface JianguoyunDirectoryListing {
  basePath: string
  directory: string
  remotePath: string
  exists: boolean
  truncated: boolean
  files: JianguoyunRemoteFile[]
  listedAt: string
}

/** 列举当前已绑定坚果云工作目录（或其相对子目录）下的远程文件列表。 */
export async function listJianguoyunFiles(directory?: string): Promise<JianguoyunDirectoryListing> {
  const params = directory && directory.trim() ? { directory: directory.trim() } : undefined
  const { data } = await client.get<JianguoyunDirectoryListing>('/jianguoyun/files', { params })
  return data
}
/** 数据库备份并上传至坚果云的结果（对应后端 JianguoyunDatabaseBackupResult）。 */
export interface JianguoyunDatabaseBackupResult {
  databaseName: string
  fileName: string
  remotePath: string
  relativePath: string
  remoteUrl: string
  tableCount: number
  totalRows: number
  sizeBytes: number
  statusCode: number
  backedUpAt: string
}

/** 导出当前 MySQL 数据库 SQL 备份并上传至坚果云。 */
export async function backupDatabaseToJianguoyun(
  directory?: string,
): Promise<JianguoyunDatabaseBackupResult> {
  const params = directory && directory.trim() ? { directory: directory.trim() } : undefined
  const { data } = await client.post<JianguoyunDatabaseBackupResult>(
    '/jianguoyun/backups/database',
    null,
    { params, timeout: 120000 },
  )
  return data
}
/** 提交 ES 历史题目导入，与坚果云连接状态无关。 */
export interface HistoryImportSubmission {
  status: string
  pendingTasksAhead: number
  submittedAt: string
  message: string
}

export async function importEsHistory(): Promise<HistoryImportSubmission> {
  const { data } = await client.post<HistoryImportSubmission>('/search/import-history')
  return data
}

export interface HistoryImportProgress {
  esDocumentCount: number | null
  enabled: boolean
  jobId: string | null
  state: 'IDLE' | 'QUEUED' | 'RUNNING' | 'SUCCEEDED' | 'PARTIAL' | 'FAILED' | 'INTERRUPTED'
  total: number | null
  processed: number
  succeeded: number
  failed: number
  failedIds: number[]
  tasksAheadAtSubmit: number
  submittedAt: string | null
  startedAt: string | null
  finishedAt: string | null
  updatedAt: string | null
  message: string
}

export async function getHistoryImportProgress(): Promise<HistoryImportProgress> {
  const { data } = await client.get<HistoryImportProgress>('/search/import-history/status')
  return data
}
