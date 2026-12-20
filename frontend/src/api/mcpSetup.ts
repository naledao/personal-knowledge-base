import axios, { type AxiosError } from 'axios'
import router from '../router'
import { clearApiKey, getApiKey } from './auth'

/** 出题后动作设置（对应后端 PostQuizActionSettings）。 */
export interface PostQuizActionSettings {
  postQuizAction: string
  revision: number
}

/** 出题表述偏好设置（对应后端 QuizPhrasingPreferenceSettings）。 */
export interface QuizPhrasingPreferenceSettings {
  quizPhrasingPreference: string
  revision: number
}

interface ProblemDetailBody {
  detail?: string
  title?: string
}

const client = axios.create({ baseURL: '/api', timeout: 20000 })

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

export async function getPostQuizActionSettings(): Promise<PostQuizActionSettings> {
  const { data } = await client.get<PostQuizActionSettings>('/mcp-setup/post-quiz-action')
  return data
}

export async function updatePostQuizActionSettings(postQuizAction: string): Promise<PostQuizActionSettings> {
  const { data } = await client.put<PostQuizActionSettings>('/mcp-setup/post-quiz-action', {
    postQuizAction,
  })
  return data
}

export async function getQuizPhrasingPreferenceSettings(): Promise<QuizPhrasingPreferenceSettings> {
  const { data } = await client.get<QuizPhrasingPreferenceSettings>('/mcp-setup/quiz-phrasing-preference')
  return data
}

export async function updateQuizPhrasingPreferenceSettings(
  quizPhrasingPreference: string,
): Promise<QuizPhrasingPreferenceSettings> {
  const { data } = await client.put<QuizPhrasingPreferenceSettings>('/mcp-setup/quiz-phrasing-preference', {
    quizPhrasingPreference,
  })
  return data
}

export function extractMcpSetupError(err: unknown, fallback = '操作失败，请稍后重试。'): string {
  if (axios.isAxiosError(err)) {
    if (err.response?.status === 401) {
      return 'API Key 未配置或已失效，请先完成访问密钥验证。'
    }
    const body = err.response?.data as ProblemDetailBody | undefined
    if (body?.detail) return body.detail
    if (body?.title) return body.title
    if (!err.response) return '无法连接后端服务，请确认后端已启动。'
  }
  return err instanceof Error && err.message ? err.message : fallback
}