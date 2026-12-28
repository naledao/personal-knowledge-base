<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import { useActivePageRefresh, type PageRefreshHandler } from './composables/usePageRefresh'
import { RouterLink, RouterView, useRoute, useRouter, type LocationQueryRaw } from 'vue-router'
import { routeNavigationDirection } from './router'
import { rememberedSearchMode, rememberSearchMode, SEARCH_MODE_OPTIONS_WITH_ICONS } from './utils/searchModeMemory'
import SearchModeSelect from './components/SearchModeSelect.vue'
import type { SearchMode } from './api/knowledge'
import { BookOpenText, House, Compass, Search, KeyRound, Menu, X, RefreshCw, ServerCog, ChevronRight, Bot, PenTool, ArrowDownToLine, Globe, Cloud, Database, SlidersHorizontal } from '@lucide/vue'

/** 全站导航：PC 展示横向导航与快捷搜索，移动端使用可收起菜单。 */
const route = useRoute()
const router = useRouter()
const menuOpen = ref(false)
const searchKeyword = ref('')
/** 当前搜索模式（状态 A），与搜索页共用；顶部搜索框据此搜索并展示模式。 */
const searchMode = rememberedSearchMode
const searchPlaceholder = computed(() => (searchMode.value === 'exact' ? '输入条目 ID' : '搜索知识库'))
/** 顶部搜索框的模式下拉选项；选择后写入共用的状态 A，搜索页会同步。 */
const searchModeModel = computed<SearchMode>({
  get: () => searchMode.value,
  set: (value) => rememberSearchMode(value),
})
/** 仅内置安卓 WebView 展示服务器配置入口。 */
const isNativeAndroid = navigator.userAgent.includes('KnowledgeInterviewAndroid/')
const routeTransitionName = computed(() => (routeNavigationDirection.value === 'back' ? 'route-back' : 'route-forward'))

const activeRefreshHandler = useActivePageRefresh()
const refreshingHandler = shallowRef<PageRefreshHandler | null>(null)
const refreshErrorMessage = ref('')
let refreshToastTimer: number | null = null

const canRefreshPage = computed(() => activeRefreshHandler.value !== null)
const pageRefreshing = computed(() => activeRefreshHandler.value !== null && refreshingHandler.value === activeRefreshHandler.value)

function clearRefreshToast() {
  refreshErrorMessage.value = ''
  if (refreshToastTimer !== null) {
    window.clearTimeout(refreshToastTimer)
    refreshToastTimer = null
  }
}

function showRefreshErrorToast() {
  clearRefreshToast()
  refreshErrorMessage.value = '刷新失败，已保留原内容'
  refreshToastTimer = window.setTimeout(() => {
    refreshErrorMessage.value = ''
    refreshToastTimer = null
  }, 3000)
}

/** 调用当前页面登记的静默刷新方法，不触发整页重载。 */
async function refreshPage() {
  const handler = activeRefreshHandler.value
  if (!handler || pageRefreshing.value) return
  closeMenu()
  refreshingHandler.value = handler
  clearRefreshToast()
  const startedAt = Date.now()
  let failed = false
  try {
    await handler()
  } catch {
    failed = true
  } finally {
    const remain = Math.max(0, 400 - (Date.now() - startedAt))
    if (remain > 0) {
      await new Promise<void>((resolve) => window.setTimeout(resolve, remain))
    }
    if (refreshingHandler.value === handler) {
      refreshingHandler.value = null
    }
  }
  if (failed && activeRefreshHandler.value === handler) {
    showRefreshErrorToast()
  }
}

/** 分类、主题及问题详情统一归属于知识探索导航。 */
const activeSection = computed(() => {
  if (route.name === 'home') return 'home'
  if (route.name === 'api-key') return 'settings'
  if (route.name === 'jianguoyun-auth') return 'jianguoyun'
  if (route.name === 'database-backup') return 'database-backup'
  if (route.name === 'study-profiles') return 'study-profiles'
  if (['search', 'category-detail', 'topic-detail', 'question-detail', 'entry-detail'].includes(String(route.name))) return 'explore'
  return ''
})

function closeMenu() {
  menuOpen.value = false
}

/** 导航快捷搜索和现有搜索结果页共用 q 查询参数。 */
function submitSearch() {
  const keyword = searchKeyword.value.trim()
  closeMenu()
  // 带上当前记住的搜索模式（状态 A）；关键词模式沿用省略 mode 的写法。
  const query: LocationQueryRaw = {}
  if (keyword) query.q = keyword
  if (searchMode.value !== 'keyword') query.mode = searchMode.value
  void router.push({ name: 'search', query })
}

