<script setup lang="ts">
import {
  Home,
  ChevronRight,
  ChevronDown,
  BookOpenCheck,
  Eye,
  EyeOff,
  ArrowLeft,
  ArrowRight,
  ArrowUp,
  CircleHelp,
  AlertCircle,
  Shuffle,
  ListTree,
  X,
} from '@lucide/vue'
import axios from 'axios'
import { computed, nextTick, onActivated, onDeactivated, onMounted, onUnmounted, ref, watch } from 'vue'
import { useCachedRoute } from '../router/useCachedRoute'
import {
  getCategory,
  getQuestion,
  getQuestionNeighbors,
  getTopic,
  normalizeEntryType,
  toggleQuestionPin,
  toggleQuestionStar,
  type KnowledgeCategory,
  type KnowledgeQuestion,
  type KnowledgeTopic,
  type QuestionNeighbors,
} from '../api/knowledge'
import EntryPromptHeader from '../components/EntryPromptHeader.vue'
import MarkdownContent from '../components/MarkdownContent.vue'
import HtmlAnswerRenderer, { type TocHeading } from '../components/HtmlAnswerRenderer.vue'
import { isHtmlAnswer } from '../utils/answerFormat'
import { formatPromptPreview } from '../utils/questionPrompt'
import { useRandomQuestion } from '../composables/useRandomQuestion'
import { entryStemOffset } from '../utils/entryStem'
import { usePageRefresh } from '../composables/usePageRefresh'

/** 条目详情通过主键获取完整正文与元数据，支持星标、置顶、复制、自测遮罩与长文目录大纲（TOC）。 */
const route = useCachedRoute()
const question = ref<KnowledgeQuestion | null>(null)
const topic = ref<KnowledgeTopic | null>(null)
const category = ref<KnowledgeCategory | null>(null)
const neighbors = ref<QuestionNeighbors>({ previous: null, next: null })
const loading = ref(true)
const errorMessage = ref('')
const notFound = ref(false)
const showAnswer = ref(true)
const readProgress = ref(0)
const showBackToTop = ref(false)
const isActiveView = ref(true)
const starring = ref(false)
const pinning = ref(false)
const copiedKind = ref<'link' | 'content' | ''>('')
const tocHeadings = ref<TocHeading[]>([])
const mobileTocOpen = ref(false)
const activeHeadingId = ref('')
const tocSheetListRef = ref<HTMLElement | null>(null)
const markdownContainerRef = ref<HTMLElement | null>(null)
const htmlRendererRef = ref<InstanceType<typeof HtmlAnswerRenderer> | null>(null)
let scrollRafId = 0
let copyTimer: number | null = null

const { loading: randomLoading, errorMessage: randomError, goRandom } = useRandomQuestion()
let requestVersion = 0

const previousQuestion = computed(() => neighbors.value.previous)
const nextQuestion = computed(() => neighbors.value.next)
const answerText = computed(() => question.value?.answerText?.trim() || '')
const answerIsHtml = computed(() => isHtmlAnswer(answerText.value))
const entryType = computed(() => normalizeEntryType(question.value?.entryType))
const isQaEntry = computed(() => entryType.value === 'qa')
const hasToc = computed(() => showAnswer.value && tocHeadings.value.length >= 2)

function syncReadingMetrics() {
  scrollRafId = 0
  if (!isActiveView.value) return
  const doc = document.documentElement
  const maxScroll = Math.max(0, doc.scrollHeight - window.innerHeight)
  const y = window.scrollY
  readProgress.value = maxScroll > 40 ? Math.min(1, Math.max(0, y / maxScroll)) : 0
  showBackToTop.value = y > 360
  updateActiveHeading()
}

function collectHeadingPositions(): { id: string; top: number }[] {
  if (answerIsHtml.value) return htmlRendererRef.value?.getHeadingPositions() ?? []
  const root = markdownContainerRef.value
  if (!root) return []
  const positions: { id: string; top: number }[] = []
  for (const item of tocHeadings.value) {
    const el = root.querySelector(`#${CSS.escape(item.id)}`)
    if (el) positions.push({ id: item.id, top: el.getBoundingClientRect().top + window.scrollY })
  }
  return positions
}

