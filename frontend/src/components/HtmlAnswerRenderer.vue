<script setup lang="ts">
import { entryStemOffset } from '../utils/entryStem'
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'

export interface TocHeading {
  id: string
  text: string
  level: number
}

/**
 * 将 Agent 生成的 HTML/CSS/JS 放在独立的不透明源 iframe 内运行。
 * 不使用 allow-same-origin，隔离主页面 Cookie、localStorage 和 API Key。
 * CSP 禁止外部资源和网络连接，仅允许内联脚本与样式。
 */
const props = withDefaults(defineProps<{ source: string; frameTitle?: string; enableToc?: boolean }>(), {
  frameTitle: '交互式知识内容',
  enableToc: true,
})
const emit = defineEmits<{ headings: [items: TocHeading[]]; layout: [] }>()
const iframeRef = ref<HTMLIFrameElement | null>(null)
const frameHeight = ref(1)
const MESSAGE_TYPE = 'knowledge-answer-frame-resize'
const SCROLL_REQ_TYPE = 'knowledge-answer-frame-scroll-req'
const SCROLL_RES_TYPE = 'knowledge-answer-frame-scroll-res'
const TOPS_REQ_TYPE = 'knowledge-answer-frame-tops-req'
const TOPS_RES_TYPE = 'knowledge-answer-frame-tops-res'
const MIN_HEIGHT = 1
const MAX_HEIGHT = 100000

function escapeAttribute(value: string): string {
  return value.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
}

const parsedDoc = computed(() => {
  const parsed = new DOMParser().parseFromString(props.source, 'text/html')
  // 知识内容不允许通过 meta refresh、base 标签改变隔离页的导航与资源解析方式。
  parsed.querySelectorAll('base, meta[http-equiv="refresh"]').forEach((node) => node.remove())

  // 外部网页通过独立窗口打开，不替换当前知识正文。
  parsed.querySelectorAll('a[href], area[href]').forEach((link) => {
    const href = link.getAttribute('href')?.trim() ?? ''
    if (/^(https?:\/\/|\/\/)/i.test(href)) {
      link.setAttribute('target', '_blank')
      link.setAttribute('rel', 'noopener noreferrer')
    }
  })

  const headings: TocHeading[] = []
  let seq = 0
  if (props.enableToc) parsed.body.querySelectorAll('h1, h2, h3').forEach((el) => {
    const text = (el.textContent || '').replace(/\s+/g, ' ').trim()
    if (!text) return
    const id = `toc-h-${++seq}`
    el.setAttribute('data-toc-id', id)
    const level = Number(el.tagName.slice(1)) || 2
    headings.push({ id, text, level })
  })

  const bodyAttributes = Array.from(parsed.body.attributes)
    .filter((attribute) => ['id', 'class', 'style', 'dir'].includes(attribute.name))
    .map((attribute) => ` ${attribute.name}="${escapeAttribute(attribute.value)}"`)
    .join('')
  const lang = escapeAttribute(parsed.documentElement.getAttribute('lang') || 'zh-CN')
  const csp = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; font-src data:; media-src data:; connect-src 'none'; form-action 'none'; base-uri 'none'"
  const bridgeScript = `<script>(function(){var raf=0;function send(){if(raf)return;raf=setTimeout(function(){raf=0;var body=document.body;var rect=body.getBoundingClientRect(),range=document.createRange();range.selectNodeContents(body);var contentRect=range.getBoundingClientRect();var height=Math.ceil(Math.max(body.offsetHeight,rect.bottom,contentRect.bottom,body.scrollHeight>window.innerHeight?body.scrollHeight:0)+Math.max(0,parseFloat(getComputedStyle(body).marginBottom)||0));parent.postMessage({type:'${MESSAGE_TYPE}',height:height},'*')},16)}window.addEventListener('message',function(e){if(e.data&&e.data.type==='${TOPS_REQ_TYPE}'){var tops={};document.querySelectorAll('[data-toc-id]').forEach(function(n){tops[n.getAttribute('data-toc-id')]=Math.round(n.getBoundingClientRect().top+(window.pageYOffset||0))});parent.postMessage({type:'${TOPS_RES_TYPE}',tops:tops},'*');return}if(!e.data||e.data.type!=='${SCROLL_REQ_TYPE}')return;var target=document.querySelector('[data-toc-id="'+String(e.data.id).replace(/[^a-zA-Z0-9_-]/g,'')+'"]');if(target){var top=Math.round(target.getBoundingClientRect().top);parent.postMessage({type:'${SCROLL_RES_TYPE}',top:top},'*')}});function init(){send();if('ResizeObserver' in window){var observer=new ResizeObserver(send);observer.observe(document.body);observer.observe(document.documentElement)}if('MutationObserver' in window){new MutationObserver(send).observe(document.body,{subtree:true,childList:true,attributes:true,characterData:true})}window.addEventListener('load',send);window.addEventListener('resize',send);if(document.fonts){document.fonts.ready.then(send)}setTimeout(send,100)}if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',init,{once:true})}else{init()}})();<\/script>`
  const html = `<!doctype html><html lang="${lang}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta http-equiv="Content-Security-Policy" content="${csp}"><style>*,*::before,*::after{box-sizing:border-box}html{overflow-x:hidden}body{margin:0;padding:0;min-width:0;overflow-wrap:anywhere;font-family:system-ui,-apple-system,'Segoe UI',sans-serif;line-height:1.7;color:#1e293b}img,video,svg,canvas{max-width:100%}pre{max-width:100%;overflow:auto}</style>${bridgeScript}${parsed.head.innerHTML}<style>html,body{overflow:hidden!important}</style></head><body${bodyAttributes}>${parsed.body.innerHTML}</body></html>`
  return { html, headings }
})

