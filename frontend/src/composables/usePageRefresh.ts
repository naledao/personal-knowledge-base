import { onActivated, onDeactivated, onMounted, onUnmounted, shallowRef } from 'vue'

export type PageRefreshHandler = () => Promise<void>

const activeHandler = shallowRef<PageRefreshHandler | null>(null)

/** 供全局导航栏读取当前激活页面的静默刷新方法。 */
export function useActivePageRefresh() {
  return activeHandler
}

/**
 * 页面向全局导航栏登记静默刷新方法。
 * 兼容 KeepAlive 激活/停用生命周期，注销时仅清理自身登记。
 */
export function usePageRefresh(handler: PageRefreshHandler): void {
  const register = () => {
    activeHandler.value = handler
  }
  const unregister = () => {
    if (activeHandler.value === handler) {
      activeHandler.value = null
    }
  }

  onMounted(register)
  onActivated(register)
  onDeactivated(unregister)
  onUnmounted(unregister)
}