/** 滚动高亮：取视口上沿（预留顶栏高度）之上最后一个标题作为当前章节。 */
function updateActiveHeading() {
  if (!hasToc.value) {
    activeHeadingId.value = ''
    return
  }
  const line = window.scrollY + 96
  let current = ''
  for (const item of collectHeadingPositions().sort((a, b) => a.top - b.top)) {
    if (item.top <= line) current = item.id
    else break
  }
  if (activeHeadingId.value !== current) activeHeadingId.value = current
}

function scheduleReadingMetrics() {
  if (scrollRafId || !isActiveView.value) return
  scrollRafId = window.requestAnimationFrame(syncReadingMetrics)
}

function scrollToTop() {
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  window.scrollTo({ top: 0, behavior: reduceMotion ? 'auto' : 'smooth' })
}

function parseQuestionId(value: unknown): number | null {
  if (typeof value !== 'string' || !/^[1-9][0-9]*$/.test(value)) return null
  const id = Number(value)
  return Number.isSafeInteger(id) ? id : null
}

function extractMarkdownHeadings() {
  if (answerIsHtml.value || !markdownContainerRef.value) return
  const nodes = markdownContainerRef.value.querySelectorAll('h1, h2, h3')
  const list: TocHeading[] = []
  nodes.forEach((node, idx) => {
    const text = (node.textContent || '').replace(/\s+/g, ' ').trim()
    if (!text) return
    const id = `md-toc-h-${idx + 1}`
    node.setAttribute('id', id)
    list.push({ id, text, level: Number(node.tagName.slice(1)) || 2 })
  })
  tocHeadings.value = list
}

function onHtmlHeadings(items: TocHeading[]) {
  if (answerIsHtml.value) {
    tocHeadings.value = items
  }
}

function jumpToHeading(id: string) {
  mobileTocOpen.value = false
  if (answerIsHtml.value) {
    htmlRendererRef.value?.scrollToHeading(id)
    return
  }
  const target = markdownContainerRef.value?.querySelector(`#${CSS.escape(id)}`)
  if (target) {
    const top = target.getBoundingClientRect().top + window.scrollY - 84 - entryStemOffset()
    const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    window.scrollTo({ top: Math.max(0, top), behavior: reduceMotion ? 'auto' : 'smooth' })
  }
}

async function copyText(text: string, kind: 'link' | 'content') {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    copiedKind.value = kind
    if (copyTimer) window.clearTimeout(copyTimer)
    copyTimer = window.setTimeout(() => {
      copiedKind.value = ''
    }, 1800)
  } catch (err) {
    console.error('复制失败', err)
  }
}

function copyEntryLink() {
  void copyText(window.location.href, 'link')
}

function copyEntryContent() {
  if (!question.value) return
  const text = `# ${isHtmlAnswer(question.value.questionText) ? formatPromptPreview(question.value.questionText) : question.value.questionText}

${answerText.value}`
  void copyText(text, 'content')
}

async function handleToggleStar() {
  if (!question.value || starring.value) return
  starring.value = true
  try {
    question.value = await toggleQuestionStar(question.value.id)
  } catch (err) {
    console.error('星标状态更新失败', err)
  } finally {
    starring.value = false
  }
}

async function handleTogglePin() {
  if (!question.value || pinning.value) return
  pinning.value = true
  try {
    question.value = await toggleQuestionPin(question.value.id)
  } catch (err) {
    console.error('置顶状态更新失败', err)
  } finally {
    pinning.value = false
  }
}

/** 后台补齐专题、分类与上下篇，关联请求失败不影响正文阅读。 */
async function loadContext(current: KnowledgeQuestion, version: number) {
  const results = await Promise.allSettled([
    getQuestionNeighbors(current.id).then(async (value) => {
      if (version !== requestVersion) return
      neighbors.value = value
      // 上下篇导航渲染后，按最新文档高度刷新阅读进度。
      await nextTick()
      if (version === requestVersion) scheduleReadingMetrics()
    }),
    getTopic(current.topicId).then(async (value) => {
      // 快速切换条目时，忽略旧请求并避免继续加载旧分类。
      if (version !== requestVersion) return
      topic.value = value
      const parent = await getCategory(value.categoryId)
      if (version === requestVersion) category.value = parent
    }),
  ])
  if (version !== requestVersion) return
  for (const result of results) {
    if (result.status === 'rejected') console.error('条目关联信息加载失败', result.reason)
  }
}

