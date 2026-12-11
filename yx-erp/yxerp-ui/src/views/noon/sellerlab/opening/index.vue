<template>
  <div class="app-container">
    <el-alert type="warning" :closable="false" show-icon>
      期初与联动：生成建议只读取平台快照、不建账；只有你查看后显式确认才建期初批次。
      成本可以留空，留空表示待补，不按零成本计算；未匹配/重叠项只标注不自动抵扣。不可售期初目前只记录数量，成本与后续处理仍待完善。扫描销售时，符合期初和订单条件的送达商品可能扣减库存；退货缺平台重新入仓且可售证据时保持待核、不加库存。
    </el-alert>

    <el-tabs v-model="active" style="margin-top:12px">
      <el-tab-pane label="期初建议" name="opening">
        <el-alert type="info" :closable="false" title="期初写入本站的官方仓-Noon实收；系统入库仓独立记录采购和送仓。" />
        <el-alert type="info" :closable="false" title="按所选日期之前最近一次已同步的平台库存快照建立期初；实际起点以列表中的平台快照时间为准。没有对应历史快照时，不能用当前库存代替。" />
        <el-form :inline="true" style="margin-top:12px">
          <el-form-item label="站点">
            <el-select v-model="form.siteCode" style="width:100px"><el-option label="AE" value="AE" /><el-option label="SA" value="SA" /></el-select>
          </el-form-item>
          <el-form-item label="建议批次号"><el-input v-model="form.proposalNo" placeholder="如 OPEN-20261124-AE" style="width:200px" /></el-form-item>
          <el-form-item label="Partner SKU"><el-input v-model="form.partnerSku" placeholder="留空查看全部" clearable style="width:180px" /></el-form-item>
          <el-form-item label="截止日期"><el-date-picker v-model="form.asOfDate" type="date" value-format="YYYY-MM-DD" /></el-form-item>
          <el-form-item><el-button type="primary" icon="Search" :loading="loading" @click="gen">生成建议(只读)</el-button></el-form-item>
        </el-form>
        <div style="margin: 10px 0"><el-button type="primary" :disabled="!selectedRows.length" :loading="batchLoading" @click="confirmBatch" v-hasPermi="['noon:masterdata:sku:save']">批量确认建账</el-button></div>
        <el-table :data="proposals" border v-loading="loading" @selection-change="selectedRows = $event">
          <el-table-column type="selection" width="55" :selectable="row => row.status === 'PENDING'" />
          <el-table-column label="Partner SKU" prop="partnerSku" />
          <el-table-column label="可售" prop="qtySaleable" align="center" />
          <el-table-column label="不可售" prop="qtyNonSaleable" align="center" />
          <el-table-column label="ERP 可用" align="center"><template #default="s">{{ s.row.systemSaleable == null ? '无台账' : s.row.systemSaleable }}</template></el-table-column>
          <el-table-column label="ERP 不可售" align="center"><template #default="s">{{ s.row.systemNonSaleable == null ? '无台账' : s.row.systemNonSaleable }}</template></el-table-column>
          <el-table-column label="ERP 更新（数据库时钟）" prop="systemUpdatedAt" width="170" />
          <el-table-column label="同步开始（数据库时钟）" prop="snapshotDbStartedAt" width="170" />
          <el-table-column label="平台快照时间" prop="snapshotAt" width="170" />
          <el-table-column label="重叠/待核项" prop="overlapNote" show-overflow-tooltip />
          <el-table-column label="确认可售" width="150"><template #default="s"><el-input-number v-model="s.row.targetSaleable" :min="0" :precision="0" /></template></el-table-column>
          <el-table-column label="确认不可售" width="150"><template #default="s"><el-input-number v-model="s.row.targetNonSaleable" :min="0" :precision="0" /></template></el-table-column>
          <el-table-column label="新增可售单位成本（人民币）" width="180"><template #default="s"><el-input-number v-model="s.row.unitCostCny" :min="0.0001" :precision="4" placeholder="可留空，待补" /></template></el-table-column>
          <el-table-column label="状态" prop="status" width="100" align="center" />
          <el-table-column label="操作" width="100"><template #default="s"><el-button link type="primary" :disabled="s.row.status !== 'PENDING'" @click="confirmLine(s.row)" v-hasPermi="['noon:masterdata:sku:save']">确认建账</el-button></template></el-table-column>
        </el-table>
        <div style="margin-top:16px">
          <el-button @click="loadUnfinished">查看期初前未完成订单候选</el-button>
          <el-alert type="info" :closable="false" title="仅依据已同步的当前销售明细筛选，状态可能变化或数据未同步完整，须核对期初是否已包含；不自动加减库存。" />
          <el-alert v-if="unfinishedTruncated" type="warning" :closable="false" title="候选超过 200 条，仅显示前 200 条，清单不完整。" />
          <el-table :data="unfinished" border>
            <el-table-column label="平台明细编号" prop="item_nr" />
            <el-table-column label="Partner SKU" prop="partner_sku" />
            <el-table-column label="当前状态（待核对）" prop="status" />
            <el-table-column label="下单时间口径" prop="order_basis"><template #default="s">{{ { SAMPLE_UTC:'UTC样本换算', EXPLICIT:'带时区换算', UNKNOWN:'待核', INVALID:'无效' }[s.row.order_basis] || '旧记录待核' }}</template></el-table-column>
            <el-table-column label="下单时间" prop="order_ts" />
            <el-table-column label="数据同步时间" prop="synced_at" />
          </el-table>
        </div>
      </el-tab-pane>

      <el-tab-pane label="销售送达待核" name="salesLink">
        <el-button type="primary" icon="Refresh" @click="doRefreshLink" style="margin-bottom:10px">扫描销售记录</el-button>
        <el-table :data="links" border>
          <el-table-column label="item_nr" prop="itemNr" width="200" />
          <el-table-column label="处理状态" width="170"><template #default="s">{{ { POSTED:'已扣库存', NEEDS_REVIEW:'待核对', NO_ORDER_LINK:'待核对', READY_FOR_FIFO:'待处理', TRACKING:'未送达', STATE_REGRESSION:'状态待核' }[s.row.decision] || s.row.decision }}</template></el-table-column>
          <el-table-column label="说明" prop="note" show-overflow-tooltip />
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="退货证据" name="returns">
        <el-table :data="returns" border>
          <el-table-column label="item_nr" prop="itemNr" width="180" />
          <el-table-column label="退货来源号" prop="sourceReturnNo" width="180" />
          <el-table-column label="状态" prop="status" width="180" />
          <el-table-column label="证据说明" prop="evidenceNote" show-overflow-tooltip />
          <el-table-column label="同步时间" prop="syncedAt" width="170" />
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup name="NoonOpening">
import { genOpeningProposal, confirmOpeningLine, confirmOpeningLines, refreshSalesLink, listReturnEvidence, listOpeningUnfinished } from '@/api/noon/sellerlab'
const { proxy } = getCurrentInstance()
const active = ref('opening')
const loading = ref(false)
const proposals = ref([])
const selectedRows = ref([])
const batchLoading = ref(false)
const unfinished = ref([])
const unfinishedTruncated = ref(false)
const links = ref([])
const returns = ref([])
const form = ref({ siteCode: 'AE', proposalNo: '', asOfDate: null, partnerSku: '' })

