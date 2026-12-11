<template>
  <div class="app-container">
    <el-alert type="warning" :closable="false" show-icon>
      平台 ASN 可核对明细后绑定头程和系统 ASN；绑定不会自动封单、收货或改库存。
      平台接口按约 3 秒间隔读取，失败或截断不等同于完整数据。
      取消系统 ASN 草稿时会解除本地关联并释放占用，不会修改 Noon。
    </el-alert>

    <el-form :inline="true" style="margin-top:12px">
      <el-form-item label="站点">
        <el-select v-model="queryParams.siteCode" style="width:100px" @change="onSiteChange">
          <el-option label="AE" value="AE" />
          <el-option label="SA" value="SA" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态"><el-select v-model="queryParams.status" clearable placeholder="全部状态" style="width:160px"><el-option v-for="status in statuses" :key="status" :value="status" :label="statusLabel(status)" /></el-select></el-form-item>
      <el-form-item label="拉取页数"><el-input-number v-model="maxPages" :min="1" :max="100" style="width:110px" /></el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">查询</el-button>
        <el-button type="warning" icon="RefreshRight" :loading="syncing" @click="handleSync"
                   v-hasPermi="['noon:masterdata:sku:save']">从Noon拉取</el-button>
        <el-button icon="RefreshRight" :loading="batchFetching" :disabled="!selectedRows.length" @click="fetchSelected" v-hasPermi="['noon:inventory:asn:create']">批量获取明细</el-button>
      </el-form-item>
    </el-form>
    <el-alert v-if="batchMessage" :title="batchMessage" type="info" :closable="false" show-icon style="margin-bottom:12px" />

    <el-table v-loading="loading" :data="rows" border @selection-change="selectedRows = $event">
      <el-table-column type="selection" width="50" />
      <el-table-column label="平台ASN编号" prop="platformAsnNr" width="190" show-overflow-tooltip />
      <el-table-column label="ERP内部ASN" min-width="170" align="center">
        <template #default="s">{{ s.row.erpAsnNo || '未关联' }}</template>
      </el-table-column>
      <el-table-column label="关联头程" prop="firstLegNo" min-width="180" show-overflow-tooltip />
      <el-table-column label="站点" prop="siteCode" width="70" align="center" />
      <el-table-column label="状态" width="160" show-overflow-tooltip><template #default="s">{{ statusLabel(s.row.status) }}</template></el-table-column>
      <el-table-column label="商品明细" width="110" align="center"><template #default="s"><el-tag :type="s.row.detailsFetched ? 'success' : 'info'">{{ s.row.detailsFetched ? '已获取' : '未获取' }}</el-tag></template></el-table-column>
      <el-table-column label="目的仓" prop="dstWarehouseCode" width="150" show-overflow-tooltip />
      <el-table-column label="预期数" prop="expectedQty" align="center" />
      <el-table-column label="已收" prop="qtyReceived" align="center" />
      <el-table-column label="已上架" prop="qtyPutaway" align="center" />
      <el-table-column label="平台更新时间" prop="platformUpdatedAt" width="170" />
      <el-table-column label="操作" width="130" fixed="right"><template #default="s"><el-button link type="primary" @click="openDetail(s.row)">查看 / 关联</el-button></template></el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit"
                @pagination="getList" />
    <el-dialog title="平台 ASN 明细与关联" v-model="detailOpen" width="min(1500px, 95vw)" append-to-body>
      <div v-if="selected">站点：{{ selected.siteCode }}　平台 ASN：{{ selected.platformAsnNr }}　状态：{{ statusLabel(selected.status) }}</div>
      <div style="margin:12px 0"><el-button type="primary" plain :loading="fetching" v-hasPermi="['noon:inventory:asn:create']" @click="refreshDetail">从 Noon 获取最新明细</el-button><span class="text-muted" style="margin-left:10px">按约 3 秒间隔读取；只保存明细，不会自动入库。</span></div>
      <div v-if="!detail?.details?.declared" class="text-muted">尚未获取完整商品明细，请先点击上方按钮。</div>
      <template v-else>
        <el-alert v-if="detail.receiptReview" :type="detail.receiptReview.status === 'REVIEW' ? 'warning' : 'info'" :closable="false" show-icon style="margin:12px 0" :title="detail.receiptReview.status === 'REVIEW' ? '入仓数量待核对' : '入仓数量核对'" :description="detail.receiptReview.message" />
        <el-table :data="detailRows" border max-height="360">
          <el-table-column label="图片" width="80" align="center"><template #default="s"><el-image v-if="s.row.image" :src="s.row.image" :preview-src-list="[s.row.image]" preview-teleported fit="contain" style="width:52px;height:52px" /><span v-else class="text-muted">暂无</span></template></el-table-column>
          <el-table-column label="Partner SKU" prop="partnerSku" min-width="140" />
          <el-table-column label="Noon SKU" prop="sku" min-width="150" />
          <el-table-column label="商品" prop="title" min-width="180" show-overflow-tooltip />
          <el-table-column label="申报数量" prop="declared" width="100" />
          <el-table-column label="正常收货" width="100"><template #default="s">{{ s.row.received == null ? '未取得' : s.row.received }}</template></el-table-column>
          <el-table-column label="拒收数量" width="100"><template #default="s">{{ s.row.rejected == null ? '未取得' : s.row.rejected }}</template></el-table-column>
          <el-table-column label="拒收信息" prop="reasons" min-width="140" show-overflow-tooltip />
        </el-table>
        <p class="text-muted">明细获取时间：{{ detail.details.fetchedAt || '未知' }}。实收未取得不代表零；获取明细不会自动入库。</p>
        <div v-if="detail.binding">已关联头程 {{ detail.binding.shipment_no }}，系统 ASN {{ detail.binding.asn_no }}。
          <el-button v-if="detail.receiptReview?.status === 'REVIEW'" v-hasPermi="['noon:inventory:asn:receive']" type="warning" plain style="margin-left:12px" @click="loadReview">审核入库数量</el-button>
        </div>
        <div v-if="reviewItems.length" style="margin:12px 0">
          <el-alert title="请选择每个异常商品的入库依据，平台原始数量会保留" type="warning" :closable="false" show-icon />
          <el-form label-width="160px" style="margin-top:12px">
            <el-form-item v-for="item in reviewItems" :key="item.partnerSku" :label="item.partnerSku" required>
              <el-radio-group v-model="reviewChoices[item.partnerSku]">
                <el-radio value="PLATFORM" :disabled="item.received > item.declared">平台正常收货 {{ item.received }} 件</el-radio>
                <el-radio value="SHIPPED">系统送仓 {{ item.declared }} 件</el-radio>
              </el-radio-group>
              <span v-if="item.received > item.declared" class="text-muted">平台超收部分尚不能入账</span>
            </el-form-item>
            <el-form-item><el-button type="primary" :loading="reviewBusy" @click="approveReview">确认审核并入库</el-button></el-form-item>
          </el-form>
        </div>
        <el-form v-if="!detail.binding" label-width="120px" style="margin-top:16px" v-hasPermi="['noon:inventory:asn:create']">
          <el-form-item label="关联方式"><el-radio-group v-model="binding.mode" @change="onModeChange"><el-radio value="new">生成系统 ASN 草稿</el-radio><el-radio value="existing">关联已有系统 ASN</el-radio></el-radio-group></el-form-item>
          <el-form-item v-if="binding.mode==='existing'" label="系统 ASN" required><el-select v-model="binding.existingAsnId" filterable placeholder="选择本站未关联的系统 ASN" style="width:100%" @change="onExistingChange"><el-option v-for="a in candidates" :key="a.id" :disabled="!a.first_leg_id || a.first_leg_status!=='ARRIVED'" :label="candidateLabel(a)" :value="a.id" /></el-select><div class="text-muted">没有头程或头程尚未到海外的单据暂不可关联。</div></el-form-item>
          <el-form-item v-if="binding.mode==='existing'" label="关联头程"><span>{{ selectedCandidate?.shipment_no || '选择系统 ASN 后自动带出' }}</span></el-form-item>
          <el-form-item v-else label="已到海外头程" required><el-select v-model="binding.firstLegId" filterable placeholder="请选择头程单" style="width:100%" @change="bindingPreview=[]"><el-option v-for="f in legs" :key="f.id" :label="f.shipment_no" :value="f.id" /></el-select></el-form-item>
          <el-form-item v-if="binding.mode==='new'" label="系统 FBN 仓" required><el-select v-model="binding.warehouseCode" placeholder="请选择系统内目标仓" style="width:100%"><el-option v-for="w in warehouses" :key="w.warehouseCode" :label="w.warehouseName ? w.warehouseCode+' · '+w.warehouseName : w.warehouseCode" :value="w.warehouseCode" /></el-select></el-form-item>
          <el-form-item v-if="binding.mode==='new' && binding.firstLegId"><el-button :loading="previewBusy" @click="previewBinding">预览采购明细分配</el-button></el-form-item>
          <el-table v-if="binding.mode==='new' && bindingPreview.length" :data="bindingPreview" border size="small" style="margin-bottom:12px"><el-table-column label="采购单号" prop="orderNo" min-width="180" /><el-table-column label="Partner SKU" prop="partnerSku" min-width="120" /><el-table-column label="本次分配" prop="qty" width="100" /><el-table-column label="可安排" prop="available" width="100" /></el-table>
          <el-form-item><el-button type="primary" :loading="bindingBusy" :disabled="binding.mode==='new' && !bindingPreview.length" @click="submitBinding">确认关联</el-button></el-form-item>
        </el-form>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="NoonAsnList">
