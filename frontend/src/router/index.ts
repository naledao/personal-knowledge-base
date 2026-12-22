import { ref } from 'vue'
import { createRouter, createWebHistory, loadRouteLocation, type RouteLocationRaw } from 'vue-router'

const isNativeAndroid = typeof navigator !== 'undefined' && navigator.userAgent.includes('KnowledgeInterviewAndroid/')
const scrollPositions = new Map<string, { left: number; top: number }>()
export const routeNavigationDirection = ref<'forward' | 'back'>('forward')
let lastHistoryPosition = typeof window !== 'undefined' ? Number(window.history.state?.position ?? 0) : 0

/**
 * PC 和移动端共用同一套路由，由页面组件负责响应式布局。
 * 详情页主路由采用 /entries/:id，同时保留 /questions/:id 自动重定向以兼容既有书签。
 */
const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  scrollBehavior: isNativeAndroid
    ? (to, _from, savedPosition) => scrollPositions.get(to.fullPath) ?? savedPosition ?? { left: 0, top: 0 }
    : undefined,
  routes: [
    { path: '/', name: 'home', component: () => import('../views/HomeView.vue'), meta: { title: '首页' } },
    { path: '/categories/:id', name: 'category-detail', component: () => import('../views/CategoryDetailView.vue'), meta: { title: '分类详情' } },
    { path: '/topics/:id', name: 'topic-detail', component: () => import('../views/TopicDetailView.vue'), meta: { title: '专题详情' } },
    { path: '/entries/:id', name: 'entry-detail', component: () => import('../views/QuestionDetailView.vue'), meta: { title: '条目详情' } },
    {
      path: '/questions/:id',
      name: 'question-detail',
      redirect: (to) => ({ name: 'entry-detail', params: { id: to.params.id }, query: to.query, hash: to.hash }),
    },
    { path: '/search', name: 'search', component: () => import('../views/SearchView.vue'), meta: { title: '搜索知识库' } },
    { path: '/api-key', name: 'api-key', component: () => import('../views/ApiKeyView.vue'), meta: { title: '访问密钥设置' } },
    { path: '/jianguoyun', name: 'jianguoyun-auth', component: () => import('../views/JianguoyunAuthView.vue'), meta: { title: '坚果云认证' } },
    { path: '/database-backup', name: 'database-backup', component: () => import('../views/DatabaseBackupView.vue'), meta: { title: '数据库备份' } },
    { path: '/study-profiles', name: 'study-profiles', component: () => import('../views/StudyProfilesView.vue'), meta: { title: '学习画像' } },
    { path: '/:pathMatch(.*)*', name: 'not-found', component: () => import('../views/NotFoundView.vue'), meta: { title: '页面不存在' } },
  ],
})

router.beforeEach((_to, from) => {
  const currentPos = typeof window !== 'undefined' ? Number(window.history.state?.position ?? lastHistoryPosition) : lastHistoryPosition
  routeNavigationDirection.value = currentPos < lastHistoryPosition ? 'back' : 'forward'
  if (isNativeAndroid && from.name != null) {
    scrollPositions.set(from.fullPath, { left: window.scrollX, top: window.scrollY })
  }
})

router.afterEach((to) => {
  if (typeof window !== 'undefined') {
    lastHistoryPosition = Number(window.history.state?.position ?? lastHistoryPosition)
  }
  document.title = `${String(to.meta.title ?? '个人知识库')} - 个人知识库`
})

// 使用命名路由定位组件，示例参数仅用于解析，不会触发页面接口。
const preloadTargets: RouteLocationRaw[] = [
  { name: 'search' },
  { name: 'entry-detail', params: { id: '1' } },
  { name: 'category-detail', params: { id: '1' } },
  { name: 'topic-detail', params: { id: '1' } },
  { name: 'home' },
  { name: 'api-key' },
  { name: 'study-profiles' },
  { name: 'jianguoyun-auth' },
  { name: 'database-backup' },
]
let routePreloadScheduled = false
const pendingPreloads = new Map<NonNullable<typeof router.currentRoute.value.name>, Promise<void>>()

