<script setup lang='ts'>
import { Home, ChevronRight, Layers3, BookOpen, ArrowUpRight, CircleHelp, AlertCircle, ImagePlus, RotateCcw, LoaderCircle, X } from '@lucide/vue'
import axios from 'axios'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useCachedRoute } from '../router/useCachedRoute'
import { deleteCategoryIcon, errorDetail, getCategory, getTopics, saveCategoryIcon, type KnowledgeCategory, type KnowledgeTopic } from '../api/knowledge'
import MarkdownContent from '../components/MarkdownContent.vue'
import ListPagination from '../components/ListPagination.vue'
import SmartIcon from '../components/SmartIcon.vue'
import HelpButton from '../components/HelpButton.vue'
import HelpModal from '../components/HelpModal.vue'
import { convertCategoryIconFile } from '../utils/categoryIcon'
import { readRememberedPage, rememberPage } from '../utils/pageMemory'
import { markdownToPlainText } from '../utils/plainText'
import { usePageRefresh } from '../composables/usePageRefresh'

/** 分类详情页通过 ID 查询分类信息，并按页加载所属主题。 */
const route = useCachedRoute()
const category = ref<KnowledgeCategory | null>(null)
const topics = ref<KnowledgeTopic[]>([])
const topicPage = ref(1)
const topicPages = ref(0)
const topicTotal = ref(0)
const loading = ref(true)
const errorMessage = ref('')
const notFound = ref(false)
let requestVersion = 0

/** 仅网页端支持上传和管理分类自定义图标，安卓原生端只读展示。 */
const isNativeAndroid = typeof navigator !== 'undefined' && navigator.userAgent.includes('KnowledgeInterviewAndroid/')
const iconModalOpen = ref(false)
const iconHelpOpen = ref(false)
const iconInputRef = ref<HTMLInputElement | null>(null)
const pendingIconDataUrl = ref<string | null>(null)
const iconBusy = ref(false)
const iconError = ref('')
const previewIconUrl = computed(() => pendingIconDataUrl.value ?? category.value?.iconDataUrl ?? null)

function openIconModal() {
  if (isNativeAndroid || !category.value) return
  pendingIconDataUrl.value = null
  iconError.value = ''
  iconModalOpen.value = true
}

function closeIconModal() {
  if (iconBusy.value) return
  iconModalOpen.value = false
  iconHelpOpen.value = false
  pendingIconDataUrl.value = null
  iconError.value = ''
}

function handleIconModalKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape' || iconHelpOpen.value || iconBusy.value) return
  event.stopPropagation()
  closeIconModal()
}

watch(iconModalOpen, (open) => {
  if (open) {
    document.addEventListener('keydown', handleIconModalKeydown)
  } else {
    document.removeEventListener('keydown', handleIconModalKeydown)
  }
})

onBeforeUnmount(() => {
  document.removeEventListener('keydown', handleIconModalKeydown)
})

function triggerIconPick() {
  if (iconBusy.value) return
  iconInputRef.value?.click()
}

async function onIconFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  iconError.value = ''
  try {
    pendingIconDataUrl.value = await convertCategoryIconFile(file)
  } catch (err) {
    pendingIconDataUrl.value = null
    iconError.value = err instanceof Error ? err.message : '图片处理失败，请重试。'
  }
}

async function handleSaveIcon() {
  if (!category.value || !pendingIconDataUrl.value || iconBusy.value) return
  iconBusy.value = true
  iconError.value = ''
  try {
    const res = await saveCategoryIcon(category.value.id, pendingIconDataUrl.value)
    category.value = { ...category.value, iconDataUrl: res.iconDataUrl }
    pendingIconDataUrl.value = null
    iconModalOpen.value = false
  } catch (err) {
    iconError.value = errorDetail(err) ?? '图标保存失败，请稍后重试。'
  } finally {
    iconBusy.value = false
  }
}

