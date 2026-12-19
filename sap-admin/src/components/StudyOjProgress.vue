<template>
  <section v-if="progress.data || progress.error" class="oj-progress">
    <div class="oj-progress__heading">
      <h4>OJ 练习进度 · 第 {{ week }} 周</h4>
      <strong v-if="progress.data?.available">{{ progress.data.setName }}</strong>
      <el-button text type="primary" size="small" @click="refresh">刷新进度</el-button>
    </div>
    <p v-if="progress.error" role="alert">进度加载失败，请刷新重试。</p>
    <p v-else-if="!progress.data.available" role="status">题单暂不可用，请检查作业排期。</p>
    <template v-else>
      <el-table :data="progress.data.members" stripe size="small" max-height="320" empty-text="本周暂无成员">
        <el-table-column prop="userName" label="姓名" min-width="100" />
        <el-table-column label="已通过 / 有效题数" width="140">
          <template #default="{ row }">
            <strong :class="{ complete: row.solved === progress.data.total }">{{ row.solved }} / {{ progress.data.total }}</strong>
          </template>
        </el-table-column>
        <el-table-column prop="submissions" label="正式提交次数" width="120" />
        <el-table-column label="常见未通过类型" min-width="210">
          <template #default="{ row }">{{ formatOjFailures(row.errors) }}</template>
        </el-table-column>
      </el-table>
      <p>统计该题单已有的正式提交，含重判结果。重复通过同一题只计一题，人工评分独立保存。</p>
    </template>
  </section>
</template>

<script setup>
import { ref, watch } from 'vue'
import request from '../utils/request'
import { createStudyProgressLoader, formatOjFailures } from '../../../shared/studyOj.mjs'

const props = defineProps({ activityId: { type: Number, required: true }, week: { type: Number, required: true } })
const progress = ref({})
const load = createStudyProgressLoader(request, state => { progress.value = state })
const refresh = () => load(props.activityId, props.week)
watch(() => [props.activityId, props.week], refresh, { immediate: true })
</script>

<style scoped>
.oj-progress { margin: 16px 0; }
.oj-progress__heading { display: flex; align-items: center; flex-wrap: wrap; gap: 8px 16px; margin-bottom: 8px; }
.oj-progress__heading h4 { margin: 0; font-size: 15px; }
.oj-progress__heading strong { font-size: 14px; color: var(--zen-accent); overflow-wrap: anywhere; }
.oj-progress__heading button { margin-left: auto; }
.oj-progress p { margin: 8px 0; color: var(--zen-text-muted); font-size: 13px; }
.complete { color: var(--zen-success); }
</style>
