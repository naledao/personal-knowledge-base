import { ref, type Component } from 'vue'
import { Hash, Sparkles, TextSearch } from '@lucide/vue'
import type { SearchMode } from '../api/knowledge'

/**
 * 记住用户当前选择的搜索模式（状态 A），供顶部搜索框和搜索页共用。
 * 响应式变量保证两处即时同步，sessionStorage 保证刷新后仍可恢复。
 */
const STORAGE_KEY = 'search:mode'
const MODES: SearchMode[] = ['keyword', 'exact', 'smart']

function storage(): Storage | null {
  try {
    return window.sessionStorage
  } catch {
    return null
  }
}

function readStored(): SearchMode {
  try {
    const raw = storage()?.getItem(STORAGE_KEY)
    return MODES.includes(raw as SearchMode) ? (raw as SearchMode) : 'keyword'
  } catch {
    return 'keyword'
  }
}

/** 当前记住的搜索模式；默认关键词搜索。 */
export const rememberedSearchMode = ref<SearchMode>(readStored())

/** 记住搜索模式；关键词为默认值，直接清除存储即可。 */
export function rememberSearchMode(mode: SearchMode): void {
  rememberedSearchMode.value = mode
  try {
    if (mode === 'keyword') storage()?.removeItem(STORAGE_KEY)
    else storage()?.setItem(STORAGE_KEY, mode)
  } catch {
    // 存储不可用时忽略，刷新后回退到关键词搜索。
  }
}

/** 搜索模式下拉选项：label 用于弹层，short 用于收起时的触发按钮；三处搜索框共用。 */
export const SEARCH_MODE_OPTIONS: { value: SearchMode; label: string; short: string }[] = [
  { value: 'keyword', label: '关键词搜索', short: '关键词' },
  { value: 'smart', label: '智能搜索', short: '智能搜索' },
  { value: 'exact', label: '精确搜索（问题 ID）', short: '问题 ID' },
]

/** 搜索模式图标：首页 Hero 与顶部导航栏共用，保持首页与顶部导航栏搜索框模式图标一致。 */
export const SEARCH_MODE_ICONS: Record<SearchMode, Component> = {
  keyword: TextSearch,
  smart: Sparkles,
  exact: Hash,
}

/** 带图标的搜索模式选项：供首页与顶部导航栏使用；form 变体仍使用不带图标的 SEARCH_MODE_OPTIONS。 */
export const SEARCH_MODE_OPTIONS_WITH_ICONS = SEARCH_MODE_OPTIONS.map((option) => ({
  ...option,
  icon: SEARCH_MODE_ICONS[option.value],
}))