async function handleResetIcon() {
  if (!category.value || !category.value.iconDataUrl || iconBusy.value) return
  iconBusy.value = true
  iconError.value = ''
  try {
    await deleteCategoryIcon(category.value.id)
    category.value = { ...category.value, iconDataUrl: null }
    pendingIconDataUrl.value = null
    iconModalOpen.value = false
  } catch (err) {
    iconError.value = errorDetail(err) ?? '恢复默认图标失败，请稍后重试。'
  } finally {
    iconBusy.value = false
  }
}

const sortedTopics = computed(() =>
  [...topics.value].sort((a, b) => a.sortOrder - b.sortOrder || a.id - b.id),
)

function parseCategoryId(value: unknown): number | null {
  if (typeof value !== 'string' || !/^[1-9][0-9]*$/.test(value)) return null
  const id = Number(value)
  return Number.isSafeInteger(id) ? id : null
}

/** 页码按分类维度记忆，整页刷新后可回到原分页。 */
function categoryPageKey(id: number): string {
  return `category:${id}`
}

/** 路由变更重置页码；翻页时只加载目标页，旧请求结果不覆盖新页面。 */
async function loadCategory(resetPage = false, silent = false) {
  const version = ++requestVersion
  const categoryId = parseCategoryId(route.params.id)
  if (resetPage) topicPage.value = categoryId === null ? 1 : readRememberedPage(categoryPageKey(categoryId))
  if (!silent) {
    category.value = null
    topics.value = []
    loading.value = true
    errorMessage.value = ''
    notFound.value = false
  }
  if (categoryId === null) {
    category.value = null
    topics.value = []
    notFound.value = true
    loading.value = false
    return
  }

  try {
    const [currentCategory, result] = await Promise.all([
      getCategory(categoryId), getTopics(categoryId, topicPage.value),
    ])
    if (version !== requestVersion) return
    category.value = currentCategory
    topicPages.value = result.pages
    topicTotal.value = result.total
    errorMessage.value = ''
    notFound.value = false
    if (topicPage.value > Math.max(1, result.pages)) {
      topicPage.value = Math.max(1, result.pages)
      rememberPage(categoryPageKey(categoryId), Math.max(1, result.pages))
      await loadCategory(false, silent)
      return
    }
    topics.value = result.items
  } catch (error) {
    if (version !== requestVersion) return
    if (axios.isAxiosError(error) && error.response?.status === 404) {
      category.value = null
      topics.value = []
      errorMessage.value = ''
      notFound.value = true
    } else {
      console.error('分类详情加载失败', error)
      if (silent) throw error
      errorMessage.value = '分类数据加载失败，请检查网络连接后重试。'
    }
  } finally {
    if (!silent && version === requestVersion) loading.value = false
  }
}

async function handlePageRefresh() {
  if (loading.value || iconBusy.value) return
  const silent = !errorMessage.value && !notFound.value && category.value !== null
  await loadCategory(false, silent)
}

function changeTopicPage(page: number) {
  if (loading.value || page < 1 || page > topicPages.value || page === topicPage.value) return
  const categoryId = parseCategoryId(route.params.id)
  if (categoryId !== null) rememberPage(categoryPageKey(categoryId), page)
  topicPage.value = page
  void loadCategory()
}

watch(() => route.params.id, () => {
  iconModalOpen.value = false
  iconHelpOpen.value = false
  pendingIconDataUrl.value = null
  iconError.value = ''
  void loadCategory(true)
}, { immediate: true })
usePageRefresh(handlePageRefresh)
</script>

