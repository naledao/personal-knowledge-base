<script setup lang="ts">
import { AlertCircle, CheckCircle2, ArrowUpDown, LoaderCircle, RefreshCw, RotateCcw } from '@lucide/vue'
import type { StudyScopeWeightItem, StudyScopeWeightSummary } from '../../api/studyProfiles'
import HelpButton from '../HelpButton.vue'
defineProps<{ weightSummary: StudyScopeWeightSummary | null; weightsLoading: boolean; weightsResetting: boolean; weightsError: string; weightsSuccess: string; filteredWeightItems: StudyScopeWeightItem[]; maxWeightProbability: number }>()
const weightKeyword = defineModel<string>('keyword', { required: true })
const weightSortOrder = defineModel<'asc' | 'desc'>('sortOrder', { required: true })
const emit = defineEmits<{ refresh: []; reset: []; help: [key: 'weights'] }>()
const openHelp = (key: 'weights') => emit('help', key)
function formatProbability(probability: number) { return `${(probability * 100).toFixed(2)}%` }
function formatDrawnTime(value: string | null) { return value ? value.replace('T', ' ').slice(5, 16) : '—' }
</script>
<template>
<section class="weight-card" aria-labelledby="weight-panel-title">
          <div class="weight-head">
            <div class="label-with-help">
              <h2 id="weight-panel-title">出题权重分布</h2>
              <HelpButton size="sm" label="查看出题权重说明" @click="openHelp('weights')" />
            </div>
            <div class="weight-actions">
              <button type="button" class="mini-btn" :disabled="weightsLoading || weightsResetting" @click="emit('refresh')">
                <RefreshCw :size="13" :class="{ 'is-spin': weightsLoading }" />
                <span>刷新</span>
              </button>
              <button
                type="button"
                class="mini-btn is-danger"
                :disabled="weightsLoading || weightsResetting || !weightSummary || weightSummary.totalCount === 0"
                @click="emit('reset')"
              >
                <LoaderCircle v-if="weightsResetting" :size="13" class="is-spin" />
                <RotateCcw v-else :size="13" />
                <span>重置权重</span>
              </button>
            </div>
          </div>

          <div v-if="weightsSuccess" class="banner is-success" role="status"><CheckCircle2 :size="15" />{{ weightsSuccess }}</div>
          <div v-if="weightsError" class="banner is-error" role="alert">
            <AlertCircle :size="15" />
            <span>{{ weightsError }}</span>
          </div>

          <div v-if="weightSummary" class="weight-stats">
            <span class="stat-pill">共 {{ weightSummary.totalCount }} 项</span>
            <span class="stat-pill">累计抽题 {{ weightSummary.totalDraws }} 次</span>
            <span v-if="weightSummary.totalCount > 0" class="stat-pill">权重 {{ weightSummary.minWeight }} ~ {{ weightSummary.maxWeight }}</span>
          </div>

          <div v-if="weightSummary && weightSummary.totalCount > 0" class="weight-toolbar">
            <input
              v-model="weightKeyword"
              type="search"
              class="weight-search"
              placeholder="筛选方向"
              aria-label="筛选出题方向"
            />
            <button
              type="button"
              class="mini-btn"
              @click="weightSortOrder = weightSortOrder === 'asc' ? 'desc' : 'asc'"
            >
              <ArrowUpDown :size="13" />
              <span>{{ weightSortOrder === 'asc' ? '低权重优先' : '高权重优先' }}</span>
            </button>
          </div>

          <div v-if="weightsLoading && !weightSummary" class="weight-empty">
            <LoaderCircle :size="16" class="is-spin" />
            <span>加载权重分布…</span>
          </div>
          <div v-else-if="!weightSummary || weightSummary.totalCount === 0" class="weight-empty">
            <span>当前范围暂无条目</span>
          </div>
          <div v-else-if="filteredWeightItems.length === 0" class="weight-empty">
            <span>无匹配方向</span>
          </div>
          <div v-else class="weight-table-wrap">
            <table class="weight-table">
              <thead>
                <tr>
                  <th>方向</th>
                  <th>权重</th>
                  <th>已抽</th>
                  <th>抽中概率</th>
                  <th>最近抽中</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in filteredWeightItems" :key="item.topicName">
                  <td class="col-topic">{{ item.topicName }}</td>
                  <td><span class="weight-badge">{{ item.weight }}</span></td>
                  <td>{{ item.drawCount }}</td>
                  <td class="col-prob">
                    <div class="prob-cell">
                      <span>{{ formatProbability(item.drawProbability) }}</span>
                      <span class="prob-bar">
                        <span
                          class="prob-fill"
                          :style="{ width: `${maxWeightProbability > 0 ? Math.max(4, (item.drawProbability / maxWeightProbability) * 100) : 0}%` }"
                        />
                      </span>
                    </div>
                  </td>
                  <td class="col-time">{{ formatDrawnTime(item.lastDrawnAt) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
</template>
