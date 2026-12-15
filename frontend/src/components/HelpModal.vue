<script setup lang="ts">
import { CircleHelp, X } from '@lucide/vue'
import { nextTick, onBeforeUnmount, ref, useId, useSlots, watch } from 'vue'

/**
 * 通用帮助说明弹窗。
 * 统一遮罩、标题栏、关闭按钮、Esc 关闭与焦点管理，正文和底部按钮通过插槽由使用方提供。
 */
const props = withDefaults(
  defineProps<{
    /** 是否展示弹窗 */
    open: boolean
    /** 弹窗标题 */
    title: string
    /** 关闭按钮的无障碍名称 */
    closeLabel?: string
  }>(),
  {
    closeLabel: '关闭说明',
  },
)

const emit = defineEmits<{
  /** 弹窗开关状态变化 */
  'update:open': [value: boolean]
}>()

const slots = useSlots()
const closeButtonRef = ref<HTMLButtonElement | null>(null)
/** 生成唯一标题 id，供 aria-labelledby 关联 */
const titleId = `help-modal-title-${useId()}`
/** 记录打开前的焦点元素，关闭后归还焦点 */
let previousActiveElement: HTMLElement | null = null

/** 关闭弹窗并通知父组件 */
function close() {
  emit('update:open', false)
}

/** 监听 Esc 键关闭弹窗 */
function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') {
    event.stopPropagation()
    close()
  }
}

/** 打开后聚焦弹窗内的关闭按钮，避免焦点停留在背景页面 */
async function focusDialog() {
  await nextTick()
  closeButtonRef.value?.focus()
}

watch(
  () => props.open,
  (open) => {
    if (open) {
      previousActiveElement = document.activeElement instanceof HTMLElement ? document.activeElement : null
      document.addEventListener('keydown', handleKeydown)
      void focusDialog()
    } else {
      document.removeEventListener('keydown', handleKeydown)
      previousActiveElement?.focus()
      previousActiveElement = null
    }
  },
)

onBeforeUnmount(() => {
  document.removeEventListener('keydown', handleKeydown)
})
</script><template>
  <Teleport to="body">
    <div
      v-if="open"
      class="help-modal-backdrop"
      role="dialog"
      aria-modal="true"
      :aria-labelledby="titleId"
      @click.self="close"
    >
      <div class="help-modal">
        <header class="help-modal-header">
          <div class="help-modal-title-wrap">
            <CircleHelp :size="18" class="help-modal-title-icon" />
            <h2 :id="titleId">{{ title }}</h2>
          </div>
          <button
            ref="closeButtonRef"
            type="button"
            class="help-modal-close"
            :aria-label="closeLabel"
            @click="close"
          >
            <X :size="18" />
          </button>
        </header>
        <div class="help-modal-body">
          <slot />
        </div>
        <footer v-if="slots.footer" class="help-modal-footer">
          <slot name="footer" />
        </footer>
      </div>
    </div>
  </Teleport>
</template>
<style scoped>
.help-modal-backdrop {
  position: fixed;
  inset: 0;
  z-index: 1200;
  background: rgba(15, 23, 42, 0.45);
  backdrop-filter: blur(2px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 16px;
}

.help-modal {
  width: 100%;
  max-width: 480px;
  max-height: min(86vh, 680px);
  background: #ffffff;
  border-radius: 16px;
  border: 1px solid #dbe5f3;
  box-shadow: 0 24px 56px rgba(15, 23, 42, 0.22);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.help-modal-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 16px 20px;
  border-bottom: 1px solid #e6edf7;
  background: #f8fafd;
}

.help-modal-title-wrap {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.help-modal-title-icon {
  color: #2563eb;
  flex-shrink: 0;
}

.help-modal-header h2 {
  margin: 0;
  font-size: 16px;
  color: #0f172a;
}

.help-modal-close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  width: 32px;
  height: 32px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: #64748b;
  cursor: pointer;
}

.help-modal-close:hover {
  background: #e2e8f0;
  color: #0f172a;
}

.help-modal-body {
  padding: 16px 20px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.help-modal-footer {
  display: flex;
  justify-content: flex-end;
  padding: 12px 20px;
  border-top: 1px solid #e6edf7;
  background: #f8fafd;
}
</style>