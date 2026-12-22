<script setup lang="ts">
import { Star, Trash2 } from '@lucide/vue'
import type { StudyProfileDetail } from '../../api/studyProfiles'
defineProps<{ profiles: StudyProfileDetail[]; selectedCode: string; isCreating: boolean; actingCode: string | null }>()
const emit = defineEmits<{ select: [profile: StudyProfileDetail]; setDefault: [code: string]; remove: [profile: StudyProfileDetail] }>()
</script>
<template>
  <div class="profile-switch">
    <div class="profile-list" aria-label="学习画像列表">
      <button v-for="item in profiles" :key="item.profileCode" type="button" class="profile-item" :class="{ 'is-active': !isCreating && selectedCode === item.profileCode }" :aria-pressed="!isCreating && selectedCode === item.profileCode" :title="item.profileCode" @click="emit('select', item)">
        <strong class="profile-name">{{ item.name }}</strong>
        <span v-if="item.isDefault" class="default-pill">默认</span>
      </button>
      <span v-if="isCreating" class="profile-item is-active">新建画像</span>
    </div>
    <div v-if="!isCreating" class="profile-item-actions">
      <template v-for="item in profiles.filter(p => p.profileCode === selectedCode)" :key="item.profileCode">
        <button v-if="!item.isDefault" type="button" class="mini-btn" :disabled="actingCode !== null" @click="emit('setDefault', item.profileCode)"><Star :size="14" />设为默认</button>
        <button type="button" class="mini-btn is-danger" :disabled="profiles.length <= 1 || actingCode !== null" @click="emit('remove', item)"><Trash2 :size="14" />删除</button>
      </template>
    </div>
  </div>
</template>
