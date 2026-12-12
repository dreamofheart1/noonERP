<template>
  <el-select v-model="value" clearable :placeholder="placeholder" :disabled="!site" style="width:260px">
    <el-option v-for="run in runs" :key="run.id" :value="run.id" :label="run.captured_at + ' · #' + run.id" />
    <template #footer v-if="runs.length < total">
      <el-button link :loading="loading" @click="load">加载更早快照</el-button>
    </template>
  </el-select>
</template>
<script setup>
import { listFbnRuns } from '@/api/noon/sellerlab'
const props = defineProps({ site: String, placeholder: String })
const value = defineModel()
const runs = ref([]), total = ref(0), loading = ref(false)
let version = 0
async function load() {
  const token = ++version
  loading.value = true
  try {
    const { data } = await listFbnRuns({ siteCode: props.site, offset: runs.value.length, limit: 100 })
    if (token !== version) return
    runs.value.push(...data.rows)
    total.value = data.total
  } finally {
    if (token === version) loading.value = false
  }
}
watch(() => props.site, site => {
  version++
  runs.value = []
  total.value = 0
  value.value = null
  if (site) load()
}, { immediate: true })
</script>
