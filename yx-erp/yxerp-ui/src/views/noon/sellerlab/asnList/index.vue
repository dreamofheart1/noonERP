<template>
  <div class="app-container">
    <el-alert type="info" :closable="false" show-icon title="关联平台 ASN 不会自动封单、收货或修改库存；取消系统 ASN 草稿不会修改 Noon。" />

    <div class="asn-conditions">
      <div class="asn-conditions-title">从 Noon 拉取</div>
      <el-form :inline="true">
        <el-form-item label="站点"><el-select v-model="syncSite" style="width:100px"><el-option label="AE" value="AE" /><el-option label="SA" value="SA" /></el-select></el-form-item>
        <el-form-item label="拉取页数"><el-input-number v-model="maxPages" :min="1" :max="100" style="width:110px" /></el-form-item>
        <el-form-item><el-button type="warning" icon="RefreshRight" :loading="syncing" @click="handleSync" v-hasPermi="['noon:masterdata:sku:save']">从 Noon 拉取</el-button></el-form-item>
      </el-form>
    </div>
    <div class="asn-conditions">
      <div class="asn-conditions-title">查询 ASN</div>
    <el-form :inline="true">
      <el-form-item label="站点">
        <el-select v-model="queryParams.siteCode" style="width:100px" @change="onSiteChange">
          <el-option label="AE" value="AE" />
          <el-option label="SA" value="SA" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态"><el-select v-model="queryParams.status" clearable placeholder="全部状态" style="width:160px"><el-option v-for="status in statuses" :key="status" :value="status" :label="statusLabel(status)" /></el-select></el-form-item>
      <el-form-item label="商品 SKU"><el-input v-model="queryParams.sku" clearable placeholder="Partner SKU 或 Noon SKU" style="width:220px" @keyup.enter="handleQuery" /></el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">查询</el-button>
        <el-button icon="RefreshRight" :loading="batchFetching" :disabled="!selectedRows.length" @click="fetchSelected" v-hasPermi="['noon:inventory:asn:create']">批量获取明细</el-button>
        <el-button type="primary" plain :loading="batchConfirming" :disabled="!selectedRows.length || batchFetching" v-hasPermi="['noon:inventory:asn:receive']" @click="confirmSelected">批量确认</el-button>
      </el-form-item>
    </el-form>
    </div>
    <el-alert v-if="queryParams.sku" title="SKU 查询仅覆盖已获取的申报或收货明细，未获取明细的 ASN 不会出现在结果中。" type="info" :closable="false" show-icon style="margin-bottom:12px" />
    <el-alert v-if="batchMessage" :title="batchMessage" type="info" :closable="false" show-icon style="margin-bottom:12px" />

    <el-table v-loading="loading" :data="rows" border @selection-change="selectedRows = $event">
      <el-table-column type="selection" width="42" />
      <el-table-column label="平台ASN编号" prop="platformAsnNr" min-width="126" show-overflow-tooltip />
      <el-table-column label="ERP内部ASN" min-width="116" show-overflow-tooltip align="center">
        <template #default="s">{{ s.row.erpAsnNo || '未关联' }}</template>
      </el-table-column>
      <el-table-column label="关联头程" prop="firstLegNo" min-width="100" show-overflow-tooltip />
      <el-table-column label="站点" prop="siteCode" width="52" align="center" />
      <el-table-column label="状态" width="82" show-overflow-tooltip><template #default="s">{{ statusLabel(s.row.status) }}</template></el-table-column>
      <el-table-column label="商品明细" width="82" align="center"><template #default="s"><el-tag :type="s.row.detailsFetched ? 'success' : 'info'">{{ s.row.detailsFetched ? '已获取' : '未获取' }}</el-tag></template></el-table-column>
      <el-table-column label="目的仓" prop="dstWarehouseCode" min-width="85" show-overflow-tooltip />
      <el-table-column label="预期数" prop="expectedQty" width="62" align="center" />
      <el-table-column label="实收数" width="72" align="center">
        <template #default="{ row }">{{ row.normalReceivedQty ?? '—' }}</template>
      </el-table-column>
      <el-table-column label="已确认数" width="78" align="center">
        <template #default="{ row }">{{ row.confirmedQty ?? (row.status === 'ASN_STATUS_INBOUNDED' ? '待确认' : '—') }}</template>
      </el-table-column>
      <el-table-column label="平台更新时间" prop="platformUpdatedAt" min-width="145" show-overflow-tooltip />
      <el-table-column label="操作" width="98" fixed="right"><template #default="s"><el-button link type="primary" @click="openDetail(s.row)">查看 / 关联</el-button></template></el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit"
                @pagination="getList" />
    <el-dialog title="平台 ASN 明细与关联" v-model="detailOpen" width="min(1500px, 95vw)" append-to-body>
      <div v-if="selected">站点：{{ selected.siteCode }}　平台 ASN：{{ selected.platformAsnNr }}　状态：{{ statusLabel(selected.status) }}</div>
      <div style="margin:12px 0"><el-button type="primary" plain :loading="fetching" v-hasPermi="['noon:inventory:asn:create']" @click="refreshDetail">从 Noon 获取最新明细</el-button><span class="text-muted" style="margin-left:10px">按约 3 秒间隔读取；只保存明细，不会自动入库。</span></div>
      <div v-if="selected" style="margin:12px 0">
        <el-button plain type="primary" :loading="confirmationBusy" :disabled="Boolean(confirmationUnavailable)" @click="openConfirmation">{{ confirmation?.confirmed ? '查看确认明细' : '实收确认' }}</el-button>
        <el-button v-hasPermi="['noon:inventory:ledger:list']" plain :disabled="confirmationBusy || !detail" @click="previewInbound">查看库存流水</el-button>
        <span v-if="confirmationUnavailable" class="text-muted" style="margin-left:10px">{{ confirmationUnavailable }}</span>
        <el-tag v-else-if="confirmation">{{ confirmation.confirmed ? '已确认 ' + confirmedTotal + ' 件' : '待确认' }}</el-tag>
      </div>
      <div v-if="!detail?.details?.declared" class="text-muted">尚未获取完整商品明细，请先点击上方按钮。</div>
      <template v-else>
        <el-alert v-if="detail.receiptReview && (!confirmation?.confirmed || detail.binding)" :type="detail.receiptReview.status === 'REVIEW' ? 'warning' : 'info'" :closable="false" show-icon style="margin:12px 0" :title="detail.receiptReview.status === 'REVIEW' ? '系统 ASN 入库待核对' : '系统 ASN 入库核对'" :description="detail.receiptReview.message" />
        <el-table :data="detailRows" border max-height="360">
          <el-table-column label="图片" width="80" align="center"><template #default="s"><el-image v-if="s.row.image" :src="s.row.image" :preview-src-list="[s.row.image]" preview-teleported fit="contain" style="width:52px;height:52px" /><span v-else class="text-muted">暂无</span></template></el-table-column>
          <el-table-column label="Partner SKU" prop="partnerSku" min-width="140" />
          <el-table-column label="Noon SKU" prop="sku" min-width="150" />
          <el-table-column label="商品" prop="title" min-width="180" show-overflow-tooltip />
          <el-table-column label="申报数量" prop="declared" width="100" />
          <el-table-column label="正常收货" width="100"><template #default="s">{{ s.row.received == null ? '未取得' : s.row.received }}</template></el-table-column>
          <el-table-column label="确认实收" width="100">
            <template #default="{ row }">{{ confirmedQuantities.get(row.partnerSku)?.get(row.sku) ?? '—' }}</template>
          </el-table-column>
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
    <el-dialog v-model="confirmationOpen" :title="previewOnly ? 'ASN 入仓流水' : '确认 ASN 实收数量'" width="min(1080px, 95vw)" append-to-body>
    <el-button v-hasPermi="['noon:inventory:ledger:list']" type="primary" plain :loading="ledgerBusy" @click="loadInbound">{{ ledger ? '刷新库存流水' : '查看库存流水' }}</el-button>
    <span style="margin:0 12px">{{ confirmationTarget?.siteCode }} · {{ confirmationTarget?.platformAsnNr }}</span>
    <template v-if="!previewOnly">
    <el-tag>{{ confirmation?.confirmed ? '已确认' : '待确认' }}</el-tag>
    <el-alert v-if="confirmation?.unidentifiedQty" type="warning" show-icon :closable="false"
      :title="`Noon 有 ${confirmation.unidentifiedQty} 件拒收商品无法识别，已保留待核。请只确认能识别的商品，不要将这些件数分摊到其他 SKU。`" />
    <el-alert title="确认数量填写实际进入 Noon 仓的总数，包括已入仓的损坏品。" type="info" :closable="false" />
    <el-alert title="未申报但出现在拒收明细中的商品也会列出，默认确认 0，请按实际进仓情况填写。" type="info" :closable="false" />
    <el-alert v-if="confirmation?.confirmed" title="修改确认数量不会自动改变已建仓库的库存。" type="info" :closable="false" />
    </template>
    <el-table :data="previewOnly ? detailRows : confirmation?.lines || []" border max-height="340">
      <el-table-column prop="partnerSku" label="Partner SKU" />
      <el-table-column prop="sku" label="Noon SKU" />
      <el-table-column prop="declared" label="申报数量" />
      <el-table-column prop="received" label="平台正常实收" />
      <el-table-column v-if="ledger" label="流水入仓" width="100">
        <template #default="{ row }">{{ ledger.byLine.get(row) ?? '—' }}</template>
      </el-table-column>
      <el-table-column v-if="ledger && !previewOnly" label="确认 − 流水" width="116">
        <template #default="{ row }">
          <el-tag v-if="ledger.byLine.has(row) && Number.isInteger(row.confirmed)" :type="row.confirmed === ledger.byLine.get(row) ? 'success' : 'warning'">
            {{ row.confirmed - ledger.byLine.get(row) }}
          </el-tag>
          <span v-else>待核</span>
        </template>
      </el-table-column>
      <el-table-column v-if="!previewOnly" label="确认实收数量" width="180">
        <template #default="{ row }">
          <el-input-number v-model="row.confirmed" :min="0" :precision="0" />
        </template>
      </el-table-column>
    </el-table>
    <section v-if="ledger" style="margin-top:16px">
      <el-alert v-if="!ledger.rows.length" type="warning" :closable="false" title="未查到此单的入仓流水，请检查流水同步范围，不能据此认定实收为零。" />
      <template v-else>
        <p>官方入仓流水共 {{ ledger.rows.length }} 条，合计 {{ ledger.total }} 件<span v-if="!previewOnly"> · 确认合计 {{ confirmedTotal }} 件</span></p>
        <el-alert v-if="ledger.unmatched" type="warning" :closable="false" :title="ledger.unmatched + ' 条流水（' + ledger.unmatchedQty + ' 件）无法唯一匹配，已计入流水总数，请核对下方明细。'" />
        <el-table :data="ledger.rows" border max-height="260">
          <el-table-column prop="postedDate" label="入账日期" width="120" />
          <el-table-column prop="warehouse" label="仓库" width="110" />
          <el-table-column prop="partnerSku" label="Partner SKU" />
          <el-table-column prop="sku" label="Noon SKU" />
          <el-table-column prop="quantity" label="数量" width="78" />
          <el-table-column label="匹配依据" width="125">
            <template #default="{ row }">{{ row.match }}</template>
          </el-table-column>
        </el-table>
      </template>
    </section>
    <template #footer>
      <el-button @click="confirmationOpen = false">关闭</el-button>
      <el-button v-if="!previewOnly" v-hasPermi="['noon:inventory:asn:receive']" type="primary" :loading="confirmationBusy" @click="saveConfirmation">{{ confirmation?.confirmed ? '保存修改' : '确认整张 ASN' }}</el-button>
    </template>
    </el-dialog>
  </div>
