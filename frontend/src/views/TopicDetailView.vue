<script setup lang="ts">
import { Home, ChevronRight, BookOpenText, ArrowUpRight, CircleHelp, AlertCircle, Pin, Star } from '@lucide/vue'
import axios from 'axios'
import { computed, ref, watch } from 'vue'
import { useCachedRoute } from '../router/useCachedRoute'
import {
  ENTRY_TYPE_META,
  getCategory,
  getQuestions,
  getTopic,
  normalizeEntryType,
  type KnowledgeCategory,
  type KnowledgeQuestion,
  type KnowledgeTopic,
} from '../api/knowledge'
import MarkdownContent from '../components/MarkdownContent.vue'
import ListPagination from '../components/ListPagination.vue'
import { readRememberedPage, rememberPage } from '../utils/pageMemory'
import { formatPromptPreview } from '../utils/questionPrompt'
import { usePageRefresh } from '../composables/usePageRefresh'

/** 专题详情按 ID 查询，条目列表通过数据库分页获取，置顶条目排在最前。 */
const route = useCachedRoute()
const topic = ref<KnowledgeTopic | null>(null)
const category = ref<KnowledgeCategory | null>(null)
const questions = ref<KnowledgeQuestion[]>([])
const questionPage = ref(1)
const questionPages = ref(0)
const questionTotal = ref(0)
const loading = ref(true)
const errorMessage = ref('')
const notFound = ref(false)
let requestVersion = 0

const sortedQuestions = computed(() =>
  [...questions.value].sort((a, b) => Number(Boolean(b.pinned)) - Number(Boolean(a.pinned)) || a.sortOrder - b.sortOrder || a.id - b.id),
)

function parseTopicId(value: unknown): number | null {
  if (typeof value !== 'string' || !/^[1-9][0-9]*$/.test(value)) return null
  const id = Number(value)
  return Number.isSafeInteger(id) ? id : null
}

function topicPageKey(id: number): string {
  return `topic:${id}`
}

async function loadTopic(resetPage = false, silent = false) {
  const version = ++requestVersion
  const topicId = parseTopicId(route.params.id)
  if (resetPage) questionPage.value = topicId === null ? 1 : readRememberedPage(topicPageKey(topicId))
  if (!silent) {
    topic.value = null
    category.value = null
    questions.value = []
    loading.value = true
    errorMessage.value = ''
    notFound.value = false
  }
  if (topicId === null) {
    topic.value = null
    category.value = null
    questions.value = []
    notFound.value = true
    loading.value = false
    return
  }
  try {
    const current = await getTopic(topicId)
    if (version !== requestVersion) return
    const [currentCategory, result] = await Promise.all([
      getCategory(current.categoryId),
      getQuestions(topicId, questionPage.value),
    ])
    if (version !== requestVersion) return
    topic.value = current
    category.value = currentCategory
    questionPages.value = result.pages
    questionTotal.value = result.total
    errorMessage.value = ''
    notFound.value = false
    if (questionPage.value > Math.max(1, result.pages)) {
      questionPage.value = Math.max(1, result.pages)
      rememberPage(topicPageKey(topicId), Math.max(1, result.pages))
      await loadTopic(false, silent)
      return
    }
    questions.value = result.items
  } catch (error) {
    if (version !== requestVersion) return
    if (axios.isAxiosError(error) && error.response?.status === 404) {
      topic.value = null
      category.value = null
      questions.value = []
      errorMessage.value = ''
      notFound.value = true
    } else {
      console.error('专题详情加载失败', error)
      if (silent) throw error
      errorMessage.value = '专题数据加载失败，请检查网络连接后重试。'
    }
  } finally {
    if (!silent && version === requestVersion) loading.value = false
  }
}

async function handlePageRefresh() {
  if (loading.value) return
  const silent = !errorMessage.value && !notFound.value && topic.value !== null
  await loadTopic(false, silent)
}

