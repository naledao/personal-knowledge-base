import axios, { type AxiosError } from 'axios'
import router from '../router'
import { clearApiKey, getApiKey } from './auth'

export interface KnowledgeCategory {
  id: number
  name: string
  description: string | null
  sortOrder: number
  createdAt: string | null
  updatedAt: string | null
  iconDataUrl?: string | null
}

export interface CategoryIconResponse {
  categoryId: number
  iconDataUrl: string | null
}

export interface KnowledgeTopic {
  id: number
  categoryId: number
  title: string
  description: string | null
  sortOrder: number
  createdAt: string | null
  updatedAt: string | null
}

export type EntryType = 'note' | 'qa' | 'guide' | 'cheatsheet'

export const ENTRY_TYPE_META: Record<EntryType, { label: string; short: string }> = {
  note: { label: '知识笔记', short: '笔记' },
  qa: { label: '自测问答', short: '问答' },
  guide: { label: '实践指南', short: '指南' },
  cheatsheet: { label: '速查清单', short: '速查' },
}

export function normalizeEntryType(value?: string | null): EntryType {
  if (value === 'qa' || value === 'guide' || value === 'cheatsheet' || value === 'note') return value
  return 'note'
}

/** 知识条目数据结构与后端 KnowledgeQuestion 领域模型保持一致。 */
export interface KnowledgeQuestion {
  id: number
  topicId: number
  questionText: string
  answerText: string | null
  entryType?: EntryType
  summary?: string | null
  sourceUrl?: string | null
  starred?: boolean
  pinned?: boolean
  tags?: string[]
  sortOrder: number
  createdAt: string | null
  updatedAt: string | null
}

export interface KnowledgeTag {
  id: number
  name: string
  color: string | null
  entryCount: number
  createdAt: string | null
}

const client = axios.create({ baseURL: `${import.meta.env.BASE_URL}api`, timeout: 10000 })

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

/** 列表接口统一返回数据库分页结果，每页最多6条。 */
export interface PageResult<T> {
  pageNum: number
  pageSize: number
  total: number
  pages: number
  hasNext: boolean
  items: T[]
}

export async function getCategories(pageNum = 1): Promise<PageResult<KnowledgeCategory>> {
  const { data } = await client.get<PageResult<KnowledgeCategory>>('/categories', { params: { pageNum, pageSize: 6 } })
  return data
}

export async function getCategory(id: number): Promise<KnowledgeCategory> {
  const { data } = await client.get<KnowledgeCategory>(`/categories/${id}`)
  return data
}

/** 上传或替换分类自定义图标（128×128 PNG Data URL）。 */
export async function saveCategoryIcon(id: number, dataUrl: string): Promise<CategoryIconResponse> {
  const { data } = await client.put<CategoryIconResponse>(`/categories/${id}/icon`, { dataUrl })
  return data
}

/** 清除分类自定义图标，恢复默认匹配图标。 */
export async function deleteCategoryIcon(id: number): Promise<CategoryIconResponse> {
  const { data } = await client.delete<CategoryIconResponse>(`/categories/${id}/icon`)
  return data
}

export async function getTopics(categoryId?: number, pageNum = 1): Promise<PageResult<KnowledgeTopic>> {
  const { data } = await client.get<PageResult<KnowledgeTopic>>('/topics', { params: { categoryId, pageNum, pageSize: 6 } })
  return data
}

export async function getTopic(id: number): Promise<KnowledgeTopic> {
  const { data } = await client.get<KnowledgeTopic>(`/topics/${id}`)
  return data
}

export async function getTags(): Promise<KnowledgeTag[]> {
  const { data } = await client.get<KnowledgeTag[]>('/tags')
  return data
}

export type SearchMode = 'keyword' | 'exact' | 'smart'
export type SearchEngine = 'hybrid' | 'keyword_only' | 'mysql_fallback' | 'disabled'
export type SearchKind = 'category' | 'topic' | 'question'
export type SearchType = SearchKind | 'all'

/** 与后端 KnowledgeSearchResult.Hit 保持一致；excerpt 已在服务端截断。 */
export interface SearchHit {
  kind: SearchKind
  id: number
  title: string
  excerpt: string
  breadcrumb: string
  answerMatch: boolean
  score: number
  entryType?: EntryType | null
  summary?: string | null
  starred?: boolean
  pinned?: boolean
  tags?: string[]
}

/** 与后端 KnowledgeSearchResult 保持一致；page 为服务端修正后的实际页码。 */
export interface SearchResponse {
  keyword: string
  mode: SearchMode
  terms: string[]
  type: SearchType
  page: number
  size: number
  total: number
  totalPages: number
  counts: Record<SearchType, number>
  truncated: boolean
  items: SearchHit[]
  engine?: SearchEngine | null
}

