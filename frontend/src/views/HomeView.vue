<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ENTRY_TYPE_META,
  getCategories,
  getQuestions,
  getRandomWeightStats,
  getTags,
  normalizeEntryType,
  resetRandomWeights,
  type KnowledgeCategory,
  type KnowledgeQuestion,
  type KnowledgeTag,
  type RandomWeightStats,
  type SearchMode,
} from '../api/knowledge'
import { getHistoryImportProgress } from '../api/jianguoyun'
import { markdownToPlainText } from '../utils/plainText'
import { formatPromptPreview } from '../utils/questionPrompt'
import { readRememberedPage, rememberPage } from '../utils/pageMemory'
import { rememberedSearchMode, rememberSearchMode, SEARCH_MODE_OPTIONS_WITH_ICONS } from '../utils/searchModeMemory'
import SearchModeSelect from '../components/SearchModeSelect.vue'
import ListPagination from '../components/ListPagination.vue'
import { ArrowRight, ArrowUpRight, CircleHelp, Clock3, Layers3, RotateCcw, Search, Shuffle, Sparkles, Star, Tag, X } from '@lucide/vue'
import SmartIcon from '../components/SmartIcon.vue'
import { useRandomQuestion } from '../composables/useRandomQuestion'
import { usePageRefresh } from '../composables/usePageRefresh'

const router = useRouter()
const { loading: randomLoading, errorMessage: randomError, goRandom } = useRandomQuestion()
const keyword = ref('')
const homeModeOptions = SEARCH_MODE_OPTIONS_WITH_ICONS
const searchModeModel = computed<SearchMode>({
  get: () => rememberedSearchMode.value,
  set: (value) => rememberSearchMode(value),
})
const searchPlaceholder = computed(() => (rememberedSearchMode.value === 'exact' ? '输入条目 ID（如 42）' : '搜索知识库'))

const categoryLoading = ref(true)
const categoryError = ref('')
const categories = ref<KnowledgeCategory[]>([])
const categoryPage = ref(readRememberedPage('home:categories'))
const categoryPages = ref(0)
let categoryRequestSeq = 0

const overviewLoading = ref(true)
/** 题目总数；尚未加载成功时为 null，不展示。 */
const questionTotal = ref<number | null>(null)
const esCount = ref<number | null>(null)
const esCountVisible = ref(false)
const recentError = ref('')
const recentItems = ref<KnowledgeQuestion[]>([])
const starredEntries = ref<KnowledgeQuestion[]>([])
const hotTags = ref<KnowledgeTag[]>([])

async function loadCategories(page = categoryPage.value, silent = false) {
  const reqId = ++categoryRequestSeq
  if (!silent) {
    categoryLoading.value = true
    categoryError.value = ''
  }
  try {
    const categoryData = await getCategories(page)
    if (reqId !== categoryRequestSeq) return
    categoryPages.value = categoryData.pages
    const safeMaxPage = Math.max(1, categoryData.pages)
    if (page > safeMaxPage) {
      categoryPage.value = safeMaxPage
      rememberPage('home:categories', safeMaxPage)
      await loadCategories(safeMaxPage, silent)
      return
    }
    categories.value = [...categoryData.items]
      .sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id)
      .map((category) => ({ ...category, description: markdownToPlainText(category.description) }))
    categoryError.value = ''
  } catch (cause) {
    if (reqId !== categoryRequestSeq) return
    console.error('知识领域加载失败', cause)
    if (silent) throw cause
    categories.value = []
    categoryError.value = '加载失败，请重试'
  } finally {
    if (!silent && reqId === categoryRequestSeq) {
      categoryLoading.value = false
    }
  }
}

async function loadEsCount(silent = false) {
  try {
    const progress = await getHistoryImportProgress()
    esCount.value = progress.esDocumentCount ?? null
    esCountVisible.value = progress.enabled
  } catch (cause) {
    console.error('ES 题数加载失败', cause)
    if (silent) throw cause
    esCount.value = null
    esCountVisible.value = true
  }
}

