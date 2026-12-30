<script setup lang="ts">
import { Search, FolderOpen, Layers3, BookOpenText, SearchX, AlertCircle, ArrowUpRight, Star, Tag, X, LoaderCircle } from '@lucide/vue'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter, type LocationQueryRaw } from 'vue-router'
import { useCachedRoute } from '../router/useCachedRoute'
import { rememberedSearchMode, rememberSearchMode, SEARCH_MODE_OPTIONS_WITH_ICONS } from '../utils/searchModeMemory'
import SearchModeSelect from '../components/SearchModeSelect.vue'
import HelpButton from '../components/HelpButton.vue'
import HelpModal from '../components/HelpModal.vue'
import { formatPromptPreview } from '../utils/questionPrompt'
import { usePageRefresh } from '../composables/usePageRefresh'
import {
  ENTRY_TYPE_META,
  errorDetail,
  fetchHotKeywords,
  getQuestions,
  getTags,
  normalizeEntryType,
  searchKnowledge,
  type EntryType,
  type KnowledgeQuestion,
  type KnowledgeTag,
  type PageResult,
  type SearchHit,
  type SearchKind,
  type SearchMode,
  type SearchResponse,
  type SearchType,
} from '../api/knowledge'

/**
 * 搜索页：支持关键词搜索、精确 ID 搜索、以及按条目类型 / 标签 / 星标组合筛选。
 * 无关键词但选择了筛选条件时，直接按条件分页浏览知识条目。
 */
const PAGE_SIZE = 8
const MAX_KEYWORD_LENGTH = 100
const MODES: SearchMode[] = ['keyword', 'exact', 'smart']
const TYPES: SearchType[] = ['all', 'category', 'topic', 'question']
const ENTRY_TYPES: EntryType[] = ['note', 'qa', 'guide', 'cheatsheet']
const typeLabels: Record<SearchType, string> = { all: '全部', category: '分类', topic: '专题', question: '条目' }
const kindLabels: Record<SearchKind, string> = { category: '知识分类', topic: '知识专题', question: '知识条目' }
const kindPaths: Record<SearchKind, string> = { category: '/categories', topic: '/topics', question: '/entries' }
const HOT_KEYWORD_LIMIT = 5

const suggestions = ref<string[]>([])
const showSmartHelp = ref(false)
const engineLabels = {
  hybrid: '语义 + 关键词',
  keyword_only: '仅索引关键词',
  mysql_fallback: '数据库降级',
  disabled: '智能搜索未启用',
}
const allTags = ref<KnowledgeTag[]>([])

const route = useCachedRoute()
const router = useRouter()

function queryString(value: unknown): string {
  return typeof value === 'string' ? value : Array.isArray(value) && typeof value[0] === 'string' ? value[0] : ''
}

const keyword = computed(() => queryString(route.query.q).trim())
const urlMode = computed<SearchMode | null>(() => {
  const value = queryString(route.query.mode) as SearchMode
  return MODES.includes(value) ? value : null
})
const activeMode = computed<SearchMode>(() => urlMode.value ?? 'keyword')
const modeModel = computed<SearchMode>({
  get: () => activeMode.value,
  set: (value) => rememberSearchMode(value),
})
const activeType = computed<SearchType>(() => {
  const value = queryString(route.query.type) as SearchType
  return TYPES.includes(value) ? value : 'all'
})
const activeEntryType = computed<EntryType | ''>(() => {
  const value = queryString(route.query.entryType) as EntryType
  return ENTRY_TYPES.includes(value) ? value : ''
})
const activeTag = computed(() => queryString(route.query.tag).trim())
const activeStarred = computed(() => queryString(route.query.starred) === 'true')
const hasFacetFilter = computed(() => Boolean(activeEntryType.value || activeTag.value || activeStarred.value))
const page = computed(() => {
  const value = Number.parseInt(queryString(route.query.page), 10)
  return Number.isFinite(value) && value > 0 ? value : 1
})

const searchInput = ref('')
const loading = ref(false)
const errorMessage = ref('')
const result = ref<SearchResponse | null>(null)
const browseResult = ref<PageResult<KnowledgeQuestion> | null>(null)
// 仅记录成功展示的查询条件，页码不参与比较。
const queryContext = computed(() => JSON.stringify([
  keyword.value, activeMode.value, activeType.value, activeEntryType.value, activeTag.value, activeStarred.value,
]))
const loadedContext = ref<string | null>(null)
let controller: AbortController | null = null

