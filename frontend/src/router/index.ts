import { ref } from 'vue'
import { createRouter, createWebHistory, loadRouteLocation } from 'vue-router'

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

// 首屏绘制后逐个预加载常用页面，仅加载组件模块，不挂载页面或请求业务数据。
export function scheduleRoutePreload() {
  const paths = ['/search', '/entries/1', '/categories/1', '/topics/1', '/', '/api-key', '/study-profiles', '/jianguoyun', '/database-backup']
  const connection = (navigator as Navigator & { connection?: { saveData?: boolean; effectiveType?: string } }).connection
  if (connection?.saveData || ['slow-2g', '2g'].includes(connection?.effectiveType ?? '')) return

  function scheduleNext() {
    if (!paths.length) return
    const run = async () => {
      const path = paths.shift()
      if (!path) return
      try {
        await loadRouteLocation(router.resolve(path))
      } catch {
        // 预加载失败不影响正常导航，实际访问时仍可重新加载。
      } finally {
        scheduleNext()
      }
    }
    if (typeof window.requestIdleCallback === 'function') {
      window.requestIdleCallback(() => { void run() })
    } else {
      window.setTimeout(() => { void run() }, 300)
    }
  }

  // 双帧等待，避免与初始路由的首次绘制争抢执行时间。
  requestAnimationFrame(() => requestAnimationFrame(scheduleNext))
}

export default router
