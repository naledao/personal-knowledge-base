<script setup lang="ts">
import { CircleHelp } from '@lucide/vue'
import { computed } from 'vue'

/**
 * 帮助说明触发按钮。
 * 统一问号图标按钮的尺寸、配色与无障碍属性，点击后由父组件打开对应的帮助弹窗。
 */
const props = withDefaults(
  defineProps<{
    /** 无障碍名称，同时作为默认悬浮提示 */
    label: string
    /** 悬浮提示文案，不传时沿用 label */
    title?: string
    /** 按钮尺寸：md 用于标题栏，sm 用于表单标签旁 */
    size?: 'sm' | 'md'
  }>(),
  {
    size: 'md',
  },
)

const emit = defineEmits<{
  /** 点击按钮时触发 */
  click: []
}>()

const buttonClass = computed(() => (props.size === 'sm' ? 'is-sm' : 'is-md'))
const iconSize = computed(() => (props.size === 'sm' ? 15 : 17))

/** 向父组件派发点击事件 */
function handleClick() {
  emit('click')
}
</script>

<template>
  <button
    type='button'
    class='help-btn'
    :class='buttonClass'
    :aria-label='label'
    :title='title ?? label'
    @click='handleClick'
  >
    <CircleHelp :size='iconSize' />
  </button>
</template>

<style scoped>
.help-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  padding: 0;
  border: 1px solid #dbe5f3;
  border-radius: 999px;
  background: #f8fafc;
  color: #64748b;
  cursor: pointer;
  transition: background 0.16s, color 0.16s, border-color 0.16s;
}

.help-btn.is-md {
  width: 28px;
  height: 28px;
}

.help-btn.is-sm {
  width: 24px;
  height: 24px;
}

.help-btn:hover {
  background: #eef4ff;
  border-color: #bfdbfe;
  color: #2563eb;
}
</style>