function changeQuestionPage(page: number) {
  if (loading.value || page < 1 || page > questionPages.value || page === questionPage.value) return
  const topicId = parseTopicId(route.params.id)
  if (topicId !== null) rememberPage(topicPageKey(topicId), page)
  questionPage.value = page
  void loadTopic()
}

watch(() => route.params.id, () => { void loadTopic(true) }, { immediate: true })
usePageRefresh(handlePageRefresh)
</script>

<template>
  <div class="topic-page">
    <nav class="breadcrumb" aria-label="面包屑导航">
      <RouterLink to="/"><Home :size="15" aria-hidden="true" />首页</RouterLink>
      <template v-if="category">
        <ChevronRight class="crumb-sep" :size="15" aria-hidden="true" />
        <RouterLink :to="`/categories/${category.id}`">{{ category.name }}</RouterLink>
      </template>
      <ChevronRight class="crumb-sep" :size="15" aria-hidden="true" />
      <span aria-current="page">{{ topic?.title || '专题详情' }}</span>
    </nav>

    <div v-if="loading" class="skeleton-page" role="status" aria-label="加载专题详情中">
      <div class="skeleton-card skeleton-hero" aria-hidden="true">
        <div class="skeleton-line skeleton-line-xl skeleton-shimmer" style="width: 44%"></div>
        <div class="skeleton-line skeleton-shimmer" style="width: 82%"></div>
      </div>
      <div class="skeleton-list" aria-hidden="true">
        <div v-for="n in 4" :key="n" class="skeleton-card skeleton-row">
          <div class="skeleton-line skeleton-line-lg skeleton-shimmer" style="width: 68%"></div>
          <div class="skeleton-line skeleton-shimmer" style="width: 46%"></div>
        </div>
      </div>
    </div>

    <section v-else-if="notFound" class="state-card">
      <div class="state-icon" aria-hidden="true"><CircleHelp :size="34" /></div>
      <h1>未找到对应专题</h1>
      <p>该专题可能已被移除，或链接地址不正确。</p>
      <RouterLink class="primary-link" to="/">返回首页</RouterLink>
    </section>

    <section v-else-if="errorMessage" class="state-card" role="alert">
      <div class="state-icon is-error" aria-hidden="true"><AlertCircle :size="34" /></div>
      <h1>专题加载失败</h1>
      <p>{{ errorMessage }}</p>
      <button type="button" class="primary-link" @click="loadTopic()">重新加载</button>
    </section>

    <template v-else-if="topic">
      <header class="topic-hero">
        <div class="hero-main">
          <h1>{{ topic.title }}</h1>
          <MarkdownContent v-if="topic.description" class="hero-description" size="compact" :source="topic.description" />
          <div class="hero-meta">
            <span class="meta-pill"><strong>{{ questionTotal }}</strong> 篇知识条目</span>
            <RouterLink class="category-link" :to="`/categories/${topic.categoryId}`">返回分类 <ArrowUpRight :size="17" aria-hidden="true" /></RouterLink>
          </div>
        </div>
      </header>

      <section class="questions-section" aria-labelledby="questions-heading">
        <div class="section-heading">
          <div>
            <h2 id="questions-heading"><BookOpenText :size="23" aria-hidden="true" />专题内容</h2>
          </div>
        </div>

        <ol v-if="sortedQuestions.length" class="question-list">
          <li v-for="(question, index) in sortedQuestions" :key="question.id">
            <RouterLink class="question-card stagger-enter" :class="{ 'is-pinned': question.pinned }" :style="{ '--stagger-index': index }" :to="`/entries/${question.id}`">
              <span class="question-number">{{ String((questionPage - 1) * 6 + index + 1).padStart(2, '0') }}</span>
              <span class="question-main">
                <span class="entry-topline">
                  <span :class="['entry-type-badge', `type-${normalizeEntryType(question.entryType)}`]">{{ ENTRY_TYPE_META[normalizeEntryType(question.entryType)].short }}</span>
                  <span v-if="question.pinned" class="entry-flag flag-pin"><Pin :size="11" aria-hidden="true" />置顶</span>
                  <span v-if="question.starred" class="entry-flag flag-star"><Star :size="11" aria-hidden="true" />星标</span>
                </span>
                <strong>{{ formatPromptPreview(question.questionText) }}</strong>
                <span v-if="question.summary" class="entry-summary">{{ formatPromptPreview(question.summary) }}</span>
                <span v-if="question.tags?.length" class="entry-tags">
                  <span v-for="tag in question.tags" :key="tag" class="entry-tag"># {{ tag }}</span>
                </span>
              </span>
              <span class="question-arrow" aria-hidden="true"><ArrowUpRight :size="21" /></span>
            </RouterLink>
          </li>
        </ol>

        <div v-else class="empty-state">
          <div class="empty-symbol" aria-hidden="true"><BookOpenText :size="30" /></div>
          <h3>暂无知识条目</h3>
          <RouterLink class="return-link" :to="`/categories/${topic.categoryId}`">浏览其他专题 →</RouterLink>
        </div>
        <ListPagination :page-num="questionPage" :pages="questionPages" :loading="loading" @change="changeQuestionPage" />
      </section>
    </template>
  </div>