async function runSearch(silent = false) {
  controller?.abort()
  if (!keyword.value && !hasFacetFilter.value) {
    controller = null
    loadedContext.value = null
    result.value = null
    browseResult.value = null
    errorMessage.value = ''
    loading.value = false
    return
  }
  const context = queryContext.value
  const current = new AbortController()
  controller = current
  if (!silent) {
    loading.value = true
    errorMessage.value = ''
  }
  try {
    if (keyword.value) {
      const data = await searchKnowledge(
        {
          q: keyword.value,
          mode: activeMode.value,
          type: activeType.value,
          entryType: activeEntryType.value || undefined,
          tag: activeTag.value || undefined,
          starred: activeStarred.value ? true : undefined,
          page: page.value,
          size: PAGE_SIZE,
        },
        current.signal,
      )
      if (current.signal.aborted) return
      browseResult.value = null
      result.value = data
      errorMessage.value = ''
      loadedContext.value = context
      if (data.page !== page.value) void updateQuery({ page: data.page }, true)
    } else {
      const data = await getQuestions(
        undefined,
        page.value,
        {
          entryType: activeEntryType.value || undefined,
          tag: activeTag.value || undefined,
          starred: activeStarred.value ? true : undefined,
        },
        current.signal,
      )
      if (current.signal.aborted) return
      result.value = null
      browseResult.value = data
      errorMessage.value = ''
      loadedContext.value = context
    }
  } catch (error) {
    if (current.signal.aborted) return
    console.error('搜索失败', error)
    if (silent) throw error
    result.value = null
    browseResult.value = null
    loadedContext.value = null
    errorMessage.value = errorDetail(error) ?? '搜索服务暂时不可用，请检查网络连接后重试。'
  } finally {
    if (controller === current) {
      if (!silent) loading.value = false
      controller = null
    }
  }
}

async function handlePageRefresh() {
  if (loading.value) return
  const hasQuery = Boolean(keyword.value || hasFacetFilter.value)
  const silentSearch = hasQuery && !errorMessage.value && Boolean(result.value || browseResult.value)
  // 错误/空白重试态下，辅助请求失败不向外抛错，避免误弹「已保留原内容」提示。
  const swallowAuxError = hasQuery && !silentSearch
  const tagsTask = getTags().then((list) => { allTags.value = list })
  const tasks: Promise<unknown>[] = [
    swallowAuxError ? tagsTask.catch(() => {}) : tagsTask,
  ]
  if (activeMode.value === 'keyword') {
    const hotTask = fetchHotKeywords(HOT_KEYWORD_LIMIT).then((list) => { suggestions.value = list })
    tasks.push(swallowAuxError ? hotTask.catch(() => {}) : hotTask)
  }
  if (hasQuery) {
    tasks.push(runSearch(silentSearch))
  }
  const results = await Promise.allSettled(tasks)
  const firstRejected = results.find((item) => item.status === 'rejected')
  if (firstRejected && firstRejected.status === 'rejected') {
    throw firstRejected.reason
  }
}

function updateQuery(
  patch: { q?: string; mode?: SearchMode; type?: SearchType; entryType?: EntryType | ''; tag?: string; starred?: boolean; page?: number },
  replace = false,
) {
  const q = patch.q !== undefined ? patch.q : keyword.value
  const mode = patch.mode ?? activeMode.value
  const type = patch.type ?? activeType.value
  const entryType = patch.entryType !== undefined ? patch.entryType : activeEntryType.value
  const tag = patch.tag !== undefined ? patch.tag : activeTag.value
  const starred = patch.starred !== undefined ? patch.starred : activeStarred.value
  const nextPage = patch.page ?? page.value
  const query: LocationQueryRaw = {}
  if (q) query.q = q
  if (mode !== 'keyword') query.mode = mode
  if (q && mode === 'keyword' && type !== 'all') query.type = type
  if (entryType) query.entryType = entryType
  if (tag) query.tag = tag
  if (starred) query.starred = 'true'
  if ((q || entryType || tag || starred) && nextPage > 1) query.page = String(nextPage)
  const location = { name: 'search' as const, query }
  return replace ? router.replace(location) : router.push(location)
}

function submitSearch() {
  const q = searchInput.value.trim().slice(0, MAX_KEYWORD_LENGTH)
  if (q === keyword.value && activeType.value === 'all' && page.value === 1) void runSearch()
  else void updateQuery({ q, type: 'all', page: 1 })
}

function setMode(value: SearchMode) {
  if (value === activeMode.value) return
  rememberSearchMode(value)
  const trimmed = searchInput.value.trim().slice(0, MAX_KEYWORD_LENGTH)
  const canCarryQuery = value !== 'exact' ? trimmed.length > 0 : /^[1-9]\d*$/.test(trimmed)
  if (!canCarryQuery) searchInput.value = ''
  void updateQuery({ q: canCarryQuery ? trimmed : '', mode: value, type: 'all', page: 1 })
}

