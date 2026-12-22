<script setup lang="ts">
import { AlertCircle, CheckCircle2, LoaderCircle, Save, Trash2 } from '@lucide/vue'
import HelpButton from '../HelpButton.vue'
defineProps<{ title: string; fieldId: string; loading: boolean; saving: boolean; saved: string; error: string; success: string; placeholder: string; primary?: boolean }>()
const draft = defineModel<string>({ required: true })
const emit = defineEmits<{ save: []; clear: []; help: [] }>()
</script>
<template>
  <form class="post-quiz-form" @submit.prevent="emit('save')">
    <header class="post-quiz-head">
      <div class="label-with-help"><label :for="fieldId" class="panel-title">{{ title }}</label><HelpButton size="sm" :label="`查看${title}说明`" @click="emit('help')" /></div>
      <span class="char-counter">{{ draft.length }} / 4000</span>
    </header>
    <div class="field"><textarea :id="fieldId" v-model="draft" rows="8" maxlength="4000" :disabled="loading || saving" :placeholder="placeholder" /></div>
    <div v-if="success" class="banner is-success" role="status"><CheckCircle2 :size="17" />{{ success }}</div>
    <div v-if="error" class="banner is-error" role="alert"><AlertCircle :size="17" />{{ error }}</div>
    <div class="post-quiz-footer">
      <button type="button" class="ghost-btn" :disabled="loading || saving || (!draft && !saved)" @click="emit('clear')"><Trash2 :size="14" />清空</button>
      <button type="submit" :class="primary ? 'primary-btn' : 'secondary-btn'" :disabled="loading || saving"><LoaderCircle v-if="saving" :size="15" class="is-spin" /><Save v-else :size="15" />保存设置</button>
    </div>
  </form>
</template>
