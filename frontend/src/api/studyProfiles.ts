import axios, { type AxiosError } from 'axios'
import router from '../router'
import { clearApiKey, getApiKey } from './auth'

export type QuizScopeSource = 'profile' | 'kb_category' | 'kb_topic'

/** 学习与出题画像完整配置（对应后端 StudyProfileDetail）。 */
export interface StudyProfileDetail {
  profileCode: string
  name: string
  isDefault: boolean
  scopeSource: QuizScopeSource
  topics: string[]
  techStackRule: string
  explainStyleRule: string
  quizPhrasingPreference: string
  postQuizAction: string
}

/** 保存或更新学习画像请求体。 */
/** 单个出题范围条目的权重与实时抽中概率。 */
export interface StudyScopeWeightItem {
  topicName: string
  weight: number
  drawCount: number
  drawProbability: number
  lastDrawnAt: string | null
}

/** 学习画像出题范围权重分布与统计摘要。 */
export interface StudyScopeWeightSummary {
  profileCode: string
  scopeSource: QuizScopeSource
  totalCount: number
  totalDraws: number
  minWeight: number
  maxWeight: number
  items: StudyScopeWeightItem[]
}

export interface SaveStudyProfileRequest {
  name: string
  isDefault: boolean
  scopeSource: QuizScopeSource
  topics: string[]
  techStackRule: string
  explainStyleRule: string
  quizPhrasingPreference: string
  postQuizAction: string
}

interface ProblemDetailBody {
  detail?: string
  title?: string
}

const client = axios.create({ baseURL: `${import.meta.env.BASE_URL}api`, timeout: 20000 })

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

export async function listStudyProfiles(): Promise<StudyProfileDetail[]> {
  const { data } = await client.get<StudyProfileDetail[]>('/study-profiles')
  return data
}

export async function saveStudyProfile(
  profileCode: string,
  payload: SaveStudyProfileRequest,
): Promise<StudyProfileDetail> {
  const { data } = await client.put<StudyProfileDetail>(`/study-profiles/${encodeURIComponent(profileCode)}`, payload)
  return data
}

export async function setDefaultStudyProfile(profileCode: string): Promise<StudyProfileDetail> {
  const { data } = await client.post<StudyProfileDetail>(`/study-profiles/${encodeURIComponent(profileCode)}/default`)
  return data
}

export async function getStudyScopeWeights(
  profileCode: string,
  scopeSource?: QuizScopeSource,
): Promise<StudyScopeWeightSummary> {
  const { data } = await client.get<StudyScopeWeightSummary>(
    `/study-profiles/${encodeURIComponent(profileCode)}/weights`,
    { params: scopeSource ? { scopeSource } : undefined },
  )
  return data
}

export async function resetStudyScopeWeights(
  profileCode: string,
  scopeSource?: QuizScopeSource,
): Promise<StudyScopeWeightSummary> {
  const { data } = await client.post<StudyScopeWeightSummary>(
    `/study-profiles/${encodeURIComponent(profileCode)}/weights/reset`,
    scopeSource ? { scopeSource } : {},
  )
  return data
}

export async function deleteStudyProfile(profileCode: string): Promise<void> {
  await client.delete(`/study-profiles/${encodeURIComponent(profileCode)}`)
}

export function extractStudyProfileError(err: unknown, fallback = '操作失败，请稍后重试。'): string {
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