function canPreload() {
  if (typeof window === 'undefined' || typeof document === 'undefined' || typeof navigator === 'undefined') return false
  const connection = (navigator as Navigator & { connection?: { saveData?: boolean; effectiveType?: string } }).connection
  return !connection?.saveData && !['slow-2g', '2g'].includes(connection?.effectiveType ?? '')
}

function resolvePreloadTarget(target: RouteLocationRaw) {
  if (!canPreload()) return
  try {
    const route = router.resolve(target)
    if (route.name == null || route.name === router.currentRoute.value.name || route.name === 'not-found') return
    if (route.matched.some(record => record.redirect)) return
    if (!route.matched.some(record => Object.values(record.components ?? {}).some(component => typeof component === 'function' && !('displayName' in component)))) return
    return route
  } catch {
    // 路由配置变化不应影响页面正常使用。
  }
}

// 空闲队列与用户交互共用同一份进行中任务，按路由名称去重。
export function preloadRoute(target: RouteLocationRaw): Promise<void> {
  const route = resolvePreloadTarget(target)
  if (!route || route.name == null) return Promise.resolve()
  const name = route.name
  const pending = pendingPreloads.get(name)
  if (pending) return pending
  const task = Promise.resolve().then(() => loadRouteLocation(route)).then(() => {}).catch(() => {
    // 预加载失败静默降级，允许后续正常导航或再次预加载。
  }).finally(() => pendingPreloads.delete(name))
  pendingPreloads.set(name, task)
  return task
}

// 捕获不冒泡的 pointerenter / focus，统一覆盖 RouterLink 和显式标记的按钮。
function preloadFromInteraction(event: Event) {
  if (!(event.target instanceof Element)) return
  const element = event.target.closest('a[href], [data-preload-route]')
  if (!element || (event.type === 'pointerenter' && element !== event.target)) return
  const name = element.getAttribute('data-preload-route')
  if (name) {
    const target = preloadTargets.find(item => typeof item === 'object' && 'name' in item && item.name === name)
    if (target) void preloadRoute(target)
    return
  }
  if (!(element instanceof HTMLAnchorElement) || element.hasAttribute('download') || (element.target && element.target !== '_self')) return
  let url: URL
  try {
    url = new URL(element.href, window.location.href)
  } catch {
    // 忽略正文中的畸形链接，避免交互预加载抛出异常。
    return
  }
  const base = router.options.history.base.replace(/\/$/, '')
  if (url.origin !== window.location.origin || (base && url.pathname !== base && !url.pathname.startsWith(`${base}/`))) return
  const path = url.pathname.slice(base.length) || '/'
  void preloadRoute(`${path}${url.search}${url.hash}`)
}

export function scheduleRoutePreload() {
  if (routePreloadScheduled || !canPreload()) return
  routePreloadScheduled = true
  document.addEventListener('pointerenter', preloadFromInteraction, true)
  document.addEventListener('focus', preloadFromInteraction, true)
  const queue = [...preloadTargets]

  function scheduleNext() {
    if (!canPreload()) return
    // 已加载或正在加载的页面直接跳过，不占用下一次空闲时段。
    while (queue.length) {
      const route = resolvePreloadTarget(queue[0]!)
      if (route && route.name != null && !pendingPreloads.has(route.name)) break
      queue.shift()
    }
    const target = queue.shift()
    if (!target) return
    const run = async () => {
      await preloadRoute(target)
      scheduleNext()
    }
    if (typeof window.requestIdleCallback === 'function') {
      window.requestIdleCallback(() => { void run() })
    } else {
      window.setTimeout(() => { void run() }, 300)
    }
  }

  // 首屏绘制后再启动串行空闲预加载，不挂载组件。
  window.requestAnimationFrame(() => window.requestAnimationFrame(scheduleNext))
}

export default router