</template>

<style scoped>
.topic-page { padding: 0; color: #0f172a; }
.breadcrumbs { display: flex; align-items: center; gap: 8px; margin-bottom: var(--breadcrumb-gap); font-size: 13px; color: #64748b; }
.breadcrumbs a { display: inline-flex; align-items: center; gap: 5px; color: #475569; text-decoration: none; }
.breadcrumbs a:hover { color: #2563eb; }
.breadcrumbs > svg { flex-shrink: 0; color: #94a3b8; }
.current-crumb { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.topic-hero { display: flex; justify-content: space-between; align-items: center; gap: 20px; overflow: hidden; padding: var(--hero-padding-y) var(--hero-padding-x); border: 1px solid #ddd6fe; border-radius: var(--hero-radius); background: #f7f8fd; }
.hero-main { position: relative; z-index: 1; min-width: 0; }
.topic-hero h1 { margin: 0; font-size: clamp(22px, 2.8vw, 28px); line-height: 1.3; overflow-wrap: anywhere; }
.hero-description { max-width: 680px; margin: 8px 0 12px; color: #475569; font-size: 14px; }
.hero-meta { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; }
.meta-pill { display: inline-flex; gap: 6px; align-items: baseline; padding: 6px 12px; border: 1px solid #ddd6fe; border-radius: 99px; background: #fff; font-size: 13px; color: #475569; }
.meta-pill strong { color: #6d28d9; font-size: 16px; }
.category-link { display: inline-flex; align-items: center; gap: 5px; color: #6d28d9; font-size: 13px; font-weight: 600; }
.questions-section { padding-top: var(--section-gap); }
.section-heading { display: flex; justify-content: space-between; align-items: end; gap: 12px; margin-bottom: var(--section-heading-gap); }
.section-heading h2 { display: inline-flex; align-items: center; gap: 9px; margin: 0; font-size: 19px; }
.section-heading h2 > svg { width: 19px; height: 19px; color: #7955cb; flex-shrink: 0; }
.question-list { display: grid; grid-template-columns: 1fr; gap: 8px; margin: 0; padding: 0; list-style: none; }
.question-card { display: flex; align-items: center; gap: 12px; padding: 12px 16px; border: 1px solid #e2e8f0; border-radius: var(--card-radius); background: #fff; color: inherit; text-decoration: none; transition: transform .18s, border-color .18s, box-shadow .18s; }
.question-card:hover { transform: translateY(-2px); border-color: #c4b5fd; box-shadow: 0 10px 24px #6d28d914; }
.question-card:active { transform: scale(0.982); background: #faf8ff; border-color: #c4b5fd; transition-duration: 100ms; }
.question-skeleton-row { display: flex; align-items: center; gap: 12px; padding: 12px 16px; }
.skeleton-num { width: 36px; height: 36px; flex-shrink: 0; border-radius: 9px; }
.question-card:focus-visible, .breadcrumbs a:focus-visible, .primary-action:focus-visible, .return-link:focus-visible { outline: 3px solid #7c3aed; outline-offset: 3px; }
.question-number { display: grid; place-items: center; flex: 0 0 36px; height: 36px; border-radius: 9px; background: #f5f3ff; color: #7c3aed; font-size: 13px; font-weight: 800; }
.question-main { display: flex; flex: 1; flex-direction: column; gap: 4px; min-width: 0; }
.question-main strong { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; line-height: 1.45; font-size: 15px; overflow-wrap: anywhere; }
.question-arrow { display: grid; place-items: center; flex-shrink: 0; width: 28px; height: 28px; border-radius: 8px; background: #f2effd; color: #7c3aed; }
.question-arrow svg { width: 17px; height: 17px; }
.state-panel, .empty-state { padding: 36px 20px; border: 1px solid #e2e8f0; border-radius: 14px; background: #fff; text-align: center; }
.state-panel h1, .empty-state h3 { margin: 0 0 8px; font-size: 19px; }
.state-panel p, .empty-state p { margin: 0 auto 16px; color: #64748b; font-size: 14px; line-height: 1.65; }
.state-symbol, .empty-symbol { display: grid; place-items: center; width: 48px; height: 48px; margin: 0 auto 12px; border-radius: 14px; background: #f5f3ff; color: #7c3aed; }
.primary-action { display: inline-block; padding: 9px 18px; border: 0; border-radius: 9px; background: #7c3aed; color: #fff; font: inherit; font-size: 14px; font-weight: 600; text-decoration: none; cursor: pointer; }
.primary-action { transition: background .18s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.primary-action:hover { background: #6d28d9; }
.primary-action:active { transform: scale(0.96); }
.return-link { color: #6d28d9; font-size: 14px; font-weight: 600; }
.loading-spinner { display: block; width: 34px; height: 34px; margin: 0 auto 14px; border: 3px solid #ede9fe; border-top-color: #7c3aed; border-radius: 50%; animation: spin .9s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 640px) {
  .section-heading h2 { font-size: 18px; }
  .question-card { padding: 11px 12px; gap: 10px; }
  .question-number { flex-basis: 32px; height: 32px; font-size: 12px; }
  .question-main strong { font-size: 14px; }
  .state-panel, .empty-state { padding: 28px 16px; }
}
@media (prefers-reduced-motion: reduce) {
  .question-card { transition: none; }
  .question-card:hover, .question-card:active, .primary-action:active { transform: none; }
  .loading-spinner { animation: none; }
}
.question-card.is-pinned { border-color: #bfdbfe; background: linear-gradient(180deg, #f8fbff, #ffffff); }
.question-main { display: flex; flex-direction: column; gap: 6px; min-width: 0; }
.entry-topline { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
.entry-type-badge { display: inline-flex; align-items: center; padding: 2px 8px; border-radius: 999px; font-size: 11px; font-weight: 700; }
.entry-type-badge.type-note { background: #eff6ff; color: #1d4ed8; }
.entry-type-badge.type-qa { background: #fef3c7; color: #b45309; }
.entry-type-badge.type-guide { background: #ecfdf5; color: #047857; }
.entry-type-badge.type-cheatsheet { background: #f3e8ff; color: #7e22ce; }
.entry-flag { display: inline-flex; align-items: center; gap: 3px; padding: 2px 7px; border-radius: 999px; font-size: 11px; font-weight: 700; }
.flag-pin { background: #e0f2fe; color: #0369a1; }
.flag-star { background: #fef9c3; color: #a16207; }
.entry-summary { font-size: 13px; line-height: 1.55; color: #64748b; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.entry-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 2px; }
.entry-tag { padding: 1px 8px; border-radius: 999px; background: #f1f5f9; color: #475569; font-size: 11px; font-weight: 600; }
</style>