<template>
  <div class='category-page'>
    <nav class='breadcrumbs' aria-label='面包屑导航'>
      <RouterLink to='/'><Home :size='15' aria-hidden='true' />首页</RouterLink>
      <ChevronRight :size='15' aria-hidden='true' />
      <span aria-current='page'>{{ category?.name || '分类详情' }}</span>
    </nav>

    <div v-if='loading' class='skeleton-page' role='status' aria-label='加载分类详情中'>
      <div class='category-hero' aria-hidden='true'>
        <div class='hero-content' style='width: 100%'>
          <div class='hero-title-row'>
            <span class='hero-icon skeleton-shimmer' style='border: 0; box-shadow: none'></span>
            <div class='skeleton-line skeleton-line-lg skeleton-shimmer' style='width: 42%'></div>
          </div>
          <div class='skeleton-line skeleton-shimmer' style='width: 72%; margin-top: 12px'></div>
          <div class='skeleton-line-pill skeleton-shimmer' style='margin-top: 14px'></div>
        </div>
      </div>
      <div class='topics-section' aria-hidden='true'>
        <div class='topic-grid'>
          <div v-for='n in 6' :key='n' class='skeleton-card'>
            <div class='skeleton-line skeleton-shimmer' style='width: 24%'></div>
            <div class='skeleton-line skeleton-line-lg skeleton-shimmer' style='width: 72%; margin-top: 12px'></div>
            <div class='skeleton-line skeleton-shimmer' style='width: 92%'></div>
          </div>
        </div>
      </div>
    </div>

    <section v-else-if='errorMessage' class='state-panel' role='alert'>
      <div class='state-symbol' aria-hidden='true'><AlertCircle :size='30' /></div>
      <h1>加载失败</h1>
      <p>{{ errorMessage }}</p>
      <button type='button' class='primary-action' @click='loadCategory()'>重新加载</button>
    </section>

    <section v-else-if='notFound' class='state-panel'>
      <div class='state-symbol' aria-hidden='true'><CircleHelp :size='30' /></div>
      <h1>分类不存在</h1>
      <p>请返回首页查找其他分类。</p>
      <RouterLink to='/' class='primary-action'>返回首页</RouterLink>
    </section>

    <template v-else-if='category'>
      <header class='category-hero'>
        <div class='hero-content'>
          <div class='hero-title-row'>
            <button
              v-if='!isNativeAndroid'
              type='button'
              class='hero-icon hero-icon-button'
              aria-label='管理分类图标'
              title='管理分类图标'
              @click='openIconModal'
            >
              <SmartIcon :text='category.name' :image-url='category.iconDataUrl' :size='24' neutral-fallback />
            </button>
            <span v-else class='hero-icon' aria-hidden='true'>
              <SmartIcon :text='category.name' :image-url='category.iconDataUrl' :size='24' neutral-fallback />
            </span>
            <h1>{{ category.name }}</h1>
          </div>
          <MarkdownContent v-if='category.description' class='category-description' size='compact' :source='category.description' />
          <div class='hero-summary'>
            <strong>{{ topicTotal }}</strong>
            <span>个学习主题</span>
          </div>
        </div>
      </header>

      <section class='topics-section' aria-labelledby='topics-heading'>
        <div class='section-heading'>
          <div>
            <h2 id='topics-heading'><Layers3 :size='23' aria-hidden='true' />学习主题</h2>
          </div>
        </div>

        <div v-if='topicTotal' class='topic-grid'>
          <RouterLink
            v-for='(topic, index) in sortedTopics'
            :key='topic.id'
            :to='`/topics/${topic.id}`'
            class='topic-card stagger-enter'
            :style="{ '--stagger-index': index }"
          >
            <div class='topic-card-top'>
              <span class='topic-index'>{{ String((topicPage - 1) * 6 + index + 1).padStart(2, '0') }}</span>
              <span class='card-arrow' aria-hidden='true'><ArrowUpRight :size='19' /></span>
            </div>
            <h3>{{ topic.title }}</h3>
            <p v-if='topic.description' class='topic-description'>{{ markdownToPlainText(topic.description) }}</p>
          </RouterLink>
        </div>

        <div v-else class='empty-state'>
          <div class='empty-symbol' aria-hidden='true'><BookOpen :size='30' /></div>
          <h3>暂无学习主题</h3>
          <RouterLink to='/' class='home-link'>浏览其他分类 →</RouterLink>
        </div>
        <ListPagination :page-num='topicPage' :pages='topicPages' :loading='loading' @change='changeTopicPage' />
      </section>
    </template>

    <Teleport to='body'>
      <div v-if='iconModalOpen && category' class='icon-modal-backdrop' role='dialog' aria-modal='true' aria-labelledby='icon-modal-title' @click.self='closeIconModal'>
        <div class='icon-modal'>
          <header class='icon-modal-head'>
            <div class='icon-modal-title-wrap'>
              <h2 id='icon-modal-title'>管理分类图标</h2>
              <HelpButton size='sm' label='查看自定义图标说明' @click='iconHelpOpen = true' />
            </div>
            <button type='button' class='icon-modal-close' aria-label='关闭' :disabled='iconBusy' @click='closeIconModal'>
              <X :size='18' />
            </button>
          </header>
          <div class='icon-modal-body'>
            <div class='icon-preview-box'>
              <SmartIcon class='icon-preview' :text='category.name' :image-url='previewIconUrl' :size='64' neutral-fallback />
              <span class='icon-preview-name'>{{ category.name }}</span>
            </div>
            <input ref='iconInputRef' type='file' accept='image/png,image/jpeg,image/webp' class='visually-hidden' @change='onIconFileChange' />
            <p v-if='iconError' class='icon-modal-error' role='alert'>{{ iconError }}</p>
            <div class='icon-modal-actions'>
              <button type='button' class='icon-action-btn' :disabled='iconBusy' @click='triggerIconPick'>
                <ImagePlus :size='16' />
                <span>选择图片</span>
              </button>
              <button type='button' class='icon-action-btn is-danger' :disabled='iconBusy || !category.iconDataUrl' @click='handleResetIcon'>
                <RotateCcw :size='16' />
                <span>恢复默认</span>
              </button>
            </div>
          </div>
          <footer class='icon-modal-footer'>
            <button type='button' class='icon-action-btn' :disabled='iconBusy' @click='closeIconModal'>取消</button>
            <button type='button' class='primary-action icon-save-btn' :disabled='iconBusy || !pendingIconDataUrl' @click='handleSaveIcon'>
              <LoaderCircle v-if='iconBusy' :size='16' class='is-spin' />
              <span>{{ iconBusy ? '保存中…' : '保存图标' }}</span>
            </button>
          </footer>
        </div>
      </div>
    </Teleport>

    <HelpModal v-model:open='iconHelpOpen' title='自定义图标说明'>
      <ul class='icon-help-list'>
        <li>支持 PNG、JPEG、WebP 格式，原文件不超过 2 MB。</li>
        <li>前端自动等比缩放到 128×128 透明画布并导出为 PNG 保存至数据库。</li>
        <li>不支持 SVG 或外链地址；加载失败时自动回退至默认图标规则。</li>
        <li>当前仅网页端支持上传与管理，安卓端只读展示。</li>
      </ul>
      <template #footer>
        <button type='button' class='primary-action' @click='iconHelpOpen = false'>我知道了</button>
      </template>
    </HelpModal>
  </div>