import { listPlatformAsn, listPlatformAsnStatuses, syncPlatformAsn, getPlatformAsnDetail, fetchPlatformAsnDetail, getPlatformAsnReceiptCandidates, approvePlatformAsnReceipt, listPlatformAsnSiteCandidates, previewPlatformAsnBinding, bindPlatformAsn } from '@/api/noon/sellerlab'
import { listFirstLeg } from '@/api/noon/logistics/firstLeg'
import { listWarehouse } from '@/api/noon/masterdata/warehouse'
import { useRoute } from 'vue-router'
const route=useRoute()
const { proxy } = getCurrentInstance()
const rows = ref([])
const total = ref(0)
const loading = ref(true)
const syncing = ref(false)
const selectedRows=ref([]), batchFetching=ref(false), batchMessage=ref('')
async function fetchSelected() {
 const selected=selectedRows.value.map(row=>({siteCode:row.siteCode,platformAsnNr:row.platformAsnNr}))
 if(!selected.length)return
 try { await proxy.$modal.confirm(`获取选中的 ${selected.length} 张 ASN 明细？已获取的会更新；不会入库。获取时请保持页面打开。`) } catch(e) { return }
 batchFetching.value=true;let done=0,failed=0
 try {
  for(const row of selected) {
   batchMessage.value=`正在获取 ${done+failed+1}/${selected.length}，成功 ${done}，失败 ${failed}；请保持页面打开`
   try { await fetchPlatformAsnDetail(row);done++ } catch(e) {failed++}
  }
  batchMessage.value=`获取结束：成功 ${done}，失败 ${failed}；未执行入库`
  getList()
 } finally {batchFetching.value=false}
}
const maxPages = ref(20)
const queryParams = ref({ pageNum: 1, limit: 50, siteCode: 'AE', status: '' })
const statuses=ref([])
const statusNames={ASN_STATUS_CANCELED:'已取消', ASN_STATUS_CANCELLED:'已取消', ASN_STATUS_EXPIRED:'已过期', ASN_STATUS_INBOUNDED:'已入仓'}
function statusLabel(status) { return !status ? '未知状态' : (statusNames[status] || `未知状态（${status}）`) }
async function loadStatuses() {
  const site=queryParams.value.siteCode
  const res=await listPlatformAsnStatuses(site)
  if (queryParams.value.siteCode===site) statuses.value=res.data || []
}
function onSiteChange() { queryParams.value.status=''; queryParams.value.pageNum=1; statuses.value=[]; loadStatuses(); getList() }
const selected=ref(null), detail=ref(null), detailOpen=ref(false), fetching=ref(false), bindingBusy=ref(false)
const legs=ref([]), candidates=ref([]), warehouses=ref([])
const reviewItems=ref([]), reviewChoices=ref({}), reviewBusy=ref(false)
const bindingPreview=ref([]), previewBusy=ref(false)
const binding=reactive({firstLegId:null,mode:'new',existingAsnId:null,warehouseCode:null})
const selectedCandidate=computed(() => candidates.value.find(a => a.id===binding.existingAsnId))
const detailRows=computed(() => {
  const data=detail.value?.details, groups=new Map()
  for (const row of data?.declared || []) {
    const partner=row.partner_sku || '', sku=row.sku || '', key=partner+'\u0000'+sku
    const v=groups.get(key) || {partnerSku:partner,sku,title:row.title || '',image:row.image_url || row.imageUrl || '',declared:0,received:data.received == null ? null : 0,rejected:data.received == null ? null : 0,reasons:''}
    if (!v.image) v.image=row.image_url || row.imageUrl || ''
    v.declared+=Number(row.qty || 0); groups.set(key,v)
  }
  for (const row of data?.received || []) {
    const partner=row.partner_sku || '', sku=row.sku || '', key=partner+'\u0000'+sku
    const v=groups.get(key) || {partnerSku:partner,sku,title:row.product_title || row.title || '',image:row.image_url || row.imageUrl || '',declared:0,received:0,rejected:0,reasons:''}
    if (!v.image) v.image=row.image_url || row.imageUrl || ''
    const reasons=Array.isArray(row.reject_reasons) ? row.reject_reasons.map(x => typeof x==='string' ? x : JSON.stringify(x)).join('；') : ''
    const rejected=Boolean(row.reject_reason_code || reasons)
    if (rejected) v.rejected=Number(v.rejected || 0)+Number(row.qty_received || 0)
    else v.received=Number(v.received || 0)+Number(row.qty_received || 0)
    v.reasons=[v.reasons,row.reject_reason_code || '',reasons].filter(Boolean).join('；'); groups.set(key,v)
  }
  return [...groups.values()]
})