export interface SearchParams {
  q: string
  mode?: SearchMode
  type?: SearchType
  entryType?: EntryType
  tag?: string
  starred?: boolean
  page?: number
  size?: number
}

/** 服务端搜索：匹配、排序和分页均由后端完成；传入 signal 以便取消过期请求。 */
export async function searchKnowledge(params: SearchParams, signal?: AbortSignal): Promise<SearchResponse> {
  const { data } = await client.get<SearchResponse>('/search', { params, signal, ...(params.mode === 'smart' ? { timeout: 30000 } : {}) })
  return data
}

/** 获取热门搜索词（按搜索次数排序）；没有数据时返回空数组。 */
export async function fetchHotKeywords(limit = 5): Promise<string[]> {
  const { data } = await client.get<string[]>('/search/hot-keywords', { params: { limit } })
  return data
}

/** 后端 400 响应为 ProblemDetail，detail 字段可直接展示。 */
export function errorDetail(error: unknown): string | undefined {
  if (!axios.isAxiosError(error)) return undefined
  const detail = (error.response?.data as { detail?: unknown } | undefined)?.detail
  return typeof detail === 'string' ? detail : undefined
}

export interface QuestionListFilters {
  entryType?: EntryType
  tag?: string
  starred?: boolean
  sort?: 'recent'
}

/** 按专题及可选条件分页获取知识条目列表。 */
export async function getQuestions(
  topicId?: number,
  pageNum = 1,
  filters?: QuestionListFilters,
  signal?: AbortSignal,
): Promise<PageResult<KnowledgeQuestion>> {
  const params: Record<string, unknown> = { pageNum, pageSize: 6 }
  if (topicId !== undefined) params.topicId = topicId
  if (filters?.entryType) params.entryType = filters.entryType
  if (filters?.tag) params.tag = filters.tag
  if (filters?.starred !== undefined) params.starred = filters.starred
  if (filters?.sort) params.sort = filters.sort
  const { data } = await client.get<PageResult<KnowledgeQuestion>>('/questions', { params, signal })
  return data
}

export async function getQuestion(id: number): Promise<KnowledgeQuestion> {
  const { data } = await client.get<KnowledgeQuestion>(`/questions/${id}`)
  return data
}

/** 轻量切换或设置星标收藏。 */
export async function toggleQuestionStar(id: number, starred?: boolean): Promise<KnowledgeQuestion> {
  const body = starred === undefined ? undefined : { starred }
  const { data } = await client.patch<KnowledgeQuestion>(`/questions/${id}/star`, body)
  return data
}

/** 轻量切换或设置专题置顶。 */
export async function toggleQuestionPin(id: number, pinned?: boolean): Promise<KnowledgeQuestion> {
  const body = pinned === undefined ? undefined : { pinned }
  const { data } = await client.patch<KnowledgeQuestion>(`/questions/${id}/pin`, body)
  return data
}

/** 相邻条目仅返回 ID 和标题，不加载完整正文。 */
export interface QuestionLink {
  id: number
  questionText: string
}

export interface QuestionNeighbors {
  previous: QuestionLink | null
  next: QuestionLink | null
}

export async function getQuestionNeighbors(id: number): Promise<QuestionNeighbors> {
  const { data } = await client.get<QuestionNeighbors>(`/questions/${id}/neighbors`)
  return data
}

/** 随手回顾结果：只含主键，前端据此跳转到条目详情页。 */
export interface RandomQuestion {
  id: number
}

/** 随手回顾抽取一篇条目；excludeId 用于避免连续抽到同一篇，知识库为空时后端返回 404。 */
export async function getRandomQuestion(excludeId?: number): Promise<RandomQuestion> {
  const { data } = await client.get<RandomQuestion>('/questions/random', { params: excludeId ? { excludeId } : undefined })
  return data
}

/** 随手回顾权重统计信息。 */
export interface RandomWeightStats {
  totalQuestions: number
  reviewedQuestions: number
  totalDraws: number
  minWeight: number
  maxWeight: number
}

/** 查询随手回顾全库权重统计。 */
export async function getRandomWeightStats(): Promise<RandomWeightStats> {
  const { data } = await client.get<RandomWeightStats>('/questions/random/stats')
  return data
}

/** 重置全库随手回顾权重为初始值 1。 */
export async function resetRandomWeights(): Promise<RandomWeightStats> {
  const { data } = await client.post<RandomWeightStats>('/questions/random/weights/reset')
  return data
}