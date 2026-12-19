<template>
  <section class="card mb-4" aria-label="成员 OJ 练习进度">
    <div class="progress-heading">
      <h3 class="t-heading">OJ 练习进度</h3>
      <div class="progress-actions">
        <select v-model.number="week" aria-label="查看周期" class="select">
          <option v-for="n in activity.currentWeek" :key="n" :value="n">第 {{ n }} 周</option>
        </select>
        <button class="btn btn--secondary btn--sm btn--pill" @click="refresh" :disabled="progress.loading">刷新进度</button>
      </div>
    </div>
    <p v-if="progress.loading" class="t-caption" role="status">正在加载成员进度…</p>
    <p v-else-if="progress.error" class="error-text" role="alert">进度加载失败，请刷新重试。</p>
    <p v-else-if="!progress.data" class="t-caption">本周暂无已发布的练习题单</p>
    <p v-else-if="!progress.data.available" class="t-caption" role="status">题单暂不可用，请联系管理员。</p>
    <template v-else>
      <h4 class="progress-name">{{ progress.data.setName }}</h4>
      <p class="t-caption mb-3">统计成员在该题单的正式提交，重复通过同一题只计一题。人工评分单独保存。</p>
      <div v-if="progress.data.members.length" class="table-wrap">
        <table class="table">
          <thead><tr><th>姓名</th><th>已通过 / 有效题数</th><th>正式提交次数</th><th>常见未通过类型</th></tr></thead>
          <tbody>
            <tr v-for="member in progress.data.members" :key="member.userId">
              <td data-label="姓名">{{ member.userName }}</td>
              <td data-label="已通过 / 有效题数">{{ member.solved }} / {{ progress.data.total }}</td>
              <td data-label="正式提交次数">{{ member.submissions }}</td>
              <td data-label="常见未通过类型">{{ formatOjFailures(member.errors) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="t-caption">本周暂无负责的成员</p>
    </template>
  </section>
</template>

<script setup>
import { ref, watch } from 'vue'
import request from '@/utils/request'
import { createStudyProgressLoader, formatOjFailures } from '../../../shared/studyOj.mjs'

const props = defineProps({ activity: { type: Object, required: true } })
const week = ref(props.activity.activeWeek || props.activity.currentWeek)
const progress = ref({})
const load = createStudyProgressLoader(request, state => { progress.value = state })
const refresh = () => load(props.activity.id, week.value)
watch(week, refresh, { immediate: true })
</script>

<style scoped>
.progress-heading, .progress-actions { display: flex; align-items: center; gap: .75rem; }
.progress-heading { justify-content: space-between; flex-wrap: wrap; margin-bottom: 1rem; }
.progress-actions .select { width: auto; }
.progress-name { margin-bottom: .35rem; overflow-wrap: anywhere; }
.table-wrap { max-height: 22rem; overflow: auto; }
.table th { white-space: nowrap; }
@media (max-width: 640px) {
  .table-wrap { border: 0; }
  .table, .table tbody, .table tr { display: block; min-width: 0; }
  .table thead { position: absolute; width: 1px; height: 1px; clip-path: inset(50%); overflow: hidden; }
  .table tr { padding: .5rem .75rem; background: var(--ink-50); border-radius: .75rem; }
  .table tr + tr { margin-top: .5rem; }
  .table td {
    display: grid;
    grid-template-columns: minmax(7rem, auto) minmax(0, 1fr);
    gap: .5rem;
    text-align: right;
    white-space: normal;
    overflow-wrap: anywhere;
    padding: .35rem 0;
    border: none;
  }
  .table td::before { content: attr(data-label); color: var(--ink-500); text-align: left; }
}
</style>
