<template>
  <div class="oj-picker">
    <el-select :model-value="modelValue?.id" filterable remote
      :remote-method="search" :loading="loading" placeholder="搜索公开练习题单"
      no-data-text="没有符合条件的公开练习题单"
      @visible-change="visible => visible && search('')" @change="select">
      <el-option v-for="item in options" :key="item.id" :value="item.id" :label="item.name">
        {{ item.name }} · {{ item.total }} 题
      </el-option>
      <el-option v-if="keepLabel" v-show="false" :value="modelValue.id" :label="modelValue.name" />
    </el-select>
    <el-button v-if="modelValue" text type="danger" @click="emit('update:modelValue', null)">解绑题单</el-button>
  </div>
  <span v-if="modelValue?.unavailable" role="alert" class="oj-picker__error">原题单暂不可用，请更换或解绑。</span>
  <span v-if="error" role="alert" class="oj-picker__error">题单加载失败，请重新搜索。</span>
</template>

<script setup>
import { computed, ref } from 'vue'
import request from '../utils/request'

const props = defineProps({ modelValue: Object })
const emit = defineEmits(['update:modelValue'])
const loading = ref(false)
const error = ref(false)
const options = ref([])
// 编辑的题单可能不在最近的 50 条搜索结果中，仍需显示原来的名称。
const keepLabel = computed(() => props.modelValue?.id && !options.value.some(item => item.id === props.modelValue.id))
let searchId = 0
async function search(keyword) {
  const id = ++searchId
  loading.value = true
  error.value = false
  options.value = []
  try {
    const res = await request.get('/api/study/homework/oj-sets', { params: { keyword: keyword.trim() }, silent: true })
    if (id === searchId) options.value = res.data || []
  } catch {
    if (id === searchId) error.value = true
  } finally {
    if (id === searchId) loading.value = false
  }
}

function select(id) {
  const selected = options.value.find(item => item.id === id)
  if (selected) emit('update:modelValue', selected)
}
</script>

<style scoped>
.oj-picker { display: flex; gap: 8px; width: min(100%, 420px); }
.oj-picker__error { color: var(--el-color-danger); }
</style>