function gen() {
  if (!form.value.proposalNo) { proxy.$modal.msgWarning('请填写建议批次号'); return }
  if (!form.value.asOfDate) { proxy.$modal.msgWarning('请选择期初截止日期'); return }
  loading.value = true
  const requested = { ...form.value }
  genOpeningProposal(requested).then(res => {
    loading.value = false
    if (requested.siteCode !== form.value.siteCode || requested.asOfDate !== form.value.asOfDate) return
    proposals.value = (res.data || []).map(row => ({ ...row, targetSaleable: row.qtySaleable, targetNonSaleable: row.qtyNonSaleable, unitCostCny: null }))
    if (proposals.value.length) proxy.$modal.msgSuccess('建议已生成（未建账），请核对重叠项')
    else proxy.$modal.msgWarning('本次快照没有匹配商品，请核对快照日期与商品筛选')
  }).catch(() => { loading.value = false })
}
function loadUnfinished() {
  if (!form.value.asOfDate) { proxy.$modal.msgWarning('请先选择截止日期'); return }
  const query = { siteCode: form.value.siteCode, asOfDate: form.value.asOfDate }
  listOpeningUnfinished(query).then(res => {
    if (query.siteCode !== form.value.siteCode || query.asOfDate !== form.value.asOfDate) return
    const items = res.data || []
    unfinishedTruncated.value = items.length > 200
    unfinished.value = items.slice(0, 200)
  })
}
function confirmLine(row) {
  if (row.targetSaleable == null || row.targetNonSaleable == null) { proxy.$modal.msgWarning('请填写确认的可售和不可售数量'); return }
  const params = { siteCode: row.siteCode, proposalNo: row.proposalNo, partnerSku: row.partnerSku,
    expectedCurrentSaleable: row.systemSaleable, expectedCurrentNonSaleable: row.systemNonSaleable,
    targetSaleable: row.targetSaleable, targetNonSaleable: row.targetNonSaleable, unitCostCny: row.unitCostCny }
  proxy.$modal.confirm(`确认商品 ${row.partnerSku} 期初可售 ${row.targetSaleable}、不可售 ${row.targetNonSaleable}？请先核对旧库存和未完成订单。`).then(() => {
    return confirmOpeningLine(params).then(() => { row.status = 'CONFIRMED'; proxy.$modal.msgSuccess('该商品期初已确认') })
  }).catch(() => {})
}
function confirmBatch() {
  const rows = selectedRows.value.slice()
  if (!rows.length) return
  if (rows.some(row => row.targetSaleable == null || row.targetNonSaleable == null)) { proxy.$modal.msgWarning('请填写所选商品的确认数量'); return }
  const items=rows.map(row => ({ partnerSku:row.partnerSku, expectedCurrentSaleable:row.systemSaleable, expectedCurrentNonSaleable:row.systemNonSaleable, targetSaleable:row.targetSaleable, targetNonSaleable:row.targetNonSaleable, unitCostCny:row.unitCostCny }))
  proxy.$modal.confirm(`确认所选 ${rows.length} 个商品的期初库存？成本留空会标为待补。`).then(async()=>{
    batchLoading.value=true
    try { await confirmOpeningLines({siteCode:form.value.siteCode,proposalNo:form.value.proposalNo,items}); rows.forEach(row=>{row.status='CONFIRMED'});selectedRows.value=[];proxy.$modal.msgSuccess('批量确认成功') }
    finally { batchLoading.value=false }
  }).catch(()=>{})
}
function doRefreshLink() {
  refreshSalesLink(form.value.siteCode).then(res => { links.value = res.data || []; active.value = 'salesLink' })
}
function loadReturns() { listReturnEvidence(form.value.siteCode).then(res => { returns.value = res.data || [] }) }
watch(active, v => { if (v === 'returns') loadReturns() })
watch(() => [form.value.siteCode, form.value.asOfDate], () => { unfinished.value = []; unfinishedTruncated.value = false; proposals.value = []; links.value = []; returns.value = [] })
</script>
