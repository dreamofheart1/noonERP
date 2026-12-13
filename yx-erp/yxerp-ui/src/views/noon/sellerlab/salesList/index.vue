<template>
  <div class="app-container">
    <el-alert type="info" :closable="false" show-icon title="每条销售明细对应一件商品；部分历史时间可能需要核对。拉取数据不会自动更新库存。" />

    <div class="conditions"><div class="conditions-title">从 Noon 拉取</div>
      <el-form :inline="true">
        <el-form-item label="站点"><el-select v-model="syncSite" style="width:100px" :disabled="syncing"><el-option label="AE" value="AE" /><el-option label="SA" value="SA" /></el-select></el-form-item>
        <el-form-item label="开始日期"><el-date-picker v-model="syncDateRange[0]" :disabled="syncing" type="date" value-format="YYYY-MM-DD" placeholder="开始" /></el-form-item>
        <el-form-item label="结束日期"><el-date-picker v-model="syncDateRange[1]" :disabled="syncing" type="date" value-format="YYYY-MM-DD" placeholder="结束" /></el-form-item>
        <el-form-item label="拉取页数"><el-input-number v-model="maxPages" :disabled="syncing" :min="1" :max="100" style="width:110px" /></el-form-item>
        <el-form-item><el-button type="warning" icon="RefreshRight" :loading="syncing" @click="handleSync" v-hasPermi="['noon:masterdata:sku:save']">从 Noon 拉取</el-button></el-form-item>
      </el-form>
    </div>
    <el-alert v-if="syncMessage" :title="syncMessage" :type="syncFailed ? 'warning' : 'info'" :closable="false" show-icon style="margin-top:12px" />
    <div class="conditions"><div class="conditions-title">查询销售明细</div>
    <el-form :inline="true">
      <el-form-item label="站点">
        <el-select v-model="queryParams.siteCode" style="width:100px" @change="onSiteChange">
          <el-option label="AE" value="AE" />
          <el-option label="SA" value="SA" />
        </el-select>
      </el-form-item>
      <el-form-item label="Partner SKU"><el-input v-model="queryParams.partnerSku" clearable placeholder="输入商品编码" @keyup.enter="handleQuery" /></el-form-item>
      <el-form-item label="状态">
        <el-select v-model="queryParams.status" clearable placeholder="全部状态" style="width:160px">
          <el-option v-for="status in salesStatuses" :key="status" :label="status" :value="status" />
        </el-select>
      </el-form-item>
      <el-form-item label="开始日期"><el-date-picker v-model="dateRange[0]" type="date" value-format="YYYY-MM-DD" placeholder="开始" /></el-form-item>
      <el-form-item label="结束日期"><el-date-picker v-model="dateRange[1]" type="date" value-format="YYYY-MM-DD" placeholder="结束" /></el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">查询</el-button>
      </el-form-item>
    </el-form>
    </div>

    <el-table v-loading="loading" :data="rows" border>
      <el-table-column label="编号(item_nr)" prop="itemNr" width="200" show-overflow-tooltip />
      <el-table-column label="订单组（按后缀推断）" prop="orderGroupHint" width="180" show-overflow-tooltip />
      <el-table-column label="数量" prop="unitQty" width="70" align="center" />
      <el-table-column label="站点" prop="siteCode" width="70" align="center" />
      <el-table-column label="Partner SKU" prop="partnerSku" show-overflow-tooltip />
      <el-table-column label="状态" prop="status" width="110" align="center" />
      <el-table-column label="履约模式" prop="fulfillmentModel" width="130" show-overflow-tooltip />
      <el-table-column label="下单时间" prop="orderTs" width="170" />
      <el-table-column label="下单时间口径" width="150"><template #default="s">{{ { SAMPLE_UTC:'UTC样本换算', EXPLICIT:'带时区换算', UNKNOWN:'时区待核', INVALID:'时间无效' }[s.row.orderTimeBasis] || '旧记录待核' }}</template></el-table-column>
      <el-table-column label="发运时间（时区待核）" prop="shipmentTs" width="170" />
      <el-table-column label="送达时间" prop="deliveredTs" width="170" />
      <el-table-column label="送达时间口径" width="150"><template #default="s">{{ { SAMPLE_UTC:'UTC样本换算', EXPLICIT:'带时区换算', UNKNOWN:'时区待核', INVALID:'时间无效' }[s.row.deliveredTimeBasis] || '旧记录或未送达' }}</template></el-table-column>
      <el-table-column label="运单号" prop="awbNr" width="150" show-overflow-tooltip />
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit"
                @pagination="getList" />
  </div>
</template>

