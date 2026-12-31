import axios, { type AxiosError, type AxiosRequestConfig } from 'axios'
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

interface JianguoyunRequestConfig extends AxiosRequestConfig {
  /** 为 true 时，401 响应仅局部报错，不清空本地 API Key 也不跳转密钥页。 */
  skipAuthRedirect?: boolean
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
    const skipAuthRedirect = Boolean((error.config as JianguoyunRequestConfig | undefined)?.skipAuthRedirect)
    if (error.response?.status === 401 && !skipAuthRedirect) {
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
    if (err.code === 'ECONNABORTED' || err.code === 'ETIMEDOUT') {
      return '请求超时，请稍后重试。'
    }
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
function parseDownloadFileName(contentDisposition: string | undefined, fallback: string): string {
  if (contentDisposition) {
    const utf8Match = /filename\*=UTF-8''([^;\r\n]+)/i.exec(contentDisposition)
    if (utf8Match?.[1]) {
      try {
        return decodeURIComponent(utf8Match[1].trim())
      } catch {
        return utf8Match[1].trim()
      }
    }
    const asciiMatch = /filename="?([^";\r\n]+)"?/i.exec(contentDisposition)
    if (asciiMatch?.[1]) {
      return asciiMatch[1].trim()
    }
  }
  return fallback
}

/** 流式下载坚果云工作目录内指定文件并触发浏览器保存。 */
export async function downloadJianguoyunFile(
  relativePath: string,
  fallbackFileName?: string,
): Promise<void> {
  try {
    const downloadConfig: JianguoyunRequestConfig = {
      params: { path: relativePath },
      responseType: 'blob',
      timeout: 120000,
      skipAuthRedirect: true,
    }
    const response = await client.get<Blob>('/jianguoyun/files/download', downloadConfig)
    const defaultName = fallbackFileName || relativePath.split('/').pop() || 'download'
    const fileName = parseDownloadFileName(
      typeof response.headers['content-disposition'] === 'string'
        ? response.headers['content-disposition']
        : undefined,
      defaultName,
    )
    const url = URL.createObjectURL(response.data)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = fileName
    anchor.style.display = 'none'
    document.body.appendChild(anchor)
    anchor.click()
    anchor.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (err) {
    if (axios.isAxiosError(err) && err.response?.data instanceof Blob) {
      if (err.response.status === 401) {
        throw new Error('API Key 未配置或已失效，请先完成 API Key 验证。')
      }
      try {
        const text = await err.response.data.text()
        const body = JSON.parse(text) as ProblemDetailBody
        if (body.detail) throw new Error(body.detail)
        if (body.title) throw new Error(body.title)
      } catch (parseErr) {
        if (parseErr instanceof Error && !(parseErr instanceof SyntaxError)) {
          throw parseErr
        }
      }
    }
    throw err
  }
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