async function loadOverview(silent = false) {
  if (!silent) {
    overviewLoading.value = true
    recentError.value = ''
  }
  try {
    const [recentData, starredData, tagData] = await Promise.all([
      getQuestions(undefined, 1, { sort: 'recent' }),
      getQuestions(undefined, 1, { starred: true }).catch(() => null),
      getTags().catch(() => null),
    ])
    recentItems.value = recentData.items.slice(0, 5)
    questionTotal.value = recentData.total
    if (starredData !== null || !silent) {
      starredEntries.value = starredData?.items ?? []
    }
    if (tagData !== null || !silent) {
      hotTags.value = (tagData ?? []).filter((item) => item.entryCount > 0).slice(0, 16)
    }
    recentError.value = ''
  } catch (cause) {
    console.error('首页概览加载失败', cause)
    if (silent) throw cause
    recentItems.value = []
    questionTotal.value = null
    starredEntries.value = []
    hotTags.value = []
    recentError.value = '加载失败，请重试'
  } finally {
    if (!silent) {
      overviewLoading.value = false
    }
  }
}

async function handlePageRefresh() {
  if (categoryLoading.value || overviewLoading.value) return
  // 已完成首屏加载且当前无错误时（含空数据态），统一走静默刷新，避免断网覆盖为空白报错。
  const silentCategories = !categoryError.value
  const silentOverview = !recentError.value
  const silentEs = (silentCategories || silentOverview) && (esCount.value !== null || esCountVisible.value)
  const results = await Promise.allSettled([
    loadCategories(categoryPage.value, silentCategories),
    loadOverview(silentOverview),
    loadEsCount(silentEs),
  ])
  const firstRejected = results.find((item) => item.status === 'rejected')
  if (firstRejected && firstRejected.status === 'rejected') {
    throw firstRejected.reason
  }
}

function changeCategoryPage(page: number) {
  if (page < 1 || page > categoryPages.value || page === categoryPage.value) return
  rememberPage('home:categories', page)
  categoryPage.value = page
  void loadCategories(page)
}

function search() {
  const q = keyword.value.trim()
  const query: Record<string, string> = {}
  if (q) query.q = q
  if (rememberedSearchMode.value !== 'keyword') query.mode = rememberedSearchMode.value
  void router.push({ name: 'search', query })
}

const randomHelpOpen = ref(false)
const randomStatsLoading = ref(false)
const randomStatsResetting = ref(false)
const randomStats = ref<RandomWeightStats | null>(null)
const randomStatsMessage = ref('')
const randomStatsError = ref('')

async function loadRandomStats() {
  randomStatsLoading.value = true
  randomStatsError.value = ''
  try {
    randomStats.value = await getRandomWeightStats()
  } catch {
    randomStatsError.value = '加载回顾统计失败，请稍后重试。'
  } finally {
    randomStatsLoading.value = false
  }
}

function openRandomHelp() {
  randomHelpOpen.value = true
  randomStatsMessage.value = ''
  void loadRandomStats()
}

function closeRandomHelp() {
  randomHelpOpen.value = false
}

async function handleResetRandomWeights() {
  if (randomStatsResetting.value) return
  if (!window.confirm('确定将全部知识条目的随手回顾权重重置为初始值 1 吗？')) return
  randomStatsResetting.value = true
  randomStatsMessage.value = ''
  randomStatsError.value = ''
  try {
    randomStats.value = await resetRandomWeights()
    randomStatsMessage.value = '已重置全部条目的随手回顾权重。'
  } catch {
    randomStatsError.value = '重置随手回顾权重失败，请稍后重试。'
  } finally {
    randomStatsResetting.value = false
  }
}

function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && randomHelpOpen.value) {
    closeRandomHelp()
  }
}

usePageRefresh(handlePageRefresh)

onMounted(() => {
  window.addEventListener('keydown', handleKeydown)
  void loadCategories()
  void loadOverview()
  void loadEsCount()
})

onUnmounted(() => {
  window.removeEventListener('keydown', handleKeydown)
})
</script>