async function loadQuestion(silent = false) {
  const version = ++requestVersion
  if (!silent) {
    question.value = null
    topic.value = null
    category.value = null
    neighbors.value = { previous: null, next: null }
    tocHeadings.value = []
    mobileTocOpen.value = false
    activeHeadingId.value = ''
    loading.value = true
    errorMessage.value = ''
    notFound.value = false
    showAnswer.value = true
  }

  const questionId = parseQuestionId(route.params.id)
  if (questionId === null) {
    question.value = null
    topic.value = null
    category.value = null
    neighbors.value = { previous: null, next: null }
    notFound.value = true
    loading.value = false
    return
  }

  const prevQuestion = question.value
  try {
    const current = await getQuestion(questionId)
    if (version !== requestVersion) return
    // 写操作（星标/置顶）进行中或数据对象已被替换时，丢弃静默刷新结果，避免覆盖最新状态。
    if (silent && (starring.value || pinning.value || question.value !== prevQuestion)) return
    question.value = current
    errorMessage.value = ''
    notFound.value = false
    if (silent) {
      await loadContext(current, version)
      await nextTick()
      if (version === requestVersion) {
        extractMarkdownHeadings()
        syncReadingMetrics()
      }
    } else {
      // 正文优先显示，关联信息在后台补齐，不阻塞阅读。
      void loadContext(current, version)
    }
  } catch (error) {
    if (version !== requestVersion) return
    if (axios.isAxiosError(error) && error.response?.status === 404) {
      question.value = null
      topic.value = null
      category.value = null
      neighbors.value = { previous: null, next: null }
      tocHeadings.value = []
      mobileTocOpen.value = false
      errorMessage.value = ''
      notFound.value = true
    } else {
      console.error('条目详情加载失败', error)
      if (silent) throw error
      errorMessage.value = '条目数据加载失败，请检查网络连接后重试。'
    }
  } finally {
    if (!silent && version === requestVersion) {
      loading.value = false
      await nextTick()
      if (version !== requestVersion) return
      extractMarkdownHeadings()
      syncReadingMetrics()
    }
  }
}

async function handlePageRefresh() {
  if (loading.value || starring.value || pinning.value) return
  const silent = !errorMessage.value && !notFound.value && question.value !== null
  await loadQuestion(silent)
}

watch(() => route.params.id, () => { void loadQuestion() }, { immediate: true })
usePageRefresh(handlePageRefresh)
watch(answerText, async () => {
  await nextTick()
  extractMarkdownHeadings()
})

watch(hasToc, (value) => {
  if (!value) {
    mobileTocOpen.value = false
    activeHeadingId.value = ''
  } else {
    scheduleReadingMetrics()
  }
})
watch(mobileTocOpen, async (open) => {
  if (!open) return
  updateActiveHeading()
  await nextTick()
  const list = tocSheetListRef.value
  const active = list?.querySelector<HTMLElement>('.is-active')
  if (list && active) list.scrollTop = Math.max(0, active.offsetTop - list.clientHeight / 2 + active.offsetHeight / 2)
})

function onTocKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && mobileTocOpen.value) mobileTocOpen.value = false
}

onMounted(() => {
  window.addEventListener('keydown', onTocKeydown)
  window.addEventListener('scroll', scheduleReadingMetrics, { passive: true })
  window.addEventListener('resize', scheduleReadingMetrics, { passive: true })
})
onActivated(() => {
  isActiveView.value = true
  scheduleReadingMetrics()
})
onDeactivated(() => {
  isActiveView.value = false
  mobileTocOpen.value = false
  if (scrollRafId) { window.cancelAnimationFrame(scrollRafId); scrollRafId = 0 }
})
onUnmounted(() => {
  // 组件卸载后作废在途请求，避免过期回写和后续关联请求。
  ++requestVersion
  window.removeEventListener('scroll', scheduleReadingMetrics)
  window.removeEventListener('keydown', onTocKeydown)
  window.removeEventListener('resize', scheduleReadingMetrics)
  if (scrollRafId) { window.cancelAnimationFrame(scrollRafId); scrollRafId = 0 }
  if (copyTimer) window.clearTimeout(copyTimer)
})
</script>