<script setup name="NoonSalesList">
import useSiteStore from '@/store/modules/site'
import { listSalesStatuses, listSalesItems, startSalesSync, salesSyncProgress } from '@/api/noon/sellerlab'
const { proxy } = getCurrentInstance()
const siteStore = useSiteStore()
const initialSite = ['AE', 'SA'].includes(siteStore.siteCode) ? siteStore.siteCode : 'AE'
const rows = ref([])
const total = ref(0)
const loading = ref(true)
const syncing = ref(false)
const syncMessage = ref('')
const syncFailed = ref(false)
let pollTimer = null
let pollVersion = 0
const dateRange = ref([])
const syncSite = ref(initialSite), syncDateRange = ref([])
const maxPages = ref(5)
const queryParams = ref({ pageNum: 1, limit: 50, siteCode: initialSite, partnerSku: '', status: '' })

const salesStatuses = ref([])
async function loadSalesStatuses() {
  const site = queryParams.value.siteCode
  const result = await listSalesStatuses(site)
  if (site === queryParams.value.siteCode) salesStatuses.value = result.data || []
}
function onSiteChange() {
  queryParams.value.status = ''
  salesStatuses.value = []
  loadSalesStatuses()
}
loadSalesStatuses()

let listVersion = 0
function getList() {
  const current = ++listVersion
  loading.value = true
  const { pageNum, ...rest } = queryParams.value
  const params = { ...rest, offset: (pageNum - 1) * queryParams.value.limit }
  if (dateRange.value && dateRange.value.length === 2) {
    params.fromDate = dateRange.value[0]
    params.toDate = dateRange.value[1]
  }
  listSalesItems(params).then(res => {
    if (current !== listVersion) return
    const p = res.data || {}
    rows.value = p.rows || []
    total.value = Number(p.total || 0)
    loading.value = false
  }).catch(() => { if (current === listVersion) loading.value = false })
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function schedulePoll(site, version) { clearTimeout(pollTimer); pollTimer=setTimeout(() => pollProgress(site,version), 2000) }
async function pollProgress(site,version) {
  try {
    const res=await salesSyncProgress(site)
    if(version!==pollVersion || site!==syncSite.value) return
    const state=res.data || {}
    syncFailed.value=state.stage === 'FAILED'
    if(state.stage === 'PULLING' || state.stage === 'PROCESSING') {
      syncing.value=true; syncMessage.value=state.message || '正在处理'; schedulePoll(site,version)
    } else {
      const wasRunning=syncing.value; syncing.value=false
      if(state.stage === 'DONE') {
        syncMessage.value=`拉取完成：获取 ${state.platformRows || 0} 条，保存 ${state.writtenRows || 0} 条；未处理库存${state.truncated ? '；已达页数上限，可能未拉全' : ''}`
        if(wasRunning && site===queryParams.value.siteCode) handleQuery()
      } else if(state.stage === 'FAILED') syncMessage.value=state.message || '处理失败，请重试'
      else syncMessage.value=''
    }
  } catch(e) { if(version===pollVersion && syncing.value) { syncMessage.value='暂时无法获取状态，正在重试'; schedulePoll(site,version) } }
}
function handleSync() {
  if (!syncDateRange.value?.[0] || !syncDateRange.value?.[1]) { proxy.$modal.msgWarning('请选择拉取日期区间'); return }
  proxy.$modal.confirm('将从 Noon 拉取销售明细，本次不会扣减库存。是否继续？').then(async()=>{
    const site=syncSite.value; syncing.value=true;syncFailed.value=false;syncMessage.value='正在启动同步';const version=++pollVersion
    try { await startSalesSync({siteCode:site,fromDate:syncDateRange.value[0],toDate:syncDateRange.value[1],maxPages:maxPages.value}); await pollProgress(site,version) }
    catch(e) { syncing.value=false;syncFailed.value=true;syncMessage.value='启动请求失败，请刷新查看同步状态后再重试' }
  }).catch(()=>{})
}
watch(syncSite, () => { clearTimeout(pollTimer); ++pollVersion;syncing.value=false;syncMessage.value='';pollProgress(syncSite.value,pollVersion) })
watch(() => siteStore.siteCode, (site) => {
  if (!['AE', 'SA'].includes(site)) return
  syncSite.value = site
  if (queryParams.value.siteCode !== site) {
    queryParams.value.siteCode = site
    queryParams.value.pageNum = 1
    onSiteChange()
    getList()
  }
})
onUnmounted(() => { ++pollVersion; clearTimeout(pollTimer) })
pollProgress(syncSite.value,pollVersion)

getList()
</script>
<style scoped>
.conditions { margin-top: 12px; padding: 12px 14px 0; border: 1px solid #e4e7ed; border-radius: 4px; }
.conditions-title { font-weight: 600; margin-bottom: 12px; }
</style>
