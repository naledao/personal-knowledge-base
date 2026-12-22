<script setup lang="ts">
import { computed } from 'vue'
import { Star, Trash2 } from '@lucide/vue'
import type { StudyProfileDetail } from '../../api/studyProfiles'
const props = defineProps<{ profiles: StudyProfileDetail[]; selectedCode: string; isCreating: boolean; actingCode: string | null }>()
const selectedProfile = computed(() => props.profiles.find(item => item.profileCode === props.selectedCode))
const emit = defineEmits<{ select: [profile: StudyProfileDetail]; setDefault: [code: string]; remove: [profile: StudyProfileDetail] }>()
</script>
<template>
  <div class="profile-switch">
    <div class="profile-list" aria-label="学习画像列表">
      <button v-for="item in profiles" :key="item.profileCode" type="button" class="profile-item" :class="{ 'is-active': !isCreating && selectedCode === item.profileCode }" :aria-pressed="!isCreating && selectedCode === item.profileCode" :title="item.profileCode" @click="emit('select', item)">
        <strong class="profile-name">{{ item.name }}</strong>
        <span v-if="item.isDefault" class="default-pill">默认</span>
      </button>
      <span v-if="isCreating" class="profile-item is-active is-readonly">新建画像</span>
    </div>
    <div v-if="!isCreating && selectedProfile" class="profile-item-actions">
      <button v-if="!selectedProfile.isDefault" type="button" class="mini-btn" :disabled="actingCode !== null" @click="emit('setDefault', selectedProfile.profileCode)"><Star :size="14" />设为默认</button>
      <button type="button" class="mini-btn is-danger" :disabled="profiles.length <= 1 || actingCode !== null" @click="emit('remove', selectedProfile)"><Trash2 :size="14" />删除</button>
    </div>
  </div>
</template>