function getList() {
  loading.value = true
  const { pageNum, ...rest } = queryParams.value
  listPlatformAsn({ ...rest, offset: (pageNum - 1) * queryParams.value.limit }).then(res => {
    const p = res.data || {}
    rows.value = p.rows || []
    total.value = Number(p.total || 0)
    loading.value = false
  }).catch(() => { loading.value = false })
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function handleSync() {
  proxy.$modal.confirm('将按约3秒间隔只读拉取平台 ASN 列表，不会修改平台数据或库存。是否继续？').then(() => {
    syncing.value = true
    syncPlatformAsn({ siteCode: queryParams.value.siteCode, maxPages: maxPages.value }).then(res => {
      syncing.value = false
      const r = res.data || {}
      const tail = r.truncated ? '（已达页数上限，可能只同步了部分，可增大拉取页数后继续）' : ''
      proxy.$modal.msgSuccess(`平台${r.platformRows || 0}条，写入${r.writtenRows || 0}条${tail}`)
      loadStatuses()
      handleQuery()
    }).catch(() => { syncing.value = false })
  }).catch(() => {})
}
async function openDetail(row) {
  selected.value=row; detail.value=null; detailOpen.value=true; bindingPreview.value=[]; candidates.value=[]; legs.value=[]; warehouses.value=[]; reviewItems.value=[]; reviewChoices.value={}
  Object.assign(binding,{firstLegId:null,mode:'new',existingAsnId:null,warehouseCode:null})
  const params={siteCode:row.siteCode,platformAsnNr:row.platformAsnNr}
  try {
    const res=await getPlatformAsnDetail(params); detail.value=res.data
    if (!row.status && detail.value?.status) row.status=detail.value.status
    const [heads,wh]=await Promise.all([
      (async () => { const all=[]; let total=0; do { const res=await listFirstLeg({siteCode:row.siteCode,status:'ARRIVED',offset:all.length,limit:200}); const batch=res.data?.rows || []; total=Number(res.data?.total || 0); all.push(...batch); if(!batch.length) break } while(all.length<total); return all })(),
      listWarehouse({siteCode:row.siteCode,status:'ACTIVE',offset:0,limit:200})
    ])
    legs.value=heads
    warehouses.value=(wh.data?.rows || []).filter(w=>w.status==='ACTIVE' && (w.isFbn===true || w.isFbn===1 || w.warehouseType==='FBN'))
    if (warehouses.value.length===1) binding.warehouseCode=warehouses.value[0].warehouseCode
  } catch(e) { proxy.$modal.msgWarning('读取平台快照或头程信息失败，请重试') }
}
async function refreshDetail() {
  if (!selected.value) return
  fetching.value=true; bindingPreview.value=[]
  try {
    const res=await fetchPlatformAsnDetail({siteCode:selected.value.siteCode,platformAsnNr:selected.value.platformAsnNr}); detail.value=res.data
    proxy.$modal.msgSuccess('平台明细已读取，未自动入库')
    getList()
  }
  finally { fetching.value=false }
}
async function loadReview() {
  if (!selected.value) return
  const params={siteCode:selected.value.siteCode,platformAsnNr:selected.value.platformAsnNr}
  const res=await getPlatformAsnReceiptCandidates(params)
  reviewItems.value=(res.data || []).filter(x=>x.review)
  reviewChoices.value={}
  if (!reviewItems.value.length) proxy.$modal.msgWarning('明细还不能用于审核，请重新获取并核对')
}
async function approveReview() {
  if (!selected.value || reviewItems.value.some(x=>!reviewChoices.value[x.partnerSku])) { proxy.$modal.msgWarning('请为每个异常商品选择入库依据'); return }
  await proxy.$modal.confirm('将按所选数量登记可售库存，并保留平台原始数据及审核记录。确认继续？')
  reviewBusy.value=true
  try {
    const params={siteCode:selected.value.siteCode,platformAsnNr:selected.value.platformAsnNr}
    await approvePlatformAsnReceipt({...params,decisions:reviewChoices.value})
    proxy.$modal.msgSuccess('已审核并入库'); reviewItems.value=[]; reviewChoices.value={}
    detail.value=(await getPlatformAsnDetail(params)).data; getList()
  } finally { reviewBusy.value=false }
}
async function onModeChange() {
  binding.firstLegId=null; binding.existingAsnId=null; bindingPreview.value=[]; candidates.value=[]
  if (binding.mode==='existing' && selected.value) {
    const target=selected.value
    const res=await listPlatformAsnSiteCandidates({siteCode:target.siteCode,platformAsnNr:target.platformAsnNr})
    if (binding.mode==='existing' && selected.value===target) candidates.value=res.data || []
  }
}
function onExistingChange() { binding.firstLegId=selectedCandidate.value?.first_leg_id || null }
function candidateLabel(a) { return `${a.manual_nr || '未填写入仓号'} · ${a.shipment_no || '未关联头程'} · ${a.qty} 件 · ${a.created_at || '创建时间未知'}${a.first_leg_id && a.first_leg_status!=='ARRIVED' ? '（尚未到海外）' : ''}` }
async function previewBinding() {
  bindingPreview.value=[]; previewBusy.value=true
  try { const res=await previewPlatformAsnBinding({siteCode:selected.value.siteCode,platformAsnNr:selected.value.platformAsnNr,firstLegId:binding.firstLegId}); bindingPreview.value=res.data || [] }
  finally { previewBusy.value=false }
}
async function submitBinding() {
  if (!binding.firstLegId) { proxy.$modal.msgWarning('请选择头程单'); return }
  if (binding.mode==='existing' && !binding.existingAsnId) { proxy.$modal.msgWarning('请选择系统 ASN'); return }
  if (binding.mode==='new' && !binding.warehouseCode) { proxy.$modal.msgWarning('请选择系统 FBN 仓'); return }
  if (binding.mode==='new' && !bindingPreview.value.length) { proxy.$modal.msgWarning('请先预览采购明细分配'); return }
  await proxy.$modal.confirm(binding.mode==='new' ? '将按预览分配生成系统 ASN 草稿并关联平台单，不会自动发运或入账。确认吗？' : '将关联已有系统 ASN，系统会核对商品及申报数量，不会自动入账。确认吗？')
  bindingBusy.value=true
  try {
    const requestId='PASN'+(globalThis.crypto?.randomUUID ? globalThis.crypto.randomUUID().replace(/-/g,'') : Date.now().toString(36)+Math.random().toString(36).slice(2,10))
    await bindPlatformAsn({siteCode:selected.value.siteCode,platformAsnNr:selected.value.platformAsnNr,firstLegId:binding.firstLegId,existingAsnId:binding.mode==='existing'?binding.existingAsnId:null,warehouseCode:binding.mode==='new'?binding.warehouseCode:null,requestId})
    proxy.$modal.msgSuccess('关联成功，未自动发运或入账'); bindingPreview.value=[]
    const res=await getPlatformAsnDetail({siteCode:selected.value.siteCode,platformAsnNr:selected.value.platformAsnNr}); detail.value=res.data; getList()
  } finally { bindingBusy.value=false }
}
watch(() => [route.query.siteCode, route.query.asnNr], ([siteCode, asnNr]) => {
  if (asnNr && ['AE','SA'].includes(siteCode)) {
    queryParams.value.siteCode=siteCode
    queryParams.value.pageNum=1
    getList(); loadStatuses()
    openDetail({siteCode,platformAsnNr:asnNr,status:''})
  }
}, {immediate:true})
if (!route.query.asnNr) { getList(); loadStatuses() }
</script>

<style scoped>
.text-muted { color: #909399; font-size: 12px; }
</style>