const srcdoc = computed(() => parsedDoc.value.html)

watch(() => parsedDoc.value.headings, (items) => {
  emit('headings', items)
}, { immediate: true })

let headingTops: Record<string, number> = {}
let topsTimer: number | null = null

function requestTops() {
  iframeRef.value?.contentWindow?.postMessage({ type: TOPS_REQ_TYPE }, '*')
}

function scheduleTops() {
  if (topsTimer !== null) window.clearTimeout(topsTimer)
  topsTimer = window.setTimeout(() => {
    topsTimer = null
    requestTops()
  }, 120)
}

/** 返回各标题相对页面顶部的绝对位置，供宿主页面做滚动高亮。 */
function getHeadingPositions(): { id: string; top: number }[] {
  const frame = iframeRef.value
  if (!frame) return []
  const frameTop = frame.getBoundingClientRect().top + window.scrollY
  return Object.entries(headingTops).map(([id, top]) => ({ id, top: frameTop + top }))
}

function scrollToHeading(id: string) {
  iframeRef.value?.contentWindow?.postMessage({ type: SCROLL_REQ_TYPE, id }, '*')
}

defineExpose({ scrollToHeading, getHeadingPositions })

function handleMessage(event: MessageEvent) {
  if (!iframeRef.value || event.source !== iframeRef.value.contentWindow || event.origin !== 'null') return
  const data = event.data
  if (!data) return
  if (data.type === MESSAGE_TYPE && typeof data.height === 'number' && Number.isFinite(data.height)) {
    frameHeight.value = Math.max(MIN_HEIGHT, Math.min(MAX_HEIGHT, Math.ceil(data.height)))
    if (props.enableToc) scheduleTops()
  } else if (data.type === TOPS_RES_TYPE && data.tops && typeof data.tops === 'object') {
    if (!props.enableToc) return
    const next: Record<string, number> = {}
    for (const [key, value] of Object.entries(data.tops as Record<string, unknown>)) {
      if (typeof value === 'number' && Number.isFinite(value)) next[key] = value
    }
    headingTops = next
    emit('layout')
  } else if (data.type === SCROLL_RES_TYPE && typeof data.top === 'number' && Number.isFinite(data.top)) {
    if (!props.enableToc) return
    const frameTop = iframeRef.value.getBoundingClientRect().top + window.scrollY
    const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    window.scrollTo({ top: Math.max(0, frameTop + data.top - 84 - entryStemOffset()), behavior: reduceMotion ? 'auto' : 'smooth' })
  }
}

watch(() => props.source, () => {
  frameHeight.value = 1
  headingTops = {}
})
onMounted(() => window.addEventListener('message', handleMessage))
onUnmounted(() => {
  window.removeEventListener('message', handleMessage)
  if (topsTimer !== null) window.clearTimeout(topsTimer)
})
</script>

<template>
  <div class="html-answer-renderer">
    <iframe
      ref="iframeRef"
      class="answer-frame"
      :srcdoc="srcdoc"
      :style="{ height: `${frameHeight}px` }"
      sandbox="allow-scripts allow-popups allow-popups-to-escape-sandbox"
      scrolling="no"
      referrerpolicy="no-referrer"
      :title="frameTitle"
    ></iframe>
  </div>
</template>

<style scoped>
.html-answer-renderer { width: 100%; min-width: 0; }
.answer-frame { display: block; width: 100%; min-width: 0; border: 0; padding: 0; background: transparent; overflow: hidden; }
</style>