<template>
  <div class="home-page">
    <section class="home-hero" aria-labelledby="home-title">
      <div class="home-kicker-row">
        <p class="home-kicker"><Sparkles :size="15" aria-hidden="true" />个人知识库 · 知识空间</p>
        <p v-if="questionTotal !== null" class="home-kicker home-total">题目总数 <strong>{{ questionTotal }}</strong></p>
        <p v-if="esCountVisible" class="home-kicker">ES 已索引 <strong v-if="esCount !== null">{{ esCount }}</strong><span v-else class="home-es-unavailable">暂不可用</span></p>
      </div>
      <h1 id="home-title">探索与沉淀你的个人知识</h1>
      <p class="home-subtitle">直接搜索，按领域浏览，或随手回顾一篇笔记。</p>
      <form class="home-search" role="search" @submit.prevent="search">
        <Search class="home-search-icon" :size="20" aria-hidden="true" />
        <SearchModeSelect v-model="searchModeModel" :options="homeModeOptions" variant="home" />
        <input data-preload-route="search" v-model="keyword" type="search" :inputmode="rememberedSearchMode === 'exact' ? 'numeric' : 'search'" aria-label="搜索知识库" :placeholder="searchPlaceholder" autocomplete="off" />
        <button data-preload-route="search" type="submit"><span><span class="home-search-verb">开始</span>搜索</span><ArrowRight class="home-search-arrow" :size="17" aria-hidden="true" /></button>
      </form>
      <div class="home-random">
        <div class="home-random-controls">
          <button data-preload-route="entry-detail" type="button" class="random-button" :disabled="randomLoading" @click="goRandom()">
            <Shuffle :size="17" aria-hidden="true" />{{ randomLoading ? '加载中…' : '随手回顾' }}
          </button>
          <button
            type="button"
            class="random-help-btn"
            aria-label="查看随手回顾权重说明"
            @click="openRandomHelp"
          >
            <CircleHelp :size="16" />
          </button>
        </div>
        <span v-if="randomError" class="random-error" role="alert">{{ randomError }}</span>
      </div>
    </section>

    <section v-if="!overviewLoading && starredEntries.length" class="home-section starred-section" aria-labelledby="starred-heading">
      <div class="home-section-heading">
        <h2 id="starred-heading"><Star :size="21" aria-hidden="true" />星标收藏</h2>
        <RouterLink :to="{ name: 'search', query: { starred: 'true' } }" class="section-link">查看全部 <ArrowRight :size="16" aria-hidden="true" /></RouterLink>
      </div>
      <div class="starred-grid">
        <RouterLink v-for="(entry, index) in starredEntries" :key="entry.id" :to="`/entries/${entry.id}`" class="starred-card stagger-enter" :style="{ '--stagger-index': index }">
          <div class="starred-card-top">
            <span :class="['entry-type-badge', `type-${normalizeEntryType(entry.entryType)}`]">{{ ENTRY_TYPE_META[normalizeEntryType(entry.entryType)].short }}</span>
            <ArrowUpRight class="starred-arrow" :size="16" aria-hidden="true" />
          </div>
          <h3>{{ formatPromptPreview(entry.questionText) }}</h3>
          <p v-if="entry.summary" class="starred-summary">{{ formatPromptPreview(entry.summary) }}</p>
        </RouterLink>
      </div>
    </section>

    <section class="home-section" aria-labelledby="category-heading">
      <div class="home-section-heading">
        <h2 id="category-heading"><Layers3 :size="22" aria-hidden="true" />知识领域</h2>
      </div>
      <div v-if="categoryLoading" class="category-grid" role="status" aria-label="加载分类中">
        <div v-for="n in 6" :key="n" class="skeleton-card category-skeleton" aria-hidden="true">
          <div class="skeleton-icon skeleton-shimmer"></div>
          <div class="skeleton-line skeleton-line-lg skeleton-shimmer" style="width: 58%"></div>
          <div class="skeleton-line skeleton-shimmer" style="width: 90%"></div>
          <div class="skeleton-line skeleton-shimmer" style="width: 68%"></div>
        </div>
      </div>
      <div v-else-if="categoryError" class="home-status home-error" role="alert">{{ categoryError }} <button type="button" @click="loadCategories()">重试</button></div>
      <p v-else-if="!categories.length" class="home-status">暂无分类</p>
      <div v-else class="category-grid">
        <RouterLink v-for="(category, index) in categories" :key="category.id" :to="`/categories/${category.id}`" class="category-card stagger-enter" :style="{ '--stagger-index': index }">
          <div class="category-card-top"><SmartIcon class="category-icon" :text="category.name" :image-url="category.iconDataUrl" :size="22" neutral-fallback /><ArrowUpRight class="category-arrow" :size="19" aria-hidden="true" /></div><h3>{{ category.name }}</h3>
          <p v-if="category.description">{{ category.description }}</p>
        </RouterLink>
      </div>
      <ListPagination :page-num="categoryPage" :pages="categoryPages" :loading="categoryLoading" @change="changeCategoryPage" />
    </section>

    <section v-if="!overviewLoading && hotTags.length" class="home-section tags-section" aria-labelledby="tags-heading">
      <div class="home-section-heading">
        <h2 id="tags-heading"><Tag :size="20" aria-hidden="true" />热门标签</h2>
        <RouterLink to="/search" class="section-link">按标签筛选 <ArrowRight :size="16" aria-hidden="true" /></RouterLink>
      </div>
      <div class="tag-cloud">
        <RouterLink v-for="item in hotTags" :key="item.id" :to="{ name: 'search', query: { tag: item.name } }" class="tag-pill">
          <span># {{ item.name }}</span>
          <span class="tag-count">{{ item.entryCount }}</span>
        </RouterLink>
      </div>
    </section>

    <section class="home-section recent-section" aria-labelledby="recent-heading">
      <div class="home-section-heading">
        <h2 id="recent-heading"><Clock3 :size="22" aria-hidden="true" />最近更新</h2>
        <RouterLink to="/search" class="section-link">搜索更多 <ArrowRight :size="16" aria-hidden="true" /></RouterLink>
      </div>
      <div v-if="overviewLoading" class="recent-list" role="status" aria-label="加载最近更新中">
        <div v-for="n in 5" :key="n" class="recent-skeleton-row" aria-hidden="true">
          <div class="skeleton-recent-icon skeleton-shimmer"></div>
          <div class="skeleton-line skeleton-shimmer" style="flex: 1; max-width: 62%"></div>
          <div class="skeleton-line skeleton-shimmer" style="width: 54px; margin-left: auto"></div>
        </div>
      </div>
      <div v-else-if="recentError" class="home-status home-error" role="alert">{{ recentError }} <button type="button" @click="loadOverview()">重试</button></div>
      <p v-else-if="!recentItems.length" class="home-status">暂无内容</p>
      <div v-else class="recent-list">
        <RouterLink v-for="(item, index) in recentItems" :key="item.id" :to="`/entries/${item.id}`" class="recent-item stagger-enter" :style="{ '--stagger-index': index }">
          <SmartIcon class="recent-icon" :text="formatPromptPreview(item.questionText)" :size="18" />
          <span class="recent-title">{{ formatPromptPreview(item.questionText) }}</span>
          <span :class="['entry-type-badge', 'recent-type-badge', `type-${normalizeEntryType(item.entryType)}`]">{{ ENTRY_TYPE_META[normalizeEntryType(item.entryType)].short }}</span>
          <ArrowUpRight class="recent-arrow" :size="18" aria-hidden="true" />
        </RouterLink>
      </div>
    </section>
    <div v-if="randomHelpOpen" class="random-help-backdrop" role="dialog" aria-modal="true" aria-labelledby="random-help-title" @click.self="closeRandomHelp">
      <div class="random-help-modal">
        <div class="random-help-head">
          <h2 id="random-help-title">随手回顾权重说明</h2>
          <button type="button" class="random-help-close" aria-label="关闭说明" @click="closeRandomHelp">
            <X :size="16" />
          </button>
        </div>
        <ul class="random-help-list">
          <li>知识库中每篇条目的初始回顾权重均为 1，刚开始每篇抽中概率一致。</li>
          <li>每通过「随手回顾」抽中一次，该条目权重自动加 1；下次抽题按相对平方反比（方案 B）计算概率，权重越小的条目抽中概率越大。</li>
          <li>重置权重后，全部条目恢复为初始权重 1，开启新一轮均匀回顾。</li>
        </ul>
        <div v-if="randomStatsLoading" class="random-stats-note">正在加载当前回顾统计…</div>
        <div v-else-if="randomStats" class="random-stats-pills">
          <span>总条目 {{ randomStats.totalQuestions }}</span>
          <span>已回顾 {{ randomStats.reviewedQuestions }}</span>
          <span>累计抽中 {{ randomStats.totalDraws }} 次</span>
          <span v-if="randomStats.totalQuestions > 0">权重 {{ randomStats.minWeight }} ~ {{ randomStats.maxWeight }}</span>
        </div>
        <p v-if="randomStatsMessage" class="random-stats-ok">{{ randomStatsMessage }}</p>
        <p v-if="randomStatsError" class="random-stats-err" role="alert">{{ randomStatsError }}</p>
        <div class="random-help-footer">
          <button
            type="button"
            class="random-reset-btn"
            :disabled="randomStatsResetting || !randomStats || randomStats.totalDraws === 0"
            @click="handleResetRandomWeights"
          >
            <RotateCcw :size="14" />
            <span>{{ randomStatsResetting ? '重置中…' : '重置随手回顾权重' }}</span>
          </button>
        </div>
      </div>
    </div>
  </div>
