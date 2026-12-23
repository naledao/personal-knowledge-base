<script setup lang="ts">
import { LoaderCircle, Save } from '@lucide/vue'
import type { QuizScopeSource } from '../../api/studyProfiles'
import HelpButton from '../HelpButton.vue'
const profileCode = defineModel<string>('profileCode', { required: true })
const name = defineModel<string>('name', { required: true })
const isDefault = defineModel<boolean>('isDefault', { required: true })
const scopeSource = defineModel<QuizScopeSource>('scopeSource', { required: true })
const topicsText = defineModel<string>('topicsText', { required: true })
const techStackRule = defineModel<string>('techStackRule', { required: true })
const explainStyleRule = defineModel<string>('explainStyleRule', { required: true })
const quizPhrasingPreference = defineModel<string>('quizPhrasingPreference', { required: true })
const postQuizAction = defineModel<string>('postQuizAction', { required: true })
defineProps<{ isCreating: boolean; saving: boolean; parsedTopics: string[]; scopeOptions: { value: QuizScopeSource; label: string }[] }>()
const emit = defineEmits<{ save: []; help: [key: 'profileCode' | 'scopeSource' | 'topics' | 'techStackRule' | 'explainStyleRule' | 'quizPhrasingPreference' | 'postQuizAction'] }>()
const openHelp = (key: 'profileCode' | 'scopeSource' | 'topics' | 'techStackRule' | 'explainStyleRule' | 'quizPhrasingPreference' | 'postQuizAction') => emit('help', key)
</script>
<template>
<form class="profile-editor" @submit.prevent="emit('save')">
<h2 class="panel-title">配置</h2>
          <div class="editor-grid">
            <div class="field">
              <div class="label-with-help">
                <label for="profile-code-input">画像标识</label>
                <HelpButton size="sm" label="查看画像标识说明" @click="openHelp('profileCode')" />
              </div>
              <input
                id="profile-code-input"
                v-model="profileCode"
                type="text"
                :disabled="!isCreating"
                placeholder="例如 ai-agent"
                autocomplete="off"
                required
              />
            </div>

            <div class="field">
              <label for="profile-name-input">画像名称</label>
              <input
                id="profile-name-input"
                v-model="name"
                type="text"
                placeholder="例如 AI Agent 专项"
                autocomplete="off"
                required
              />
            </div>
          </div>

          <div class="field">
            <div class="label-with-help">
              <label for="scope-source-select">出题范围来源</label>
              <HelpButton size="sm" label="查看出题范围来源说明" @click="openHelp('scopeSource')" />
            </div>
            <select id="scope-source-select" v-model="scopeSource">
              <option v-for="opt in scopeOptions" :key="opt.value" :value="opt.value">
                {{ opt.label }}
              </option>
            </select>
          </div>

          <div v-show="scopeSource === 'profile'" class="field">
            <div class="label-with-help">
              <label for="topics-textarea">自定义出题大纲（{{ parsedTopics.length }} 项）</label>
              <HelpButton size="sm" label="查看自定义出题大纲说明" @click="openHelp('topics')" />
            </div>
            <textarea
              id="topics-textarea"
              v-model="topicsText"
              rows="5"
              placeholder="每行一个方向，例如：Redis"
            />
          </div>

          <div class="field">
            <div class="label-with-help">
              <label for="tech-stack-input">默认技术栈偏好</label>
              <HelpButton size="sm" label="查看默认技术栈偏好说明" @click="openHelp('techStackRule')" />
            </div>
            <textarea
              id="tech-stack-input"
              v-model="techStackRule"
              rows="2"
              placeholder="例如：后端默认 Java 生态，前端默认 Vue 生态"
            />
          </div>

          <div class="field">
            <div class="label-with-help">
              <label for="explain-style-input">额外讲解风格补充</label>
              <HelpButton size="sm" label="查看额外讲解风格说明" @click="openHelp('explainStyleRule')" />
            </div>
            <textarea
              id="explain-style-input"
              v-model="explainStyleRule"
              rows="2"
              placeholder="可选"
            />
          </div>

          <div class="field">
            <div class="label-with-help">
              <label for="quiz-phrasing-textarea">出题表述偏好</label>
              <HelpButton size="sm" label="查看出题表述偏好说明" @click="openHelp('quizPhrasingPreference')" />
            </div>
            <textarea id="quiz-phrasing-textarea" v-model="quizPhrasingPreference" rows="3" maxlength="4000" />
          </div>
          <div class="field">
            <div class="label-with-help">
              <label for="post-quiz-action-textarea">出题后动作</label>
              <HelpButton size="sm" label="查看出题后动作说明" @click="openHelp('postQuizAction')" />
            </div>
            <textarea id="post-quiz-action-textarea" v-model="postQuizAction" rows="3" maxlength="4000" />
          </div>

          <div class="editor-footer">
            <label class="checkbox-row">
              <input v-model="isDefault" type="checkbox" />
              <span>设为默认激活画像</span>
            </label>
            <button type="submit" class="primary-btn" :disabled="saving">
              <LoaderCircle v-if="saving" :size="15" class="is-spin" />
              <Save v-else :size="15" />
              <span>{{ isCreating ? '创建画像' : '保存修改' }}</span>
            </button>
          </div>
        </form>
</template>