function searchSuggestion(value: string) {
  searchInput.value = value
  submitSearch()
}

function setType(value: SearchType) {
  if (value !== activeType.value) void updateQuery({ type: value, page: 1 })
}

function setEntryType(value: EntryType | '') {
  const next = activeEntryType.value === value ? '' : value
  void updateQuery({ entryType: next, page: 1 })
}

function setTag(value: string) {
  const next = activeTag.value === value ? '' : value
  void updateQuery({ tag: next, page: 1 })
}

function toggleStarredFilter() {
  void updateQuery({ starred: !activeStarred.value, page: 1 })
}

function clearFacetFilters() {
  void updateQuery({ entryType: '', tag: '', starred: false, page: 1 })
}

function goToPage(value: number) {
  if (loading.value) return
  if (keyword.value) {
    if (!result.value || value < 1 || value > result.value.totalPages || value === result.value.page) return
  } else if (browseResult.value) {
    if (value < 1 || value > browseResult.value.pages || value === browseResult.value.pageNum) return
  } else {
    return
  }
  void updateQuery({ page: value })
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

const filters = computed(() => TYPES.map((value) => ({
  value,
  label: typeLabels[value],
  count: result.value?.counts[value] ?? 0,
})))

const visibleTags = computed(() => {
  const top = allTags.value.filter((item) => item.entryCount > 0).slice(0, 12)
  if (activeTag.value && !top.some((item) => item.name === activeTag.value)) {
    return [{ id: -1, name: activeTag.value, color: null, entryCount: 0, createdAt: null }, ...top]
  }
  return top
})

const showSkeleton = computed(() => loading.value && (loadedContext.value !== queryContext.value || (!result.value && !browseResult.value)))
const terms = computed(() => result.value?.terms ?? [])

function hitPath(item: SearchHit) {
  return `${kindPaths[item.kind]}/${item.id}`
}

function highlighted(value: string): { text: string; hit: boolean }[] {
  if (!terms.value.length || !value) return [{ text: value, hit: false }]
  const lower = value.toLocaleLowerCase()
  const pieces: { text: string; hit: boolean }[] = []
  let cursor = 0
  while (cursor < value.length) {
    let next = value.length
    let length = 0
    for (const term of terms.value) {
      const at = lower.indexOf(term, cursor)
      if (at >= 0 && (at < next || (at === next && term.length > length))) {
        next = at
        length = term.length
      }
    }
    if (!length) {
      pieces.push({ text: value.slice(cursor), hit: false })
      break
    }
    if (next > cursor) pieces.push({ text: value.slice(cursor, next), hit: false })
    pieces.push({ text: value.slice(next, next + length), hit: true })
    cursor = next + length
  }
  return pieces
}

watch(keyword, (value) => { searchInput.value = value }, { immediate: true })
watch([keyword, urlMode], () => {
  if (urlMode.value || keyword.value || hasFacetFilter.value) {
    rememberSearchMode(activeMode.value)
    return
  }
  const saved = rememberedSearchMode.value
  if (saved !== 'keyword') void updateQuery({ mode: saved }, true)
}, { immediate: true })

watch([keyword, activeMode, activeType, activeEntryType, activeTag, activeStarred, page], () => {
  void runSearch()
}, { immediate: true })

watch(rememberedSearchMode, (value) => {
  if (router.currentRoute.value.fullPath !== route.fullPath) return
  if (value !== activeMode.value) setMode(value)
})

watch(activeMode, (mode) => {
  if (mode === 'keyword') void fetchHotKeywords(HOT_KEYWORD_LIMIT).then((list) => { suggestions.value = list }).catch(() => {})
}, { immediate: true })

usePageRefresh(handlePageRefresh)

onMounted(() => {
  void getTags().then((list) => { allTags.value = list }).catch(() => {})
})

onBeforeUnmount(() => controller?.abort())
</script>

<template>
  <div class="search-page">
    <section class="search-hero" aria-labelledby="search-title">
      <div class="hero-head">
        <h1 id="search-title"><Search :size="29" aria-hidden="true" />搜索知识库</h1>
        <HelpButton label="查看搜索说明" @click="showSmartHelp = true" />
      </div>
      <p v-if="activeMode !== 'smart'" class="hero-hint">
        <template v-if="activeMode === 'exact'">精确搜索目前仅支持按条目 ID 查找，输入正整数编号直接定位对应知识条目。</template>
        <template v-else>支持空格分隔多个关键词（同时命中），也可结合条目类型、标签与星标组合筛选。</template>
      </p>
      <form class="search-form" role="search" @submit.prevent="submitSearch">
        <Search class="input-icon" :size="20" aria-hidden="true" />
        <SearchModeSelect v-model="modeModel" :options="SEARCH_MODE_OPTIONS_WITH_ICONS" variant="home" />
        <input
          v-model="searchInput"
          type="search"
          :inputmode="activeMode === 'exact' ? 'numeric' : 'search'"
          :maxlength="MAX_KEYWORD_LENGTH"
          aria-label="搜索知识库"
          :placeholder="activeMode === 'exact' ? '输入条目 ID（如 42）' : '输入知识库关键词'"
          autocomplete="off"
        />
        <button type="submit" :aria-busy="loading">
          <LoaderCircle v-if="loading" :size="14" class="search-spinner" aria-hidden="true" />搜索
        </button>
      </form>

      <div v-if="activeMode === 'keyword' && suggestions.length" class="suggestions">
        <span class="suggestions-label">热门搜索</span>
        <button v-for="item in suggestions" :key="item" type="button" class="suggestion-chip" @click="searchSuggestion(item)">{{ item }}</button>
      </div>

      <div class="facet-bar" aria-label="知识条目多维筛选">
        <div class="facet-group">
          <button type="button" class="facet-chip" :class="{ 'is-active': !activeEntryType }" @click="setEntryType('')">全部类型</button>
          <button
            v-for="et in ENTRY_TYPES"
            :key="et"
            type="button"
            class="facet-chip"
            :class="{ 'is-active': activeEntryType === et }"
            @click="setEntryType(et)"
          >{{ ENTRY_TYPE_META[et].label }}</button>
          <button type="button" class="facet-chip facet-star" :class="{ 'is-active': activeStarred }" @click="toggleStarredFilter">
            <Star :size="13" :fill="activeStarred ? 'currentColor' : 'none'" aria-hidden="true" />仅看星标
          </button>
          <button v-if="hasFacetFilter" type="button" class="facet-clear" @click="clearFacetFilters">
            <X :size="13" aria-hidden="true" />清空筛选
          </button>
        </div>
        <div v-if="visibleTags.length" class="facet-tags">
          <span class="facet-tag-label"><Tag :size="13" aria-hidden="true" />标签</span>
          <button
            v-for="item in visibleTags"
            :key="item.name"
            type="button"
            class="facet-tag-chip"
            :class="{ 'is-active': activeTag === item.name }"
            @click="setTag(item.name)"
          ># {{ item.name }}<span v-if="item.entryCount > 0" class="facet-tag-count">{{ item.entryCount }}</span></button>
        </div>
      </div>
    </section>

    <section class="results-section" aria-live="polite">
      <div v-if="!keyword && !hasFacetFilter" class="state-card">
        <div class="state-icon" aria-hidden="true"><Search :size="32" /></div>
        <h2>开始探索知识库</h2>
        <p>输入关键词检索分类、专题与条目正文，或直接点击上方类型、星标与标签快速浏览。</p>
      </div>

      <div v-else-if="showSkeleton" class="skeleton-list" role="status" aria-label="加载搜索结果中">
        <div v-for="n in 4" :key="n" class="skeleton-card" aria-hidden="true">
          <div class="skeleton-line skeleton-line-lg skeleton-shimmer" style="width: 58%"></div>
          <div class="skeleton-line skeleton-shimmer" style="width: 92%"></div>
          <div class="skeleton-line skeleton-shimmer" style="width: 72%"></div>
        </div>
      </div>

      <div v-else-if="errorMessage" class="state-card" role="alert">
        <div class="state-icon is-error" aria-hidden="true"><AlertCircle :size="32" /></div>
        <h2>查询失败</h2>
        <p>{{ errorMessage }}</p>
        <button type="button" class="retry-button" @click="runSearch()">重试</button>
      </div>

      <template v-else-if="keyword && result">
        <div class="results-toolbar">
          <p class="results-summary">
            <template v-if="result.mode === 'smart'">按相关度返回 <strong>{{ result.total }}</strong> 条</template>
            <template v-else>共找到 <strong>{{ result.total }}</strong> 条匹配结果</template>
            <span v-if="result.engine" class="truncated-tip"> · {{ engineLabels[result.engine] }}</span>
            <span v-if="result.truncated" class="truncated-tip">（部分类型命中较多，已优先展示高相关条目）</span>
          </p>
          <span v-if="loading" class="results-updating" role="status"><LoaderCircle :size="14" class="search-spinner" aria-hidden="true" />更新中…</span>
          <div v-if="activeMode === 'keyword' && !hasFacetFilter" class="type-filters" role="tablist" aria-label="按范围筛选">
            <button
              v-for="item in filters"
              :key="item.value"
              type="button"
              role="tab"
              :aria-selected="activeType === item.value"
              :class="['filter-tab', { 'is-active': activeType === item.value, 'is-empty': item.count === 0 && activeType !== item.value }]"
              @click="setType(item.value)"
            >{{ item.label }}<span>{{ item.count }}</span></button>
          </div>
        </div>

        <div v-if="!result.items.length" class="state-card">
          <div class="state-icon" aria-hidden="true"><SearchX :size="32" /></div>
          <h2>没有找到匹配内容</h2>
          <p>可以尝试缩短关键词，或调整条目类型与标签筛选条件。</p>
        </div>

        <template v-else>
          <div class="result-list" :class="{ 'is-loading': loading }">
            <RouterLink
              v-for="(item, index) in result.items"
              :key="`${item.kind}-${item.id}`"
              :to="hitPath(item)"
              class="result-card stagger-enter"
              :style="{ '--stagger-index': index }"
            >
              <div class="result-topline">
                <span :class="['kind-tag', `kind-${item.kind}`]">
                  <FolderOpen v-if="item.kind === 'category'" :size="13" />
                  <Layers3 v-else-if="item.kind === 'topic'" :size="13" />
                  <BookOpenText v-else :size="13" />
                  {{ item.kind === 'question' && item.entryType ? ENTRY_TYPE_META[normalizeEntryType(item.entryType)].short : kindLabels[item.kind] }}
                </span>
                <span v-if="item.kind === 'question'" class="question-id-tag">#{{ item.id }}</span>
                <span v-if="item.starred" class="hit-star-tag"><Star :size="11" fill="currentColor" aria-hidden="true" />星标</span>
                <span class="result-breadcrumb">{{ item.breadcrumb }}</span>
                <span class="result-score">{{ item.score }} 分</span>
                <ArrowUpRight class="result-open-icon" :size="17" aria-hidden="true" />
              </div>
              <h3>
                <template v-for="(segment, sIdx) in highlighted(item.title)" :key="sIdx">
                  <mark v-if="segment.hit">{{ segment.text }}</mark><span v-else>{{ segment.text }}</span>
                </template>
              </h3>
              <p v-if="item.excerpt" class="result-description">
                <span v-if="item.answerMatch" class="answer-label">正文 · </span>
                <template v-for="(segment, sIdx) in highlighted(item.excerpt)" :key="sIdx">
                  <mark v-if="segment.hit">{{ segment.text }}</mark><span v-else>{{ segment.text }}</span>
                </template>
              </p>
              <div v-if="item.tags?.length" class="hit-tags">
                <span v-for="tag in item.tags" :key="tag" class="hit-tag"># {{ tag }}</span>
              </div>
            </RouterLink>
          </div>

          <nav v-if="result.totalPages > 1" class="pagination" aria-label="搜索结果分页">
            <button type="button" :disabled="loading || result.page === 1" @click="goToPage(result.page - 1)">← 上一页</button>
            <span>第 {{ result.page }} / {{ result.totalPages }} 页</span>
            <button type="button" :disabled="loading || result.page === result.totalPages" @click="goToPage(result.page + 1)">下一页 →</button>
          </nav>
        </template>
      </template>

      <template v-else-if="browseResult">
        <div class="results-toolbar">
          <p class="results-summary">筛选出 <strong>{{ browseResult.total }}</strong> 篇知识条目</p>
          <span v-if="loading" class="results-updating" role="status"><LoaderCircle :size="14" class="search-spinner" aria-hidden="true" />更新中…</span>
        </div>
        <div v-if="!browseResult.items.length" class="state-card">
          <div class="state-icon" aria-hidden="true"><SearchX :size="32" /></div>
          <h2>当前筛选条件下暂无条目</h2>
          <p>可以清空部分筛选条件查看更多知识条目。</p>
        </div>
        <template v-else>
          <div class="result-list" :class="{ 'is-loading': loading }">
            <RouterLink
              v-for="(entry, index) in browseResult.items"
              :key="entry.id"
              :to="`/entries/${entry.id}`"
              class="result-card stagger-enter"
              :style="{ '--stagger-index': index }"
            >
              <div class="result-topline">
                <span class="kind-tag kind-question">
                  <BookOpenText :size="13" />
                  {{ ENTRY_TYPE_META[normalizeEntryType(entry.entryType)].label }}
                </span>
                <span class="question-id-tag">#{{ entry.id }}</span>
                <span v-if="entry.starred" class="hit-star-tag"><Star :size="11" fill="currentColor" aria-hidden="true" />星标</span>
                <ArrowUpRight class="result-open-icon" :size="17" aria-hidden="true" />
              </div>
              <h3>{{ formatPromptPreview(entry.questionText) }}</h3>
              <p v-if="entry.summary" class="result-description">{{ formatPromptPreview(entry.summary) }}</p>
              <div v-if="entry.tags?.length" class="hit-tags">
                <span v-for="tag in entry.tags" :key="tag" class="hit-tag"># {{ tag }}</span>
              </div>
            </RouterLink>
          </div>

          <nav v-if="browseResult.pages > 1" class="pagination" aria-label="筛选结果分页">
            <button type="button" :disabled="loading || browseResult.pageNum === 1" @click="goToPage(browseResult.pageNum - 1)">← 上一页</button>
            <span>第 {{ browseResult.pageNum }} / {{ browseResult.pages }} 页</span>
            <button type="button" :disabled="loading || browseResult.pageNum === browseResult.pages" @click="goToPage(browseResult.pageNum + 1)">下一页 →</button>
          </nav>
        </template>
      </template>
    </section>
  </div>
  <HelpModal v-model:open="showSmartHelp" title="搜索说明">
    <p>智能搜索结合语义与关键词检索，仅返回题目，最多展示相关度最高的 30 条。</p>
    <p>智能搜索分数为归一化 RRF 排名分（0–100），单榜降级按单榜满分归一化；精确搜索固定为 100 分，关键词搜索及智能搜索未启用时使用原有匹配分，不同口径的分数不可直接比较。</p>
    <p>语义服务不可用时使用索引关键词；索引查询失败时使用数据库搜索。未启用智能搜索时使用普通关键词搜题。</p>
    <p>尚未同步到索引的新题可能无法命中，可切换关键词搜索或在数据库备份页导入历史题目。</p>
  </HelpModal>
</template>

<style scoped>
.search-page { padding: 0; color: #0f172a; }
.search-hero { position: sticky; top: var(--header-height); z-index: 20; padding: 16px 20px; border: 1px solid #e0e7f1; border-radius: 14px; background: #f5f8fe; box-shadow: 0 8px 20px rgba(30, 41, 59, .07); }
.hero-head { display: flex; align-items: center; gap: 10px; margin-bottom: 12px; }
.search-hero h1 { display: flex; align-items: center; gap: 9px; margin: 0; font-size: 21px; line-height: 1.3; letter-spacing: -.02em; }
.search-hero h1 > svg { width: 20px; height: 20px; color: #4f68d7; flex-shrink: 0; }
.search-hero > p { margin: -8px 0 12px; color: #64748b; font-size: 13px; line-height: 1.5; }
.search-form { display: flex; align-items: center; gap: 8px; max-width: 720px; min-height: 44px; padding: 4px 5px 4px 12px; background: #fff; border: 1px solid #dbe3f0; border-radius: 11px; }
.search-form:focus-within { border-color: #417de2; box-shadow: 0 0 0 3px #2563eb18; }
.input-icon { width: 18px; height: 18px; flex-shrink: 0; color: #7386a6; }
.search-form input { min-width: 0; flex: 1; border: 0; outline: 0; font: inherit; font-size: 14px; background: transparent; color: #0f172a; }
.search-form input::placeholder { color: #94a3b8; }
.search-form button[type="submit"] { display: inline-flex; align-items: center; justify-content: center; gap: 5px; flex-shrink: 0; min-width: 77px; min-height: 36px; border: 0; border-radius: 8px; padding: 8px 16px; background: #2563eb; color: #fff; font-size: 13px; font-weight: 700; cursor: pointer; }
.search-form button[type="submit"] { transition: background .18s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.search-form button[type="submit"]:hover { background: #1d4ed8; }
.search-form button[type="submit"]:active:not(:disabled) { transform: scale(0.96); }
.search-form button[type="submit"]:disabled { opacity: .6; cursor: progress; }
.suggestions { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; margin-top: 10px; color: #64748b; font-size: 12px; }
.suggestions > span { margin-right: 4px; }
.suggestions button { padding: 4px 10px; border: 1px solid #dbe3f0; border-radius: 99px; color: #475569; background: #ffffffc8; font: inherit; cursor: pointer; }
.suggestions button { transition: border-color .16s, color .16s, background .16s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.suggestions button:hover { border-color: #a5b4fc; color: #2563eb; background: #fff; }
.suggestions button:active { transform: scale(0.95); background: #eff6ff; }
.search-spinner { flex-shrink: 0; animation: search-spin .8s linear infinite; }
.results-updating { display: inline-flex; align-items: center; gap: 5px; margin-left: auto; color: #64748b; font-size: 12px; white-space: nowrap; }
@keyframes search-spin { to { transform: rotate(360deg); } }
.result-list { display: grid; gap: 8px; }
.result-list.is-loading { opacity: .55; pointer-events: none; transition: opacity .15s; }
.result-card { display: block; padding: 12px 16px; border: 1px solid #e2e8f0; border-radius: var(--card-radius); background: #fff; color: inherit; box-shadow: 0 2px 8px rgba(27, 54, 110, .025); transition: border-color .2s, transform .2s, box-shadow .2s; }
.result-card:hover { border-color: #a5b4fc; transform: translateY(-2px); box-shadow: 0 10px 24px #47556910; text-decoration: none; }
.result-card:active { transform: scale(0.982); background: #f5f9ff; border-color: #93c5fd; transition-duration: 100ms; }
.result-topline { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin-bottom: 4px; }
.kind-tag { display: inline-flex; align-items: center; gap: 4px; padding: 3px 8px; border-radius: 6px; font-size: 11px; font-weight: 800; }
.kind-category { color: #1d4ed8; background: #dbeafe; }
.kind-topic { color: #6d28d9; background: #ede9fe; }
.kind-question { color: #047857; background: #d1fae5; }
.question-id-tag { padding: 2px 7px; border-radius: 6px; background: #f1f5f9; color: #475569; font-size: 11px; font-weight: 700; font-variant-numeric: tabular-nums; }
.result-breadcrumb { flex: 1 1 0; min-width: 0; overflow: hidden; color: #94a3b8; font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.result-score { flex-shrink: 0; padding: 2px 7px; border-radius: 6px; background: #eef2ff; color: #4338ca; font-size: 11px; font-weight: 700; font-variant-numeric: tabular-nums; white-space: nowrap; }
.result-open-icon { margin-left: auto; flex-shrink: 0; color: #91a5c0; transition: transform .2s, color .2s; }
.result-card:hover .result-open-icon { transform: translate(2px, -2px); color: #315ed2; }
.result-card h3 { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; margin: 0 0 4px; font-size: 15px; line-height: 1.45; font-weight: 750; overflow-wrap: anywhere; }
.result-description { display: -webkit-box; overflow: hidden; -webkit-line-clamp: 2; -webkit-box-orient: vertical; margin: 0; color: #64748b; font-size: 13px; line-height: 1.55; overflow-wrap: anywhere; white-space: pre-line; }
.answer-label { color: #475569; font-weight: 700; }
mark { padding: 0 2px; border-radius: 3px; color: #4338ca; background: #e0e7ff; }
.pagination { display: flex; justify-content: center; align-items: center; gap: 10px; margin-top: 16px; color: #64748b; font-size: 13px; }
.pagination button { min-height: 36px; padding: 6px 12px; border: 1px solid #e2e8f0; border-radius: 8px; background: #fff; color: #475569; font: inherit; cursor: pointer; }
.pagination button { transition: border-color .16s, color .16s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.pagination button:hover:not(:disabled) { border-color: #a5b4fc; color: #2563eb; }
.pagination button:active:not(:disabled) { transform: scale(0.96); }
.pagination button:disabled { opacity: .45; cursor: not-allowed; }
@media (max-width: 640px) {
  .search-hero { position: static; padding: 12px 14px; box-shadow: none; }
  .search-hero h1 { font-size: 19px; }
  .search-hero > p { margin-bottom: 10px; font-size: 12px; }
  .search-form { gap: 6px; padding: 4px 4px 4px 10px; }
  .search-form .input-icon { display: none; }
  .search-form input { padding-left: 4px; font-size: 13px; }
  .search-form button[type="submit"] { min-width: 73px; padding: 8px 14px; }
  .result-card { padding: 12px; }
}
@media (prefers-reduced-motion: reduce) {
  .search-spinner { animation: none; }
  .result-card, .result-list.is-loading, .result-open-icon { transition: none; }
  .result-card:hover, .result-card:active, .suggestions button:active, .pagination button:active { transform: none; }
}
.facet-bar { display: flex; flex-direction: column; gap: 10px; margin-top: 14px; padding-top: 12px; border-top: 1px solid #e2e8f0; }
.facet-group, .facet-tags { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
.facet-chip { display: inline-flex; align-items: center; gap: 4px; height: 30px; padding: 0 11px; border: 1px solid #cbd5e1; border-radius: 999px; background: #fff; color: #475569; font: inherit; font-size: 12px; font-weight: 600; cursor: pointer; transition: border-color .15s ease, background .15s ease, color .15s ease; }
.facet-chip:hover { border-color: #93c5fd; color: #1d4ed8; }
.facet-chip.is-active { border-color: #2563eb; background: #eff6ff; color: #1d4ed8; }
.facet-star.is-active { border-color: #f59e0b; background: #fef9c3; color: #b45309; }
.facet-clear { display: inline-flex; align-items: center; gap: 3px; height: 28px; padding: 0 9px; border: 0; border-radius: 999px; background: #f1f5f9; color: #64748b; font: inherit; font-size: 12px; font-weight: 600; cursor: pointer; }
.facet-clear:hover { background: #e2e8f0; color: #0f172a; }
.facet-tag-label { display: inline-flex; align-items: center; gap: 4px; color: #64748b; font-size: 12px; font-weight: 700; margin-right: 2px; }
.facet-tag-chip { display: inline-flex; align-items: center; gap: 5px; height: 26px; padding: 0 10px; border: 1px solid #e2e8f0; border-radius: 999px; background: #f8fafc; color: #475569; font: inherit; font-size: 12px; font-weight: 600; cursor: pointer; }
.facet-tag-chip:hover { border-color: #93c5fd; color: #1d4ed8; }
.facet-tag-chip.is-active { border-color: #2563eb; background: #eff6ff; color: #1d4ed8; }
.facet-tag-count { color: #94a3b8; font-size: 11px; }
.hit-star-tag { display: inline-flex; align-items: center; gap: 3px; padding: 1px 7px; border-radius: 999px; background: #fef9c3; color: #a16207; font-size: 11px; font-weight: 700; }
.hit-tags { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.hit-tag { padding: 1px 8px; border-radius: 999px; background: #f1f5f9; color: #475569; font-size: 11px; font-weight: 600; }

/* 结果区：摘要 + 范围分段控件、状态卡片、骨架屏 */
.results-section { padding-top: 18px; }
.results-toolbar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 10px 16px; margin-bottom: 12px; }
.results-summary { margin: 0; color: #64748b; font-size: 13px; line-height: 1.6; }
.results-summary strong { margin: 0 2px; color: #2563eb; font-size: 15px; font-weight: 800; font-variant-numeric: tabular-nums; }
.truncated-tip { margin-left: 6px; color: #b45309; font-size: 12px; }
.type-filters { display: inline-flex; gap: 2px; padding: 3px; border-radius: 11px; background: #e9eef6; }
.filter-tab { display: inline-flex; align-items: center; gap: 6px; min-height: 32px; padding: 0 12px; border: 0; border-radius: 8px; background: transparent; color: #64748b; font: inherit; font-size: 13px; font-weight: 650; white-space: nowrap; cursor: pointer; transition: background .16s ease, color .16s ease, box-shadow .16s ease, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.filter-tab:hover { color: #0f172a; }
.filter-tab:focus-visible { outline: 2px solid #93c5fd; outline-offset: 1px; }
.filter-tab:active { transform: scale(.96); }
.filter-tab span { min-width: 20px; padding: 0 6px; border-radius: 999px; background: #d9e1ee; color: #475569; font-size: 11px; font-weight: 700; line-height: 18px; text-align: center; font-variant-numeric: tabular-nums; }
.filter-tab.is-active { background: #fff; color: #1d4ed8; box-shadow: 0 1px 3px rgba(15, 23, 42, .14); }
.filter-tab.is-active span { background: #dbeafe; color: #1d4ed8; }
.filter-tab.is-empty { color: #94a3b8; }
.filter-tab.is-empty span { background: #eef2f7; color: #94a3b8; }

.state-card { display: flex; flex-direction: column; align-items: center; padding: 44px 20px; border: 1px dashed #cbd5e1; border-radius: var(--card-radius); background: #fff; text-align: center; }
.state-icon { display: grid; place-items: center; width: 56px; height: 56px; margin-bottom: 12px; border-radius: 16px; background: #eef2ff; color: #4f68d7; }
.state-icon svg { stroke-width: 1.8; }
.state-icon.is-error { background: #fef2f2; color: #dc2626; }
.state-card h2 { margin: 0 0 6px; font-size: 17px; }
.state-card p { max-width: 440px; margin: 0; color: #64748b; font-size: 13px; line-height: 1.65; }
.retry-button { min-height: 36px; margin-top: 14px; padding: 0 18px; border: 1px solid #bfdbfe; border-radius: 9px; background: #eff6ff; color: #1d4ed8; font: inherit; font-size: 13px; font-weight: 700; cursor: pointer; transition: background .16s ease, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.retry-button:hover { background: #dbeafe; }
.retry-button:active { transform: scale(.96); }
.skeleton-list { display: grid; gap: 8px; }

@media (max-width: 640px) {
  .results-section { padding-top: 14px; }
  .type-filters { display: flex; width: 100%; }
  .filter-tab { flex: 1; justify-content: center; padding: 0 6px; }
  .state-card { padding: 32px 16px; }
}
@media (prefers-reduced-motion: reduce) {
  .filter-tab, .retry-button { transition: none; }
  .filter-tab:active, .retry-button:active { transform: none; }
}</style>