</template>

<style scoped>
.category-page { padding: 0; color: #0f172a; }
.breadcrumbs { display: flex; align-items: center; gap: 8px; margin-bottom: var(--breadcrumb-gap); font-size: 13px; color: #64748b; }
.breadcrumbs a { display: inline-flex; align-items: center; gap: 5px; color: #475569; text-decoration: none; }
.breadcrumbs a:hover { color: #2563eb; }
.breadcrumbs > svg { flex-shrink: 0; color: #94a3b8; }
.breadcrumbs span:last-child { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.category-hero { display: flex; justify-content: space-between; align-items: center; gap: 20px; padding: var(--hero-padding-y) var(--hero-padding-x); overflow: hidden; border: 1px solid #dbeafe; border-radius: var(--hero-radius); background: #f5f8fe; }
.hero-content { position: relative; z-index: 1; min-width: 0; }
.hero-title-row { display: flex; align-items: center; gap: 12px; }
.hero-icon { display: grid; flex: 0 0 36px; width: 36px; height: 36px; place-items: center; border: 1px solid #d2e2ff; border-radius: 10px; background: #fff; color: #3767cd; box-shadow: 0 4px 12px #315ed214; }
.category-hero h1 { margin: 0; font-size: clamp(22px, 2.8vw, 28px); font-weight: 800; line-height: 1.3; overflow-wrap: anywhere; }
.category-description { max-width: 680px; margin: 8px 0 14px; color: #475569; font-size: 14px; }
.hero-summary { display: inline-flex; align-items: baseline; gap: 6px; padding: 6px 12px; border: 1px solid #bfdbfe; border-radius: 999px; background: #fff; color: #475569; font-size: 13px; }
.hero-summary strong { color: #1d4ed8; font-size: 16px; }
.topics-section { padding-top: var(--section-gap); }
.section-heading { display: flex; justify-content: space-between; align-items: end; gap: 12px; margin-bottom: var(--section-heading-gap); }
.section-heading h2 { display: inline-flex; align-items: center; gap: 9px; margin: 0; font-size: 19px; }
.section-heading h2 > svg { width: 19px; height: 19px; color: #4774d4; flex-shrink: 0; }
.topic-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--grid-gap); }
.topic-card { display: flex; flex-direction: column; min-width: 0; padding: var(--card-padding-y) var(--card-padding-x); border: 1px solid #e2e8f0; border-radius: var(--card-radius); background: #fff; color: inherit; text-decoration: none; transition: border-color .18s, box-shadow .18s, transform .18s; }
.topic-card:hover { transform: translateY(-2px); border-color: #93c5fd; box-shadow: 0 10px 24px #1d4ed815; }
.topic-card:active { transform: scale(0.982); background: #f5f9ff; border-color: #93c5fd; transition-duration: 100ms; }
.topic-card:focus-visible, .breadcrumbs a:focus-visible, .home-link:focus-visible, .primary-action:focus-visible { outline: 3px solid #2563eb; outline-offset: 3px; }
.topic-card-top { display: flex; justify-content: space-between; align-items: center; }
.topic-index { color: #2563eb; font-size: 12px; font-weight: 800; letter-spacing: .05em; }
.card-arrow { display: grid; place-items: center; width: 28px; height: 28px; border-radius: 8px; background: #f1f5f9; color: #64748b; transition: background .18s, color .18s; }
.topic-card:hover .card-arrow { background: #e7efff; color: #315ed2; }
.topic-card h3 { margin: 10px 0 6px; font-size: 16px; line-height: 1.4; overflow-wrap: anywhere; }
.topic-description { flex: 1; margin: 0; color: #64748b; font-size: 13px; line-height: 1.55; overflow-wrap: anywhere; display: -webkit-box; overflow: hidden; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.empty-state, .state-panel { padding: 36px 20px; border: 1px solid #e2e8f0; border-radius: 14px; background: #fff; text-align: center; }
.empty-symbol, .state-symbol { display: grid; place-items: center; width: 48px; height: 48px; margin: 0 auto 12px; border-radius: 14px; background: #eff6ff; color: #2563eb; }
.empty-state h3, .state-panel h1 { margin: 0 0 8px; font-size: 19px; }
.empty-state p, .state-panel p { margin: 0 auto 16px; color: #64748b; font-size: 14px; line-height: 1.65; }
.home-link { color: #2563eb; font-size: 14px; font-weight: 600; text-decoration: none; }
.primary-action { display: inline-block; padding: 9px 18px; border: 0; border-radius: 9px; background: #2563eb; color: #fff; font: inherit; font-size: 14px; font-weight: 600; text-decoration: none; cursor: pointer; }
.primary-action { transition: background .18s, transform var(--motion-micro, 140ms) var(--ease-micro, cubic-bezier(0.2, 0, 0, 1)); }
.primary-action:hover { background: #1d4ed8; }
.primary-action:active { transform: scale(0.96); }
.loading-spinner { display: block; width: 34px; height: 34px; margin: 0 auto 14px; border: 3px solid #dbeafe; border-top-color: #2563eb; border-radius: 50%; animation: spin .9s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
@media (max-width: 900px) {
  .topic-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 560px) {
  .section-heading h2 { font-size: 18px; }
  .topic-grid { grid-template-columns: 1fr; }
  .empty-state, .state-panel { padding: 28px 16px; }
}
@media (prefers-reduced-motion: reduce) {
  .topic-card, .card-arrow { transition: none; }
  .topic-card:hover, .topic-card:active, .primary-action:active { transform: none; }
  .loading-spinner { animation: none; }
}
.hero-icon-button { padding: 0; cursor: pointer; transition: border-color .16s, box-shadow .16s, transform .14s; overflow: hidden; }
.hero-icon-button:hover { border-color: #60a5fa; box-shadow: 0 6px 16px rgba(37, 99, 235, .18); transform: translateY(-1px); }
.hero-icon :deep(.smart-icon) { width: 100%; height: 100%; border-radius: 9px; }
.icon-modal-backdrop { position: fixed; inset: 0; z-index: 1200; background: rgba(15, 23, 42, .45); backdrop-filter: blur(2px); display: flex; align-items: center; justify-content: center; padding: 16px; }
.icon-modal { width: 100%; max-width: 400px; background: #fff; border: 1px solid #dbe5f3; border-radius: 16px; box-shadow: 0 24px 56px rgba(15, 23, 42, .22); overflow: hidden; }
.icon-modal-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 14px 18px; border-bottom: 1px solid #e6edf7; background: #f8fafd; }
.icon-modal-title-wrap { display: inline-flex; align-items: center; gap: 8px; }
.icon-modal-head h2 { margin: 0; font-size: 16px; color: #0f172a; }
.icon-modal-close { width: 32px; height: 32px; border: 0; border-radius: 8px; background: transparent; color: #64748b; display: grid; place-items: center; cursor: pointer; }
.icon-modal-close:hover:not(:disabled) { background: #e2e8f0; color: #0f172a; }
.icon-modal-body { padding: 18px; display: flex; flex-direction: column; gap: 14px; }
.icon-preview-box { display: flex; flex-direction: column; align-items: center; gap: 10px; padding: 18px; border: 1px dashed #cbd5e1; border-radius: 12px; background: #f8fafd; }
.icon-preview { width: 80px; height: 80px; border-radius: 16px; }
.icon-preview-name { font-size: 14px; font-weight: 600; color: #1e293b; }
.icon-modal-error { margin: 0; font-size: 13px; color: #b91c1c; background: #fef2f2; border: 1px solid #fecaca; border-radius: 8px; padding: 8px 10px; }
.icon-modal-actions { display: flex; gap: 10px; }
.icon-action-btn { flex: 1; display: inline-flex; align-items: center; justify-content: center; gap: 6px; min-height: 36px; padding: 6px 12px; border: 1px solid #cbd5e1; border-radius: 9px; background: #fff; color: #334155; font: inherit; font-size: 13px; font-weight: 600; cursor: pointer; }
.icon-action-btn:hover:not(:disabled) { background: #f1f5f9; border-color: #94a3b8; }
.icon-action-btn.is-danger { color: #b91c1c; border-color: #fecaca; }
.icon-action-btn.is-danger:hover:not(:disabled) { background: #fef2f2; }
.icon-action-btn:disabled, .icon-save-btn:disabled { opacity: .55; cursor: not-allowed; }
.icon-modal-footer { display: flex; justify-content: flex-end; gap: 8px; padding: 12px 18px; border-top: 1px solid #e6edf7; background: #f8fafd; }
.icon-save-btn { display: inline-flex; align-items: center; gap: 6px; }
.icon-help-list { margin: 0; padding-left: 18px; display: grid; gap: 8px; font-size: 13.5px; color: #334155; line-height: 1.6; }
.is-spin { animation: spin .9s linear infinite; }
@media (prefers-reduced-motion: reduce) { .is-spin { animation: none; } }
</style>