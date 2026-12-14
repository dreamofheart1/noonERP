<template>
  <span>
  <el-select v-if="!scope" v-model="selectedSite" aria-label="同步站点" style="width: 136px; margin-right: 8px" :disabled="running">
    <el-option label="全部站点" value="ALL" />
    <el-option v-for="site in available" :key="site" :label="site" :value="site" />
  </el-select>
  <el-button type="warning" plain icon="RefreshRight" :loading="running" :disabled="!targets.length" @click="start">从 Noon 同步</el-button>
  <el-dialog v-model="showProgress" title="商品同步进度" width="480px" :close-on-click-modal="false" :show-close="!running" append-to-body>
    <div v-if="results.length">{{ results.join(' · ') }}</div>
    <div v-if="running">正在同步 {{ current }}</div>
    <div v-if="phase === 'CONNECTING'">正在连接 Noon 并查找店铺…</div>
    <template v-else-if="phase === 'READING' || phase === 'SAVING'">
      <div>{{ phase === 'SAVING' ? '商品已读取，正在保存到系统…' : `正在读取商品：${read} / ${total} 条` }}</div>
      <el-progress :percentage="percentage" style="margin-top:16px" />
    </template>
    <div v-else-if="phase === 'DONE'">已完成所选站点同步。</div>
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
const props = defineProps({ scope: String })
const selectedSite = ref(siteStore.siteCode)
watch(() => siteStore.siteCode, site => { selectedSite.value = site })
const available = computed(() => ['AE','SA'].filter(code => siteStore.siteOptions.some(s => s.value === code)))
const targets = computed(() => {
  const scope = props.scope || selectedSite.value
  return available.value.filter(site => scope === 'ALL' || site === scope)
})
const results = ref([])
const current = ref('')
const running = ref(false), showProgress = ref(false), phase = ref('CONNECTING'), read = ref(0), total = ref(0)
let timer = null
const percentage = computed(() => total.value ? Math.min(phase.value === 'SAVING' ? 99 : 95, Math.floor(read.value * 95 / total.value)) : 0)
function stopPolling() { if (timer) clearInterval(timer); timer = null }
async function poll() {
  try {
    const site = current.value
    const res = await getNoonSkuSyncProgress(); const p = res.data || {}
    if (site !== current.value || !running.value || !p.running) return
    phase.value = p.phase; read.value = Number(p.read || 0); total.value = Number(p.total || 0)
  } catch { /* 同步请求的结果负责报告失败，进度查询不影响同步 */ }
}
async function start() {
  const sites = [...targets.value]
  if (running.value || !sites.length) return
  try { await proxy.$modal.confirm(`将同步 ${sites.join('、')} 的 Noon 商品及 Offer，是否继续？`) } catch { return }
  running.value = true
  showProgress.value = true
  results.value = []
  let completed = 0
  for (const site of sites) {
    current.value = site
    phase.value = 'CONNECTING'
    read.value = total.value = 0
    timer = setInterval(poll, 1500)
    try {
      const { data } = await syncNoonSku(site)
      results.value.push(`${site} 已读取 ${data?.catalogSkus || 0} 条`)
      completed++
    } catch {
      results.value.push(`${site} 同步失败`)
    } finally {
      stopPolling()
    }
  }
  running.value = false
  phase.value = completed === sites.length ? 'DONE' : 'FAILED'
  if (completed) emit('completed')
}
onBeforeUnmount(stopPolling)
</script>
<style scoped>.hint { color: #909399; font-size: 12px; margin-top: 18px; }</style>