</template>
<style scoped>
.home-page { padding: 0; color: #172439; }
.home-page * { box-sizing: border-box; }
.home-page a { text-decoration: none; }
.home-hero { position: relative; overflow: hidden; padding: 24px 28px; border: 1px solid #e1e9f4; border-radius: var(--hero-radius); background: radial-gradient(circle at 93% 8%, #dbeafe 0, transparent 34%), linear-gradient(125deg, #eef5ff, #f8faff 67%, #f0efff); box-shadow: 0 12px 28px rgba(30, 64, 175, .05); }
.home-hero::after { content: ''; position: absolute; right: -72px; top: -76px; width: 170px; height: 170px; border: 24px solid rgba(99, 102, 241, .06); border-radius: 50%; pointer-events: none; }
.home-hero > * { position: relative; z-index: 1; }
.home-kicker-row { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin: 0 0 6px; }
.home-kicker { display: inline-flex; align-items: center; gap: 6px; margin: 0; padding: 4px 10px; border: 1px solid #d4e2ff; border-radius: 99px; background: #ffffffa8; color: #3367b5; font-size: 12px; font-weight: 700; }
.home-es-unavailable { color: #64748b; }
.home-hero h1 { margin: 0; font-size: clamp(22px, 3vw, 30px); line-height: 1.3; letter-spacing: -.03em; font-weight: 800; }
.home-subtitle { margin: 8px 0 16px; color: #677992; font-size: 14px; }
.home-search { display: flex; align-items: center; gap: 10px; width: min(100%, 690px); padding: 5px 5px 5px 14px; border: 1px solid #cedaeb; border-radius: 12px; background: #fff; box-shadow: 0 4px 16px rgba(30, 64, 175, .055); }
.home-search:focus-within { border-color: #417de2; box-shadow: 0 0 0 3px #2563eb18; }
.home-search svg { width: 18px; height: 18px; flex-shrink: 0; color: #8594aa; }
.home-search input { flex: 1; min-width: 0; border: 0; outline: 0; background: none; color: #172439; font: inherit; font-size: 14px; }
.home-search input::placeholder { color: #98a5b6; }
.home-search button { display: inline-flex; align-items: center; justify-content: center; gap: 6px; flex-shrink: 0; min-height: 36px; padding: 9px 18px; border: 0; border-radius: 8px; background: #2563eb; color: #fff; font: inherit; font-size: 14px; font-weight: 700; cursor: pointer; }
.home-search button { transition: background .18s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.home-search button:hover { background: #1d4ed8; }
.home-search button:active { transform: scale(0.96); }
.home-random { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; margin-top: 10px; }
.random-button { display: inline-flex; align-items: center; justify-content: center; gap: 7px; min-height: 36px; padding: 7px 14px; border: 1px solid #c7d7f5; border-radius: 9px; background: #ffffffcc; color: #2563eb; font: inherit; font-size: 13px; font-weight: 700; cursor: pointer; transition: border-color .18s, background .18s; }
.random-button { transition: border-color .18s, background .18s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.random-button:hover:not(:disabled) { border-color: #93b4ee; background: #fff; }
.random-button:active:not(:disabled) { transform: scale(0.975); background: #eff6ff; }
.random-button:disabled { cursor: progress; opacity: .7; }
.random-error { color: #b91c1c; font-size: 13px; }
.home-section, .recent-section { margin-top: var(--section-gap); }
.home-section-heading { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: var(--section-heading-gap); }
.home-section-heading h2 { display: inline-flex; align-items: center; gap: 9px; margin: 0; font-size: 19px; line-height: 1.35; font-weight: 750; }
.home-section-heading h2 svg { width: 19px; height: 19px; color: #477ce6; }
.section-link { display: inline-flex; align-items: center; justify-content: center; gap: 5px; color: #346ac2; font-size: 13px; white-space: nowrap; }
.section-link:hover { color: #1d4ed8; }
.category-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--grid-gap); }
.category-card { display: block; min-width: 0; min-height: 96px; padding: var(--card-padding-y) var(--card-padding-x); border: 1px solid #e4eaf2; border-radius: var(--card-radius); background: #fff; color: inherit; transition: transform .18s, border-color .18s, box-shadow .18s; }
.category-card:hover { transform: translateY(-2px); border-color: #9ab9ec; box-shadow: 0 10px 24px rgba(30, 64, 175, .075); }
.category-card:active { transform: scale(0.982); background: #f5f9ff; border-color: #93c5fd; transition-duration: 100ms; }
.category-card-top { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 10px; }
.category-icon { display: grid; width: 34px; height: 34px; place-items: center; border-radius: 10px; background: #edf4ff; color: #3b68cd; }
.category-arrow { color: #93a5bd; transition: transform .18s, color .18s; }
.category-card:hover .category-arrow, .recent-item:hover .recent-arrow { transform: translate(2px, -2px); color: #2563eb; }
.category-card h3 { margin: 0 0 5px; font-size: 16px; line-height: 1.35; overflow-wrap: anywhere; }
.category-card p { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; margin: 0; color: #728197; font-size: 13px; line-height: 1.55; overflow-wrap: anywhere; }
.home-status { padding: 24px 16px; border: 1px solid #e4eaf2; border-radius: var(--card-radius); background: #fff; color: #64748b; text-align: center; font-size: 13px; }
.home-error button { margin-left: 10px; padding: 5px 12px; border: 1px solid #c7d8f3; border-radius: 7px; background: #fff; color: #2563eb; cursor: pointer; }
.recent-list { border: 1px solid #e4eaf2; border-radius: var(--card-radius); overflow: hidden; background: #fff; }
.recent-item { display: flex; align-items: center; gap: 12px; min-height: 46px; padding: 10px 14px; color: #26384e; }
.recent-item + .recent-item { border-top: 1px solid #eef1f6; }
.recent-item { transition: background .15s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.recent-item:hover { background: #f8fbff; }
.recent-item:active { transform: scale(0.988); background: #eff6ff; transition-duration: 100ms; }
.category-skeleton { min-height: 96px; }
.skeleton-icon { width: 34px; height: 34px; margin-bottom: 12px; border-radius: 10px; }
.recent-skeleton-row { display: flex; align-items: center; gap: 12px; min-height: 46px; padding: 10px 14px; }
.recent-skeleton-row + .recent-skeleton-row { border-top: 1px solid #eef1f6; }
.skeleton-recent-icon { width: 30px; height: 30px; flex-shrink: 0; border-radius: 8px; }
.recent-item-icon { display: grid; flex: 0 0 30px; height: 30px; place-items: center; border-radius: 8px; background: #eef4ff; color: #5378c8; }
.recent-title { flex: 1; min-width: 0; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; font-size: 14px; line-height: 1.45; font-weight: 650; overflow-wrap: anywhere; }
.recent-category { max-width: 32%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #8190a6; font-size: 12px; }
.recent-arrow { flex-shrink: 0; color: #8ca0b9; transition: transform .18s, color .18s; }
@media (max-width: 760px) {
  .home-hero { padding: 18px 16px; }
  .home-hero::after { display: none; }
  .category-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 520px) {
  .home-subtitle { margin: 6px 0 12px; font-size: 13px; }
  .home-search { gap: 6px; padding: 4px 4px 4px 10px; }
  .home-search .home-search-icon, .home-search .home-search-arrow, .home-search .home-search-verb { display: none; }
  .home-search input { padding-left: 4px; font-size: 13px; }
  .home-search button { gap: 4px; padding: 8px 14px; font-size: 13px; }
  .random-button { width: 100%; }
  .home-section-heading h2 { font-size: 18px; }
  .category-card { min-height: auto; padding: 12px; }
  .category-icon { width: 30px; height: 30px; border-radius: 9px; }
  .category-card h3 { font-size: 15px; }
  .category-card p { font-size: 12px; }
  .recent-item { gap: 10px; padding: 10px 12px; }
  .recent-item-icon { flex-basis: 28px; height: 28px; }
  .recent-title { font-size: 13px; }
  .recent-category { font-size: 11px; }
}
@media (max-width: 340px) {
  .category-grid { grid-template-columns: 1fr; }
}
@media (prefers-reduced-motion: reduce) {
  .category-card, .recent-arrow, .category-arrow { transition: none; }
  .category-card:hover, .category-card:active, .recent-item:active, .random-button:active, .home-search button:active { transform: none; }
}
.starred-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; }
.starred-card { display: flex; flex-direction: column; gap: 8px; padding: 15px 16px; border: 1px solid #e2e8f0; border-radius: 14px; background: #fff; text-decoration: none; color: #0f172a; transition: border-color .18s ease, transform .18s ease, box-shadow .18s ease; }
.starred-card:hover { border-color: #93c5fd; transform: translateY(-2px); box-shadow: 0 10px 24px rgba(15, 23, 42, .06); }
.starred-card-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.starred-arrow { color: #94a3b8; flex-shrink: 0; }
.starred-card h3 { margin: 0; font-size: 15px; line-height: 1.45; font-weight: 700; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.starred-summary { margin: 0; font-size: 13px; line-height: 1.5; color: #64748b; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.recent-type-badge { flex-shrink: 0; }
.entry-type-badge { display: inline-flex; align-items: center; padding: 2px 8px; border-radius: 999px; font-size: 11px; font-weight: 700; letter-spacing: .02em; }
.entry-type-badge.type-note { background: #eff6ff; color: #1d4ed8; }
.entry-type-badge.type-qa { background: #fef3c7; color: #b45309; }
.entry-type-badge.type-guide { background: #ecfdf5; color: #047857; }
.entry-type-badge.type-cheatsheet { background: #f3e8ff; color: #7e22ce; }
.tag-cloud { display: flex; flex-wrap: wrap; gap: 8px; }
.tag-pill { display: inline-flex; align-items: center; gap: 6px; padding: 6px 12px; border: 1px solid #e2e8f0; border-radius: 999px; background: #fff; color: #334155; font-size: 13px; font-weight: 600; text-decoration: none; transition: border-color .16s ease, background .16s ease, color .16s ease; }
.tag-pill:hover { border-color: #93c5fd; background: #eff6ff; color: #1d4ed8; }
.tag-count { padding: 1px 6px; border-radius: 999px; background: #f1f5f9; color: #64748b; font-size: 11px; font-weight: 700; }
@media (max-width: 900px) { .starred-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 640px) { .starred-grid { grid-template-columns: 1fr; } }
.home-random-controls { display: inline-flex; align-items: center; gap: 8px; }
.random-help-btn { width: 34px; height: 34px; border-radius: 9px; border: 1px solid #c7d7f5; background: #ffffffcc; color: #5b7294; display: inline-grid; place-items: center; cursor: pointer; padding: 0; transition: border-color .18s, color .18s, background .18s; }
.random-help-btn:hover { border-color: #93b4ee; color: #2563eb; background: #fff; }
.random-help-backdrop { position: fixed; inset: 0; background: rgba(15, 23, 42, .42); display: grid; place-items: center; padding: 16px; z-index: 60; }
.random-help-modal { width: min(440px, 100%); background: #fff; border: 1px solid #e2e8f0; border-radius: 14px; padding: 16px 18px; box-shadow: 0 18px 40px rgba(15, 23, 42, .16); }
.random-help-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 10px; }
.random-help-head h2 { margin: 0; font-size: 15px; color: #0f172a; }
.random-help-close { width: 26px; height: 26px; border-radius: 999px; border: 1px solid #e2e8f0; background: #fff; color: #64748b; display: inline-grid; place-items: center; cursor: pointer; padding: 0; }
.random-help-close:hover { color: #2563eb; border-color: #93c5fd; }
.random-help-list { margin: 0 0 12px; padding-left: 18px; display: flex; flex-direction: column; gap: 7px; font-size: 13px; line-height: 1.6; color: #334155; }
.random-stats-pills { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 10px; }
.random-stats-pills span { font-size: 12px; font-weight: 600; color: #334155; background: #f1f5f9; padding: 3px 9px; border-radius: 999px; }
.random-stats-note { font-size: 12px; color: #64748b; margin-bottom: 10px; }
.random-stats-ok { margin: 0 0 10px; font-size: 12.5px; color: #047857; }
.random-stats-err { margin: 0 0 10px; font-size: 12.5px; color: #b91c1c; }
.random-help-footer { display: flex; justify-content: flex-end; }
.random-reset-btn { display: inline-flex; align-items: center; gap: 6px; padding: 7px 12px; border-radius: 8px; border: 1px solid #fecaca; background: #fff; color: #dc2626; font-size: 12.5px; font-weight: 600; cursor: pointer; }
.random-reset-btn:hover:not(:disabled) { background: #fef2f2; }
.random-reset-btn:disabled { opacity: .45; cursor: not-allowed; }
@media (max-width: 640px) { .home-random-controls { width: 100%; } .home-random-controls .random-button { flex: 1; } }
</style>