</template>

<script setup name="NoonAsnList">
import useSiteStore from '@/store/modules/site'
import { listAsnInboundMovements, getAsnInventoryConfirmation, confirmAsnInventory, listPlatformAsn, listPlatformAsnStatuses, syncPlatformAsn, getPlatformAsnDetail, fetchPlatformAsnDetail, getPlatformAsnReceiptCandidates, approvePlatformAsnReceipt, listPlatformAsnSiteCandidates, previewPlatformAsnBinding, bindPlatformAsn } from '@/api/noon/sellerlab'
import { listFirstLeg } from '@/api/noon/logistics/firstLeg'
import { listWarehouse } from '@/api/noon/masterdata/warehouse'
import { useRoute } from 'vue-router'
const route=useRoute()
const { proxy } = getCurrentInstance()
const siteStore = useSiteStore()
const initialSite = ['AE', 'SA'].includes(siteStore.siteCode) ? siteStore.siteCode : 'AE'
const rows = ref([])
const total = ref(0)
const loading = ref(true)
const syncing = ref(false)
const syncSite = ref(initialSite)
const selectedRows=ref([]), batchFetching=ref(false), batchMessage=ref('')
const batchConfirming = ref(false)
async function confirmSelected() {
  const selected = [...selectedRows.value]
  const eligible = selected.filter(row => row.status === 'ASN_STATUS_INBOUNDED' &&
    row.detailsFetched && row.confirmedQty == null &&
    row.expectedQty != null && row.expectedQty === row.qtyReceived)
  if (!eligible.length) {
    batchMessage.value = '所选 ASN 中没有可批量确认的单据。请检查入仓状态、实收明细和数量。'
    return
  }
  try {
    await proxy.$modal.confirm(`按平台正常实收批量确认？将核验 ${eligible.length} 张 ASN，数量有差异的单据会跳过。`)
  } catch {
    return
  }
  batchConfirming.value = true
  let done = 0
  const skipped = []
  try {
    for (const { siteCode, platformAsnNr } of eligible) {
      const target = { siteCode, platformAsnNr }
      try {
        const { data } = await getAsnInventoryConfirmation(target)
        if (data.confirmed || data.lines.some(row => row.declared !== row.received)) {
          skipped.push(platformAsnNr)
          continue
        }
        await confirmAsnInventory({ ...target, ...data, bulk: true })
        done++
      } catch {
        skipped.push(platformAsnNr)
      }
    }
    batchMessage.value = `已确认 ${done} 张，跳过 ${selected.length - done} 张。` +
      (skipped.length ? `请单独查看：${skipped.join('、')}` : '')
    getList()
  } finally {
    batchConfirming.value = false
  }
}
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
const queryParams = ref({ pageNum: 1, limit: 50, siteCode: initialSite, status: '', sku: '' })
const statuses=ref([])
const statusNames={ASN_STATUS_CANCELED:'已取消', ASN_STATUS_CANCELLED:'已取消', ASN_STATUS_EXPIRED:'已过期', ASN_STATUS_INBOUNDED:'已入仓'}
function statusLabel(status) { return !status ? '未知状态' : (statusNames[status] || `未知状态（${status}）`) }
async function loadStatuses() {
  const site=queryParams.value.siteCode
  const res=await listPlatformAsnStatuses(site)
  if (queryParams.value.siteCode===site) statuses.value=res.data || []
}
function onSiteChange() { queryParams.value.status=''; queryParams.value.pageNum=1; statuses.value=[]; loadStatuses(); getList() }
const confirmation = ref(null), confirmationOpen = ref(false), confirmationBusy = ref(false)
const confirmedQuantities = computed(() => {
  const quantities = new Map()
  if (confirmation.value?.confirmed) {
    for (const row of confirmation.value.lines) {
      if (!quantities.has(row.partnerSku)) quantities.set(row.partnerSku, new Map())
      quantities.get(row.partnerSku).set(row.sku, row.confirmed)
    }
  }
  return quantities
})
const confirmedTotal = computed(() => confirmation.value?.lines.reduce((sum, row) => sum + row.confirmed, 0) ?? 0)
const inboundRows = ref(null), ledgerBusy = ref(false)
const previewOnly = ref(false)
let confirmationTarget
function previewInbound() {
  const { siteCode, platformAsnNr } = selected.value
  confirmationTarget = { siteCode, platformAsnNr }
  previewOnly.value = true
  confirmationOpen.value = true
  loadInbound()
}
async function loadInbound() {
  const target = confirmationTarget
  ledgerBusy.value = true
  inboundRows.value = null
  try {
    const { data } = await listAsnInboundMovements(target)
    if (target === confirmationTarget) inboundRows.value = data
  } finally {
    if (target === confirmationTarget) ledgerBusy.value = false
  }
}