<template>
  <div class="question-page">
    <div v-if="isActiveView && question && !loading" class="reading-progress-track" aria-hidden="true">
      <div class="reading-progress-bar" :style="{ transform: `scaleX(${readProgress})` }"></div>
    </div>

    <nav v-if="loading || notFound || errorMessage" class="breadcrumbs-fallback" aria-label="面包屑导航">
      <RouterLink to="/"><Home :size="14" aria-hidden="true" />首页</RouterLink>
      <ChevronRight :size="14" aria-hidden="true" />
      <span aria-current="page">条目详情</span>
    </nav>

    <div v-if="loading" class="skeleton-page" role="status" aria-label="加载条目详情中">
      <div class="skeleton-card skeleton-hero" aria-hidden="true">
        <div class="skeleton-line skeleton-line-lg skeleton-shimmer" style="width: 72%"></div>
        <div class="skeleton-line skeleton-shimmer" style="width: 44%"></div>
      </div>
      <div class="skeleton-card skeleton-answer" aria-hidden="true">
        <div class="skeleton-line skeleton-line-lg skeleton-shimmer" style="width: 30%"></div>
        <div class="skeleton-line skeleton-shimmer" style="width: 96%"></div>
        <div class="skeleton-line skeleton-shimmer" style="width: 88%"></div>
        <div class="skeleton-line skeleton-shimmer" style="width: 78%"></div>
      </div>
    </div>

    <section v-else-if="notFound" class="state-card">
      <div class="state-icon" aria-hidden="true"><CircleHelp :size="34" /></div>
      <h1>未找到对应条目</h1>
      <p>该知识条目可能已被移除，或链接地址不正确。</p>
      <RouterLink class="primary-link" to="/">返回首页</RouterLink>
    </section>

    <section v-else-if="errorMessage" class="state-card" role="alert">
      <div class="state-icon is-error" aria-hidden="true"><AlertCircle :size="34" /></div>
      <h1>加载失败</h1>
      <p>{{ errorMessage }}</p>
      <button type="button" class="primary-link" @click="loadQuestion()">重新加载</button>
    </section>

    <template v-else-if="question">
      <EntryPromptHeader
        :question="question"
        :category="category"
        :topic="topic"
        :entry-type="entryType"
        :starring="starring"
        :pinning="pinning"
        :copied-kind="copiedKind"
        :has-answer="Boolean(answerText)"
        @toggle-star="handleToggleStar"
        @toggle-pin="handleTogglePin"
        @copy-link="copyEntryLink"
        @copy-content="copyEntryContent"
      />

      <div class="detail-layout" :class="{ 'has-toc': hasToc }">
        <section class="answer-section" aria-labelledby="answer-heading">
          <div class="answer-heading">
            <h2 id="answer-heading"><BookOpenCheck :size="16" aria-hidden="true" />{{ isQaEntry ? '解析内容' : '内容详情' }}</h2>
            <div class="answer-heading-actions">
              <button
                v-if="hasToc"
                type="button"
                class="mobile-toc-chip"
                :aria-expanded="mobileTocOpen"
                @click="mobileTocOpen = !mobileTocOpen"
              >
                <ListTree :size="14" aria-hidden="true" />
                目录（{{ tocHeadings.length }}）
                <ChevronDown :size="14" :class="{ 'is-rotated': mobileTocOpen }" aria-hidden="true" />
              </button>
              <button v-if="answerText && isQaEntry" type="button" class="answer-toggle" @click="showAnswer = !showAnswer">
                <EyeOff v-if="showAnswer" :size="15" aria-hidden="true" />
                <Eye v-else :size="15" aria-hidden="true" />
                {{ showAnswer ? '自测遮罩' : '显示解析' }}
              </button>
            </div>
          </div>

          <div class="answer-card" :class="{ 'answer-card-html': answerIsHtml && showAnswer, 'is-empty': !answerText, 'is-hidden': !showAnswer, 'is-collapsed': !showAnswer }">
            <p v-if="!answerText" class="empty-answer">该条目尚未补充正文内容。</p>
            <template v-else>
              <div class="answer-collapse" :class="{ 'is-collapsed': !showAnswer }">
                <div class="answer-collapse-inner">
                  <HtmlAnswerRenderer v-if="answerIsHtml" ref="htmlRendererRef" :source="answerText" @headings="onHtmlHeadings" @layout="scheduleReadingMetrics" />
                  <div v-else ref="markdownContainerRef">
                    <MarkdownContent class="answer-text" :source="answerText" />
                  </div>
                </div>
              </div>
              <p v-if="!showAnswer" class="hidden-answer">解析已遮罩，点击右上角“显示解析”查看</p>
            </template>
          </div>
        </section>

        <aside v-if="hasToc" class="desktop-toc" aria-label="目录大纲">
          <div class="desktop-toc-card">
            <div class="desktop-toc-header"><ListTree :size="15" aria-hidden="true" />目录大纲</div>
            <ul class="toc-list">
              <li v-for="item in tocHeadings" :key="item.id" :class="`toc-level-${item.level}`">
                <button type="button" @click="jumpToHeading(item.id)">{{ item.text }}</button>
              </li>
            </ul>
          </div>
        </aside>
      </div>

      <nav v-if="previousQuestion || nextQuestion" class="question-navigation" aria-label="条目切换">
        <RouterLink v-if="previousQuestion" class="nav-card" :to="`/entries/${previousQuestion.id}`">
          <span class="nav-direction"><ArrowLeft :size="16" aria-hidden="true" />上一篇</span>
          <strong>{{ formatPromptPreview(previousQuestion.questionText) }}</strong>
        </RouterLink>
        <RouterLink v-if="nextQuestion" class="nav-card nav-next" :to="`/entries/${nextQuestion.id}`">
          <span class="nav-direction">下一篇<ArrowRight :size="16" aria-hidden="true" /></span>
          <strong>{{ formatPromptPreview(nextQuestion.questionText) }}</strong>
        </RouterLink>
      </nav>

      <div class="random-next">
        <button type="button" class="random-next-button" :disabled="randomLoading" @click="goRandom(question.id)">
          <Shuffle :size="17" aria-hidden="true" />{{ randomLoading ? '加载中…' : '随手回顾下一篇' }}
        </button>
        <span v-if="randomError" class="random-next-error" role="alert">{{ randomError }}</span>
      </div>
    </template>

    <Transition name="fab-pop">
      <button
        v-if="isActiveView && question && !loading && showBackToTop"
        type="button"
        class="back-to-top-fab"
        aria-label="回到顶部"
        title="回到顶部"
        @click="scrollToTop"
      >
        <ArrowUp :size="19" aria-hidden="true" />
      </button>
    </Transition>

    <Transition name="fab-pop">
      <button
        v-if="isActiveView && question && !loading && hasToc && showBackToTop && !mobileTocOpen"
        type="button"
        class="toc-fab"
        aria-label="打开目录"
        title="目录"
        @click="mobileTocOpen = true"
      >
        <ListTree :size="19" aria-hidden="true" />
      </button>
    </Transition>

    <Teleport to="body">
      <Transition name="toc-sheet">
        <div v-if="isActiveView && hasToc && mobileTocOpen" class="toc-sheet-root" role="dialog" aria-modal="true" aria-label="目录大纲">
          <div class="toc-sheet-mask" @click="mobileTocOpen = false"></div>
          <div class="toc-sheet">
            <div class="toc-sheet-header">
              <span class="toc-sheet-title"><ListTree :size="15" aria-hidden="true" />目录大纲</span>
              <button type="button" class="toc-sheet-close" aria-label="关闭目录" @click="mobileTocOpen = false">
                <X :size="17" aria-hidden="true" />
              </button>
            </div>
            <ul ref="tocSheetListRef" class="toc-sheet-list">
              <li v-for="item in tocHeadings" :key="item.id" :class="`toc-level-${item.level}`">
                <button
                  type="button"
                  :class="{ 'is-active': item.id === activeHeadingId }"
                  :aria-current="item.id === activeHeadingId ? 'location' : undefined"
                  @click="jumpToHeading(item.id)"
                >{{ item.text }}</button>
              </li>
            </ul>
          </div>
        </div>
      </Transition>
    </Teleport>
  </div>
