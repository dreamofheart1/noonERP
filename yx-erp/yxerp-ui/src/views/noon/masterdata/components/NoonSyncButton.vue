<template>
  <span>
  <el-select v-model="selectedSite" style="width: 90px; margin-right: 8px" :disabled="running"><el-option label="AE" value="AE" /><el-option label="SA" value="SA" /></el-select>
  <el-button type="warning" plain icon="RefreshRight" :loading="running" @click="start">从 Noon 同步</el-button>
  <el-dialog v-model="showProgress" title="商品同步进度" width="480px" :close-on-click-modal="false" :show-close="!running" append-to-body>
    <div v-if="phase === 'CONNECTING'">正在连接 Noon 并查找店铺…</div>
    <template v-else-if="phase === 'READING' || phase === 'SAVING'">
      <div>{{ phase === 'SAVING' ? '商品已读取，正在保存到系统…' : `正在读取商品：${read} / ${total} 条` }}</div>
      <el-progress :percentage="percentage" style="margin-top:16px" />
    </template>
    <div v-else-if="phase === 'DONE'">同步完成，共读取 {{ read }} 条商品。</div>
    <div v-else-if="phase === 'FAILED'">同步未完成，请查看页面提示后重试。</div>
    <div class="hint">进度只向本系统查询，不增加 Noon 请求频率。</div>
    <template #footer><el-button v-if="!running" @click="showProgress = false">关闭</el-button></template>
  </el-dialog>
  </span>
</template>
<script setup>
import { computed, getCurrentInstance, onBeforeUnmount, ref, watch } from 'vue'
import useSiteStore from '@/store/modules/site'
import { syncNoonSku, getNoonSkuSyncProgress } from '@/api/noon/masterdata/sku'
const emit = defineEmits(['completed'])
const { proxy } = getCurrentInstance()
const siteStore = useSiteStore()
const selectedSite = ref(['AE', 'SA'].includes(siteStore.siteCode) ? siteStore.siteCode : 'AE')
watch(() => siteStore.siteCode, site => { if (!running.value && ['AE', 'SA'].includes(site)) selectedSite.value = site })
const running = ref(false), showProgress = ref(false), phase = ref('CONNECTING'), read = ref(0), total = ref(0)
let timer = null
const percentage = computed(() => total.value ? Math.min(phase.value === 'SAVING' ? 99 : 95, Math.floor(read.value * 95 / total.value)) : 0)
function stopPolling() { if (timer) clearInterval(timer); timer = null }
async function poll() {
  try {
    const res = await getNoonSkuSyncProgress(); const p = res.data || {}
    if (!running.value || !p.running) return
    phase.value = p.phase; read.value = Number(p.read || 0); total.value = Number(p.total || 0)
  } catch { /* 同步请求的结果负责报告失败，进度查询不影响同步 */ }
}
async function start() {
  try { await proxy.$modal.confirm(`将同步 ${selectedSite.value} 站点的 Noon 商品及 Offer，是否继续？`) } catch { return }
  running.value = true; showProgress.value = true; phase.value = 'CONNECTING'; read.value = 0; total.value = 0
  timer = setInterval(poll, 1500)
  try {
    const res = await syncNoonSku(selectedSite.value); const r = res.data || {}
    read.value = Number(r.catalogSkus || 0); total.value = read.value; phase.value = 'DONE'
    proxy.$modal.msgSuccess(`同步完成：新增映射 ${r.mappingCreated || 0} 条，更新 ${r.mappingUpdated || 0} 条`)
    emit('completed')
  } catch { phase.value = 'FAILED' }
  finally { running.value = false; stopPolling() }
}
onBeforeUnmount(stopPolling)
</script>
<style scoped>.hint { color: #909399; font-size: 12px; margin-top: 18px; }</style>