const ledger = computed(() => {
  const lines = previewOnly.value ? detailRows.value : confirmation.value?.lines
  if (!inboundRows.value || !lines) return null
  const byLine = new Map()
  let total = 0, unmatched = 0, unmatchedQty = 0
  const rows = inboundRows.value.map(entry => {
    total += entry.quantity
    const candidates = lines.filter(line =>
      entry.sku ? line.sku?.trim() === entry.sku : entry.partnerSku && line.partnerSku?.trim() === entry.partnerSku)
    const exact = candidates.filter(line => entry.partnerSku && line.partnerSku?.trim() === entry.partnerSku)
    const line = exact.length === 1 ? exact[0] : candidates.length === 1 ? candidates[0] : null
    if (line) byLine.set(line, (byLine.get(line) ?? 0) + entry.quantity)
    else {
      unmatched++
      unmatchedQty += entry.quantity
    }
    return { ...entry, match: !line ? '待核' : exact.length ? 'Partner SKU' : 'Noon SKU' }
  })
  return { rows, byLine, total, unmatched, unmatchedQty }
})
async function openConfirmation() {
  const { siteCode, platformAsnNr } = selected.value
  confirmationBusy.value = true
  try {
    previewOnly.value = false
    inboundRows.value = null
    ledgerBusy.value = false
    confirmationTarget = { siteCode, platformAsnNr }
    confirmation.value = (await getAsnInventoryConfirmation(confirmationTarget)).data
    confirmationOpen.value = true
  } finally { confirmationBusy.value = false }
}
async function saveConfirmation() {
  if (confirmation.value.lines.some(row => !Number.isInteger(row.confirmed))) return
  confirmationBusy.value = true
  try {
    await confirmAsnInventory({ ...confirmationTarget, evidence: confirmation.value.evidence, lines: confirmation.value.lines })
    getList()
    confirmation.value = (await getAsnInventoryConfirmation(confirmationTarget)).data
    if (selected.value?.siteCode === confirmationTarget.siteCode && selected.value?.platformAsnNr === confirmationTarget.platformAsnNr) {
      selected.value.confirmedQty = confirmedTotal.value
    }
  } finally { confirmationBusy.value = false }
}
const selected=ref(null), detail=ref(null), detailOpen=ref(false), fetching=ref(false), bindingBusy=ref(false)
const confirmationUnavailable = computed(() => {
  if (confirmation.value?.confirmed) return ''
  if (!detail.value) return '正在读取 ASN'
  if (detail.value.status !== 'ASN_STATUS_INBOUNDED') return '已入仓后可确认'
  const evidence = detail.value.details
  return evidence?.declaredSinglePage && Array.isArray(evidence.received) ? '' : '请先获取完整申报和实收明细'
})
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