function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') closeMenu()
}

function handleResize() {
  if (window.innerWidth > 760) closeMenu()
}

/** 路由跳转后关闭菜单，避免覆盖新页面。 */
watch(() => route.fullPath, () => {
  closeMenu()
  clearRefreshToast()
  if (route.name === 'search') {
    searchKeyword.value = typeof route.query.q === 'string' ? route.query.q : ''
  }
}, { immediate: true })

onMounted(() => {
  window.addEventListener('keydown', handleKeydown)
  window.addEventListener('resize', handleResize)
})
onUnmounted(() => {
  window.removeEventListener('keydown', handleKeydown)
  window.removeEventListener('resize', handleResize)
  clearRefreshToast()
})
</script>

<template>
  <div class="app-shell">
    <a class="skip-link" href="#main-content">跳转到主要内容</a>
    <header class="site-header">
      <div class="header-inner">
        <RouterLink to="/" class="brand" aria-label="个人知识库首页" @click="closeMenu">
          <span class="brand-mark" aria-hidden="true">
            <BookOpenText :size="23" :stroke-width="1.9" />
          </span>
          <span class="brand-name">个人<span>知识库</span></span>
        </RouterLink>

        <nav class="desktop-nav" aria-label="主导航">
          <RouterLink to="/" :class="{ 'is-active': activeSection === 'home' }"><House :size="17" />首页</RouterLink>
          <RouterLink to="/search" :class="{ 'is-active': activeSection === 'explore' }"><Compass :size="17" />探索</RouterLink>
          <RouterLink to="/jianguoyun" :class="{ 'is-active': activeSection === 'jianguoyun' }"><Cloud :size="17" />坚果云</RouterLink>
          <RouterLink to="/database-backup" :class="{ 'is-active': activeSection === 'database-backup' }"><Database :size="17" />数据库备份</RouterLink>
          <RouterLink to="/study-profiles" :class="{ 'is-active': activeSection === 'study-profiles' }"><SlidersHorizontal :size="17" />学习画像</RouterLink>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/ai" @click="closeMenu"><Bot :size="17" />AI 助手</a>
        </nav>

        <form v-if="route.name !== 'search'" class="header-search" role="search" @submit.prevent="submitSearch">
          <label for="header-search-input" class="visually-hidden">搜索知识点</label>
          <Search class="search-icon" :size="18" aria-hidden="true" />
          <SearchModeSelect v-model="searchModeModel" :options="SEARCH_MODE_OPTIONS_WITH_ICONS" variant="header" />
          <input data-preload-route="search" id="header-search-input" v-model="searchKeyword" type="search" :placeholder="searchPlaceholder" :inputmode="searchMode === 'exact' ? 'numeric' : 'search'" autocomplete="off" />
          <button data-preload-route="search" type="submit" aria-label="搜索知识">搜索</button>
        </form>

        <div class="header-actions" :class="{ 'search-page-actions': route.name === 'search' }">
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/ai" class="mobile-menu-toggle native-ai-shortcut" aria-label="AI 助手" title="AI 助手" @click="closeMenu"><Bot :size="22" aria-hidden="true" /></a>
          <button type="button" class="page-refresh-button" :class="{ 'is-refreshing': pageRefreshing }" :disabled="!canRefreshPage || pageRefreshing" :aria-label="canRefreshPage ? '刷新当前页面数据' : '当前页面不支持刷新'" :title="canRefreshPage ? '刷新当前页面数据' : '当前页面不支持刷新'" @click="refreshPage">
            <RefreshCw :size="19" aria-hidden="true" />
          </button>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/stylus" class="native-server-link" aria-label="手写笔模式" title="手写笔模式" @click="closeMenu">
            <PenTool :size="19" aria-hidden="true" />
          </a>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/update" class="native-server-link" aria-label="检查更新" title="检查更新" @click="closeMenu">
            <ArrowDownToLine :size="19" aria-hidden="true" />
          </a>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/backend" class="native-server-link" aria-label="服务器设置" title="服务器设置" @click="closeMenu">
            <ServerCog :size="19" aria-hidden="true" />
          </a>          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/proxy" class="native-server-link" aria-label="代理设置" title="代理设置" @click="closeMenu">
            <Globe :size="19" aria-hidden="true" />
          </a>
          <RouterLink to="/api-key" class="settings-link" :class="{ 'is-active': activeSection === 'settings' }" @click="closeMenu">
            <KeyRound :size="17" aria-hidden="true" />
            <span>访问密钥设置</span>
          </RouterLink>
          <button type="button" class="mobile-menu-toggle" :aria-expanded="menuOpen" aria-controls="mobile-navigation" :aria-label="menuOpen ? '关闭导航菜单' : '打开导航菜单'" @click="menuOpen = !menuOpen">
            <Transition name="menu-icon-swap" mode="out-in">
              <X v-if="menuOpen" key="close" :size="22" aria-hidden="true" />
              <Menu v-else key="open" :size="22" aria-hidden="true" />
            </Transition>
          </button>
        </div>
      </div>
      <Transition name="mobile-nav-transition">
        <nav v-if="menuOpen" id="mobile-navigation" class="mobile-nav" aria-label="移动端导航">
          <RouterLink to="/" :class="{ 'is-active': activeSection === 'home' }" @click="closeMenu"><span class="mobile-nav-label"><House :size="18" />首页</span><ChevronRight :size="17" aria-hidden="true" /></RouterLink>
          <RouterLink data-preload-route="search" to="/search" :class="{ 'is-active': activeSection === 'explore' }" @click="closeMenu"><span class="mobile-nav-label"><Compass :size="18" />探索</span><ChevronRight :size="17" aria-hidden="true" /></RouterLink>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/ai" @click="closeMenu"><span class="mobile-nav-label"><Bot :size="18" />AI 助手</span><ChevronRight :size="17" aria-hidden="true" /></a>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/stylus" @click="closeMenu"><span class="mobile-nav-label"><PenTool :size="18" />手写笔模式</span><ChevronRight :size="17" aria-hidden="true" /></a>
          <RouterLink to="/jianguoyun" :class="{ 'is-active': activeSection === 'jianguoyun' }" @click="closeMenu"><span class="mobile-nav-label"><Cloud :size="18" />坚果云认证</span><ChevronRight :size="17" aria-hidden="true" /></RouterLink>
          <RouterLink to="/database-backup" :class="{ 'is-active': activeSection === 'database-backup' }" @click="closeMenu"><span class="mobile-nav-label"><Database :size="18" />数据库备份</span><ChevronRight :size="17" aria-hidden="true" /></RouterLink>
          <RouterLink to="/study-profiles" :class="{ 'is-active': activeSection === 'study-profiles' }" @click="closeMenu"><span class="mobile-nav-label"><SlidersHorizontal :size="18" />学习画像</span><ChevronRight :size="17" aria-hidden="true" /></RouterLink>
          <RouterLink to="/api-key" :class="{ 'is-active': activeSection === 'settings' }" @click="closeMenu"><span class="mobile-nav-label"><KeyRound :size="18" />访问密钥设置</span><ChevronRight :size="17" aria-hidden="true" /></RouterLink>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/backend" @click="closeMenu">服务器设置<span aria-hidden="true">→</span></a>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/proxy" @click="closeMenu">代理设置<span aria-hidden="true">→</span></a>
          <a v-if="isNativeAndroid" href="knowledgeinterview://settings/update" @click="closeMenu">检查更新<span aria-hidden="true">→</span></a>
        </nav>
      </Transition>
    </header>
    <Transition name="mobile-backdrop-transition">
      <button v-if="menuOpen" type="button" class="mobile-nav-backdrop" tabindex="-1" aria-label="关闭导航菜单" @click="closeMenu"></button>
    </Transition>
    <Transition name="refresh-toast">
      <div v-if="refreshErrorMessage" class="page-refresh-toast" role="status">{{ refreshErrorMessage }}</div>
    </Transition>
    <main id="main-content" class="site-main" tabindex="-1">
      <RouterView v-if="isNativeAndroid" v-slot="{ Component, route: currentRoute }">
        <Transition :name="routeTransitionName" mode="out-in">
          <KeepAlive>
            <component :is="Component" :key="currentRoute.fullPath" />
          </KeepAlive>
        </Transition>
      </RouterView>
      <RouterView v-else />
    </main>
  </div>
</template>

<style scoped>
.search-page-actions { margin-left: auto; }
.page-refresh-toast { position: fixed; top: calc(var(--header-height) + 12px); left: 50%; transform: translateX(-50%); z-index: 1100; padding: 8px 16px; border: 1px solid #fecaca; border-radius: 10px; background: #fef2f2; color: #b91c1c; font-size: 13px; font-weight: 600; box-shadow: 0 8px 24px rgba(15, 23, 42, .12); pointer-events: none; white-space: nowrap; }
.refresh-toast-enter-active, .refresh-toast-leave-active { transition: opacity .18s ease, transform .18s ease; }
.refresh-toast-enter-from, .refresh-toast-leave-to { opacity: 0; transform: translate(-50%, -6px); }
</style>