</template>

<style scoped>
.question-page { padding: 0; color: #0f172a; }
.breadcrumbs-fallback { display: flex; align-items: center; gap: 6px; margin-bottom: var(--breadcrumb-gap); color: #64748b; font-size: 13px; }
.breadcrumbs-fallback a { display: inline-flex; align-items: center; gap: 5px; color: #64748b; text-decoration: none; }
.breadcrumbs-fallback a:hover { color: #2563eb; }
.breadcrumbs-fallback > svg { flex-shrink: 0; color: #94a3b8; }
.skeleton-page { display: flex; flex-direction: column; gap: 14px; }
.skeleton-hero { padding: 18px 20px; }
.skeleton-answer { padding: 20px 24px; }
.answer-section { margin-top: 0; }
.answer-heading { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 10px; }
.answer-heading h2 { display: inline-flex; align-items: center; gap: 6px; margin: 0; font-size: 14px; font-weight: 700; color: #475569; letter-spacing: 0.01em; }
.answer-heading h2 > svg { width: 16px; height: 16px; color: #64748b; flex-shrink: 0; }
.answer-heading-actions { display: inline-flex; align-items: center; gap: 6px; flex-shrink: 0; }
.mobile-toc-chip { display: none; align-items: center; gap: 5px; height: 32px; padding: 0 10px; border: 1px solid #e2e8f0; border-radius: 8px; background: #fff; color: #475569; font: inherit; font-size: 12.5px; font-weight: 600; cursor: pointer; transition: background .15s ease, border-color .15s ease, color .15s ease; }
.mobile-toc-chip:hover { border-color: #cbd5e1; background: #f8fafc; color: #1e293b; }
.mobile-toc-chip svg.is-rotated { transform: rotate(180deg); }
.answer-toggle { display: inline-flex; align-items: center; justify-content: center; gap: 5px; height: 32px; padding: 0 11px; border: 1px solid #bfdbfe; border-radius: 8px; background: #fff; color: #1d4ed8; font: inherit; font-size: 12.5px; font-weight: 600; cursor: pointer; transition: background .16s, border-color .16s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.answer-toggle:hover { background: #eff6ff; }
.answer-toggle:active { transform: scale(0.95); }
.reading-progress-track { position: fixed; top: var(--header-height); left: 0; right: 0; z-index: 45; height: 2px; background: transparent; pointer-events: none; }
.reading-progress-bar { width: 100%; height: 100%; background: linear-gradient(90deg, #3b82f6, #6366f1); transform-origin: left center; will-change: transform; }
.answer-collapse { display: grid; grid-template-rows: 1fr; opacity: 1; transition: grid-template-rows 240ms var(--ease-enter, cubic-bezier(0.22, 1, 0.36, 1)), opacity 200ms var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.answer-collapse.is-collapsed { grid-template-rows: 0fr; opacity: 0; }
.answer-collapse-inner { overflow: hidden; min-height: 0; }
.answer-card { min-height: 100px; padding: 24px 28px; border: 1px solid #e2e8f0; border-radius: 14px; background: #fff; box-shadow: 0 4px 16px #0f172a06; }
.answer-card.is-collapsed { min-height: 0; padding: 14px 18px; }
.answer-card.answer-card-html { min-height: 0; padding: 0; border: 0; border-radius: 0; background: transparent; box-shadow: none; overflow: visible; }
.answer-text { line-height: 1.78; }
.empty-answer, .hidden-answer { margin: 0; color: #64748b; font-size: 14px; line-height: 1.75; }
.back-to-top-fab { position: fixed; right: 16px; bottom: 22px; z-index: 35; display: grid; place-items: center; width: 42px; height: 42px; padding: 0; border: 1px solid #dbeafe; border-radius: 50%; background: rgba(255, 255, 255, .94); color: #2563eb; box-shadow: 0 8px 22px rgba(30, 64, 175, .16); backdrop-filter: blur(8px); -webkit-backdrop-filter: blur(8px); cursor: pointer; transition: background .16s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)), box-shadow .16s; }
.back-to-top-fab:hover { background: #eff6ff; box-shadow: 0 10px 26px rgba(30, 64, 175, .22); }
.back-to-top-fab:active { transform: scale(0.92); }
.fab-pop-enter-active { transition: opacity 220ms var(--ease-enter, cubic-bezier(0.22, 1, 0.36, 1)), transform 220ms var(--ease-enter, cubic-bezier(0.22, 1, 0.36, 1)); }
.fab-pop-leave-active { transition: opacity 150ms var(--ease-exit, cubic-bezier(0.4, 0, 1, 1)), transform 150ms var(--ease-exit, cubic-bezier(0.4, 0, 1, 1)); }
.fab-pop-enter-from, .fab-pop-leave-to { opacity: 0; transform: translateY(10px) scale(0.9); }
.question-navigation { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; margin-top: 20px; }
.nav-card { display: flex; flex-direction: column; gap: 6px; padding: 14px 16px; border: 1px solid #e2e8f0; border-radius: var(--card-radius); background: #fff; color: #0f172a; text-decoration: none; transition: border-color .18s, transform .18s, box-shadow .18s; }
.nav-card:hover { border-color: #93c5fd; transform: translateY(-2px); box-shadow: 0 10px 22px #1d4ed812; }
.nav-card:active { transform: scale(0.982); background: #f5f9ff; border-color: #93c5fd; transition-duration: 100ms; }
.nav-direction { display: inline-flex; align-items: center; gap: 6px; color: #2563eb; font-size: 12px; font-weight: 700; }
.nav-card strong { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; overflow-wrap: anywhere; line-height: 1.45; font-size: 14px; }
.nav-next { text-align: right; }
.nav-next .nav-direction { justify-content: flex-end; }
.random-next { display: flex; flex-wrap: wrap; align-items: center; justify-content: center; gap: 10px; margin-top: 14px; }
.random-next-button { display: inline-flex; align-items: center; gap: 7px; min-height: 38px; padding: 9px 18px; border: 1px solid #c7d7f5; border-radius: 10px; background: #fff; color: #2563eb; font: inherit; font-size: 14px; font-weight: 700; cursor: pointer; transition: border-color .18s, background .18s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.random-next-button:hover:not(:disabled) { border-color: #93b4ee; background: #f4f8ff; }
.random-next-button:active:not(:disabled) { transform: scale(0.97); background: #eff6ff; }
.random-next-button:disabled { cursor: progress; opacity: .7; }
.random-next-error { color: #b91c1c; font-size: 13px; }
.state-card { padding: 36px 20px; border: 1px solid #e2e8f0; border-radius: 14px; background: #fff; text-align: center; }
.state-card h1 { margin: 0 0 8px; font-size: 19px; }
.state-card p { margin: 0 auto 16px; color: #64748b; font-size: 14px; line-height: 1.65; }
.state-icon { display: grid; place-items: center; width: 48px; height: 48px; margin: 0 auto 12px; border-radius: 14px; background: #eff6ff; color: #2563eb; }
.state-icon.is-error { background: #fef2f2; color: #dc2626; }
.primary-link { display: inline-block; padding: 9px 18px; border: 0; border-radius: 9px; background: #2563eb; color: #fff; font: inherit; font-size: 14px; font-weight: 600; text-decoration: none; cursor: pointer; }
.primary-link:hover { background: #1d4ed8; text-decoration: none; }
.question-page a:focus-visible, .question-page button:focus-visible { outline: 3px solid #2563eb; outline-offset: 3px; }
.detail-layout { display: block; }
.detail-layout.has-toc { display: grid; grid-template-columns: minmax(0, 1fr) 236px; gap: 20px; align-items: start; }
.desktop-toc { position: sticky; top: calc(82px + var(--entry-stem-h, 0px)); max-height: calc(100vh - 104px - var(--entry-stem-h, 0px)); overflow-y: auto; }
.desktop-toc-card { padding: 14px; border: 1px solid #e2e8f0; border-radius: 14px; background: #fff; }
.desktop-toc-header { display: flex; align-items: center; gap: 6px; margin-bottom: 10px; font-size: 13px; font-weight: 700; color: #334155; }
.toc-list { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 4px; }
.toc-list li button { display: block; width: 100%; padding: 5px 8px; border: 0; border-radius: 7px; background: transparent; color: #475569; font: inherit; font-size: 13px; line-height: 1.45; text-align: left; cursor: pointer; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.toc-list li button:hover { background: #eff6ff; color: #1d4ed8; }
.toc-list li.toc-level-3 button { padding-left: 20px; font-size: 12px; color: #64748b; }
@media (max-width: 1080px) {
  .detail-layout.has-toc { display: block; }
  .desktop-toc { display: none; }
  .mobile-toc-chip { display: inline-flex; }
}
@media (max-width: 720px) {
  .answer-card { padding: 16px 14px; }
  .answer-card.answer-card-html { padding: 0; }
  .question-navigation { grid-template-columns: 1fr; gap: 10px; }
  .nav-next { text-align: left; }
  .nav-next .nav-direction { justify-content: flex-start; }
  .state-card { padding: 28px 16px; }
}
@media (prefers-reduced-motion: reduce) {
  .nav-card { transition: none; }
  .nav-card:hover, .nav-card:active, .answer-toggle:active, .random-next-button:active, .back-to-top-fab:active { transform: none; }
  .answer-collapse, .fab-pop-enter-active, .fab-pop-leave-active { transition: none; }
}

/* 移动端悬浮目录按钮与底部抽屉 */
.toc-fab { position: fixed; right: 16px; bottom: 76px; z-index: 35; display: none; place-items: center; width: 42px; height: 42px; padding: 0; border: 1px solid #dbeafe; border-radius: 50%; background: rgba(255, 255, 255, .94); color: #2563eb; box-shadow: 0 8px 22px rgba(30, 64, 175, .16); backdrop-filter: blur(8px); -webkit-backdrop-filter: blur(8px); cursor: pointer; transition: background .16s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)), box-shadow .16s; }
.toc-fab:hover { background: #eff6ff; }
.toc-fab:active { transform: scale(0.92); }
.toc-sheet-root { position: fixed; inset: 0; z-index: 60; display: flex; align-items: flex-end; }
.toc-sheet-mask { position: absolute; inset: 0; background: rgba(15, 23, 42, .38); touch-action: none; }
.toc-sheet { position: relative; display: flex; flex-direction: column; width: 100%; max-height: 60vh; border-radius: 16px 16px 0 0; background: #fff; box-shadow: 0 -10px 30px rgba(15, 23, 42, .18); padding-bottom: env(safe-area-inset-bottom, 0px); }
.toc-sheet-header { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 12px 12px 6px 16px; flex-shrink: 0; }
.toc-sheet-title { display: inline-flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 700; color: #334155; }
.toc-sheet-close { display: grid; place-items: center; width: 32px; height: 32px; padding: 0; border: 0; border-radius: 8px; background: transparent; color: #64748b; cursor: pointer; }
.toc-sheet-close:active { background: #f1f5f9; }
.toc-sheet-list { position: relative; flex: 1; min-height: 0; margin: 0; padding: 4px 10px 12px; list-style: none; overflow-y: auto; overscroll-behavior: contain; }
.toc-sheet-list li button { display: block; width: 100%; padding: 10px 12px; border: 0; border-radius: 9px; background: transparent; color: #334155; font: inherit; font-size: 14px; line-height: 1.5; text-align: left; cursor: pointer; }
.toc-sheet-list li.toc-level-3 button { padding-left: 28px; font-size: 13px; color: #64748b; }
.toc-sheet-list li button:active { background: #f1f5f9; }
.toc-sheet-list li button.is-active { background: #eff6ff; color: #1d4ed8; font-weight: 700; }
.toc-sheet-enter-active, .toc-sheet-leave-active { transition: opacity 200ms ease; }
.toc-sheet-enter-active .toc-sheet, .toc-sheet-leave-active .toc-sheet { transition: transform 240ms var(--ease-enter, cubic-bezier(0.22, 1, 0.36, 1)); }
.toc-sheet-enter-from, .toc-sheet-leave-to { opacity: 0; }
.toc-sheet-enter-from .toc-sheet, .toc-sheet-leave-to .toc-sheet { transform: translateY(100%); }
@media (max-width: 1080px) { .toc-fab { display: grid; } }
@media (min-width: 1081px) { .toc-sheet-root { display: none; } }
@media (prefers-reduced-motion: reduce) {
  .toc-fab:active { transform: none; }
  .toc-sheet-enter-active, .toc-sheet-leave-active, .toc-sheet-enter-active .toc-sheet, .toc-sheet-leave-active .toc-sheet { transition: none; }
}</style>