let listVersion = 0
function getList() {
  const current = ++listVersion
  loading.value = true
  const { pageNum, ...rest } = queryParams.value
  listPlatformAsn({ ...rest, offset: (pageNum - 1) * queryParams.value.limit }).then(res => {
    if (current !== listVersion) return
    const p = res.data || {}
    rows.value = p.rows || []
    total.value = Number(p.total || 0)
    loading.value = false
  }).catch(() => { if (current === listVersion) loading.value = false })
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function handleSync() {
  proxy.$modal.confirm('将按约3秒间隔只读拉取平台 ASN 列表，不会修改平台数据或库存。是否继续？').then(() => {
    syncing.value = true
    const site = syncSite.value
    syncPlatformAsn({ siteCode: site, maxPages: maxPages.value }).then(res => {
      syncing.value = false
      const r = res.data || {}
      const tail = r.truncated ? '（已达页数上限，可能只同步了部分，可增大拉取页数后继续）' : ''
      proxy.$modal.msgSuccess(`平台${r.platformRows || 0}条，写入${r.writtenRows || 0}条${tail}`)
      if (queryParams.value.siteCode === site) { loadStatuses(); getList() }
    }).catch(() => { syncing.value = false })
  }).catch(() => {})
}
async function openDetail(row) {
  confirmation.value = null
  selected.value=row; detail.value=null; detailOpen.value=true; bindingPreview.value=[]; candidates.value=[]; legs.value=[]; warehouses.value=[]; reviewItems.value=[]; reviewChoices.value={}
  Object.assign(binding,{firstLegId:null,mode:'new',existingAsnId:null,warehouseCode:null})
  const params={siteCode:row.siteCode,platformAsnNr:row.platformAsnNr}
  try {
    const res=await getPlatformAsnDetail(params); detail.value=res.data
    if (!row.status && detail.value?.status) row.status=detail.value.status
    if (row.confirmedQty != null) {
      const { data } = await getAsnInventoryConfirmation(params)
      if (selected.value?.siteCode === params.siteCode && selected.value?.platformAsnNr === params.platformAsnNr) confirmation.value = data
    }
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
watch(() => siteStore.siteCode, (site) => {
  if (!['AE', 'SA'].includes(site)) return
  syncSite.value = site
  if (queryParams.value.siteCode !== site) {
    queryParams.value.siteCode = site
    queryParams.value.pageNum = 1
    onSiteChange()
  }
})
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
.asn-conditions { margin-top: 12px; padding: 12px 14px 0; border: 1px solid #e4e7ed; border-radius: 4px; }
.asn-conditions-title { font-weight: 600; margin-bottom: 12px; }
</style>
