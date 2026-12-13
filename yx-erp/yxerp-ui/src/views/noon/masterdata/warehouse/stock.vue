<template>
  <div class="app-container">
    <el-button icon="ArrowLeft" @click="comparing ? comparing = false : router.push('/noon-masterdata/warehouse')">{{ comparing ? '返回仓库库存' : '返回仓库管理' }}</el-button>
    <template v-if="!comparing">
    <el-descriptions v-if="warehouse" :column="3" border class="warehouse-info">
      <el-descriptions-item label="仓库名称">{{ warehouse.warehouseName || '—' }}</el-descriptions-item>
      <el-descriptions-item label="仓库编码">{{ warehouse.warehouseCode }}</el-descriptions-item>
      <el-descriptions-item label="站点">{{ warehouse.siteCode }}</el-descriptions-item>
    </el-descriptions>
    <div v-if="isNoonReceived" class="warehouse-info">
      <span>平台快照日期：</span>
      <el-select v-model="selectedRunId" placeholder="暂无快照" style="width:180px" @change="loadSelectedSnapshot">
        <el-option v-for="run in availableRuns" :key="run.id" :value="run.id" :label="String(run.captured_at).slice(0, 10)" />
      </el-select>
    </div>
    <el-alert title="下方是系统当前库存：建账后，已处理的入仓和销售会更新这里的数量。它不是 Noon 平台实时库存。" type="info" :closable="false" show-icon class="warehouse-info" />
    <div v-if="book" class="warehouse-info">
      <el-button type="primary" :loading="updatingStock === 'update'" :disabled="!!updatingStock" v-hasPermi="['noon:masterdata:warehouse:save']" @click="updateStock">更新库存</el-button>
      <el-button :loading="updatingStock === 'recalculate'" :disabled="!!updatingStock" v-hasPermi="['noon:masterdata:warehouse:save']" @click="recalculateStock">从头重新计算</el-button>
      <span style="margin-left:12px">上次计算：{{ book.calculated_at || '—' }}</span>
    </div>
    <el-button v-if="warehouse && (book || warehouse.warehouseName?.includes('Noon'))" type="primary" icon="DataAnalysis" @click="openComparison" v-hasPermi="['noon:masterdata:sku:list']">库存对账</el-button>
    <div v-if="openingSources.length" class="warehouse-info">
      <strong>已确认的期初来源</strong>
      <el-table :data="openingSources" border>
        <el-table-column label="站点" width="100"><template #default>{{ warehouse.siteCode }}</template></el-table-column>
        <el-table-column label="期初批次号" prop="proposalNo" min-width="160" />
        <el-table-column label="快照拉取时间" prop="snapshotAt" min-width="180" />
        <el-table-column label="已建账商品数" prop="confirmedCount" align="center" />
        <el-table-column label="操作" width="120" align="center"><template #default="{ row }"><el-button link type="primary" :disabled="!row.runId" @click="openSnapshot(row)">查看详情</el-button></template></el-table-column>
      </el-table>
      <div>不同商品可能使用不同批次；这里只显示已确认的期初记录。快照已不存在时无法查看详情。</div>
    </div>
    <el-form :inline="true" @submit.prevent="search">
      <el-form-item label="商品"><el-input v-model="query.keyword" placeholder="SKU 或商品名称" clearable @keyup.enter="search" /></el-form-item>
      <el-form-item><el-button type="primary" icon="Search" @click="search">搜索</el-button><el-button icon="Refresh" @click="reset">重置</el-button></el-form-item>
      <el-form-item v-if="isNoonReceived"><el-button :type="onlyDifferences ? 'primary' : 'default'" :disabled="!selectedRunId || snapshotLoadingValues || !snapshotReady" @click="toggleDifferences">{{ onlyDifferences ? '显示全部' : '只看差异' }}</el-button></el-form-item>
    </el-form>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column label="图片" width="95" align="center"><template #default="{ row }"><el-image v-if="row.imageUrl" :src="row.imageUrl" :preview-src-list="[row.imageUrl]" preview-teleported fit="contain" style="width:60px;height:60px"><template #error>暂无图片</template></el-image><span v-else>暂无图片</span></template></el-table-column>
      <el-table-column label="SKU" min-width="160" show-overflow-tooltip><template #default="{ row }">{{ row.skuCode }} <el-tag v-if="row.snapshotOnly" size="small" type="warning">仓库无记录</el-tag><el-tag v-if="row.unmapped" size="small" type="warning">编码待匹配</el-tag></template></el-table-column>
      <el-table-column label="商品名称" min-width="200" show-overflow-tooltip><template #default="{ row }">{{ row.nameEn || row.nameAr || '—' }}</template></el-table-column>
      <el-table-column label="当前可用库存" prop="qtyAvailable" width="130" align="center" />
      <el-table-column v-if="!isNoonReceived" label="在途" prop="qtyInTransit" width="110" align="center" />
      <el-table-column v-if="!isNoonReceived" label="预留" prop="qtyReserved" width="110" align="center" />
      <el-table-column label="不可售" prop="qtyUnsellable" width="110" align="center" />
      <el-table-column v-if="isNoonReceived" label="所选快照合计" width="130" align="center">
        <template #default="{ row }">{{ snapshotQuantities.get(row.skuCode) ?? (snapshotReady ? 0 : '—') }}</template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="query.pageNum" v-model:limit="query.limit" @update:limit="query.pageNum = 1" @pagination="loadStock" />
    </template>
    <template v-else>
      <el-alert type="info" :closable="false" show-icon title="对比系统当前 Noon 实收仓库存与所选平台快照；两者时间可能不同，差异不代表丢货，不会修改库存。" class="warehouse-info" />
      <el-form :inline="true">
        <el-form-item label="站点">{{ warehouse?.siteCode }}</el-form-item>
        <el-form-item label="库存快照"><el-select v-model="compareRun" placeholder="请选择快照" style="width:240px" @change="comparePage = 1; loadComparison()"><el-option v-for="run in compareRuns" :key="run.id" :label="run.captured_at" :value="run.id" /></el-select></el-form-item>
        <el-form-item><el-button icon="Refresh" @click="loadComparison">刷新</el-button></el-form-item>
      </el-form>
      <el-alert v-if="!compareRuns.length" type="warning" :closable="false" title="没有可用的库存快照，请先拉取平台库存。" />
      <el-alert v-if="compareRunsTruncated" type="warning" :closable="false" title="仅列出最近 200 天的快照。" />
      <el-alert type="info" :closable="false" title="差异＝系统当前可用－平台可售：正数表示系统多，负数表示平台多；红色表示有差异。未匹配快照按平台 0 计算，请核对映射。" />
      <el-table v-loading="compareLoading" :data="compareRows" border>
        <el-table-column label="图片" width="95" align="center"><template #default="{row}"><el-image v-if="row.imageUrl" :src="row.imageUrl" :preview-src-list="[row.imageUrl]" preview-teleported fit="contain" style="width:60px;height:60px"><template #error>暂无图片</template></el-image><span v-else>暂无图片</span></template></el-table-column>
        <el-table-column label="SKU" prop="partnerSku" min-width="160" show-overflow-tooltip />
        <el-table-column label="商品名称" prop="productName" min-width="150" show-overflow-tooltip />
        <el-table-column label="Noon SKU" prop="noonSku" min-width="140" show-overflow-tooltip />
        <el-table-column label="平台可售" prop="officialSaleable" align="center" width="100" />
        <el-table-column label="系统当前可用" align="center" width="130"><template #default="{row}">{{ row.systemAvailable ?? '待核对' }}</template></el-table-column>
        <el-table-column label="差异（系统－平台）" align="center" width="160"><template #default="{row}"><span :style="{ color: row.systemAvailable != null && row.systemAvailable !== row.officialSaleable ? '#f56c6c' : '' }">{{ row.systemAvailable == null ? '—' : row.systemAvailable - row.officialSaleable }}</span></template></el-table-column>
        <el-table-column label="说明" prop="note" min-width="200" show-overflow-tooltip />
      </el-table>
      <pagination v-show="compareTotal > 0" :total="compareTotal" v-model:page="comparePage" v-model:limit="compareLimit" @update:limit="comparePage = 1" @pagination="loadComparison" />
    </template>
    <el-dialog v-model="snapshotVisible" title="库存快照详情" width="85%" destroy-on-close>
      <el-alert v-if="selectedSnapshot" type="info" :closable="false" :title="`${warehouse.siteCode} 站点快照 · 拉取时间：${selectedSnapshot.snapshotAt}`" style="margin-bottom:12px" />
      <el-table v-loading="snapshotLoading" :data="snapshotRows" border>
        <el-table-column label="Partner SKU" prop="partner_sku" show-overflow-tooltip />
        <el-table-column label="Noon SKU" prop="sku" show-overflow-tooltip />
        <el-table-column label="官方仓" prop="warehouse_code" show-overflow-tooltip />
        <el-table-column label="可售" prop="saleable" align="center" />
        <el-table-column label="不可售" prop="non_saleable" align="center" />
        <el-table-column label="数量合计" prop="qty" align="center" />
      </el-table>
      <pagination v-show="snapshotTotal > 0" :total="snapshotTotal" v-model:page="snapshotPage" v-model:limit="snapshotLimit" @update:limit="snapshotPage = 1" @pagination="loadSnapshot" />
    </el-dialog>
  </div>
</template>
<script setup name="WarehouseStockDetail">
import { useRoute, useRouter } from 'vue-router'
import { bookApi, getWarehouse } from '@/api/noon/masterdata/warehouse'
import { listWarehouseStock, listWarehouseOpeningSources } from '@/api/noon/inventory/ledger'
import { listFbnRunItems, listFbnRuns, listFbnCompare } from '@/api/noon/sellerlab'
import { buildInventoryRows } from './inventoryDifferences'
const route = useRoute()
const router = useRouter()
const { proxy } = getCurrentInstance()
const warehouse = ref(null)
const book = ref(null)
const updatingStock = ref(null)
async function runStockCalculation(recalculate) {
  const current = book.value
  if (!current) return
  if (recalculate) await proxy.$modal.confirm('将按原来的期初和当前数据重新计算这座仓库的库存，是否继续？')
  updatingStock.value = recalculate ? 'recalculate' : 'update'
  try {
    if (recalculate) await bookApi.refresh(current.book_id)
    else await bookApi.update(current.book_id)
    const { data } = await bookApi.list(warehouse.value.siteCode)
    book.value = data.find(row => row.book_id === current.book_id)
    await loadStock()
    if (book.value?.issue_count) proxy.$modal.msgWarning(`库存已更新，有 ${book.value.issue_count} 项待核对`)
    else proxy.$modal.msgSuccess('库存已更新')
  } finally { updatingStock.value = null }
}
function updateStock() { return runStockCalculation(false) }
function recalculateStock() { return runStockCalculation(true) }
const availableRuns = ref([]), selectedRunId = ref(null)
const snapshotQuantities = ref(new Map())
const snapshotItems = ref(new Map())
const onlyDifferences = ref(false), snapshotLoadingValues = ref(false), snapshotReady = ref(false)
const allStockRows = ref([])
let latestSnapshotVersion = 0
async function loadLatestSnapshot(siteCode) {
  const version = ++latestSnapshotVersion
  availableRuns.value = []
  selectedRunId.value = null
  snapshotQuantities.value = new Map()
  snapshotItems.value = new Map()
  let offset = 0
  let total = 0
  do {
    const result = await listFbnRuns({ siteCode, offset, limit: 200 })
    if (version !== latestSnapshotVersion) return
    const batch = result.data?.rows || []
    availableRuns.value.push(...batch)
    total = Number(result.data?.total || 0)
    offset += batch.length
    if (!batch.length) break
  } while (offset < total)
  if (availableRuns.value.length) {
    selectedRunId.value = availableRuns.value[0].id
    await loadSelectedSnapshot()
  }
}
async function loadSelectedSnapshot() {
  const version = ++latestSnapshotVersion
  const siteCode = warehouse.value.siteCode
  const runId = selectedRunId.value
  snapshotQuantities.value = new Map()
  snapshotItems.value = new Map()
  snapshotReady.value = false
  if (!runId) return
  snapshotLoadingValues.value = true
  try {
  const quantities = new Map()
  const items = new Map()
  let offset = 0
  let total = 0
  do {
    const result = await listFbnRunItems({ siteCode, runId, offset, limit: 200 })
    if (version !== latestSnapshotVersion) return
    const batch = result.data?.rows || []
    total = Number(result.data?.total || 0)
    for (const row of batch) {
      const code = row.sku_code || row.partner_sku
      if (code) {
        const previous = items.get(code) || { skuCode: code, qty: 0, unmapped: !row.sku_code, imageUrl: row.image_url }
        previous.qty += Number(row.saleable || 0) + Number(row.non_saleable || 0)
        items.set(code, previous)
      }
      for (const key of new Set([row.partner_sku, row.sku_code].filter(Boolean))) {
        quantities.set(key, (quantities.get(key) || 0) + Number(row.saleable || 0) + Number(row.non_saleable || 0))
      }
    }
    offset += batch.length
    if (!batch.length) break
  } while (offset < total)
  snapshotQuantities.value = quantities
  snapshotItems.value = items
  snapshotReady.value = true
  query.pageNum = 1
  loadStock()
  } finally {
    if (version === latestSnapshotVersion) snapshotLoadingValues.value = false
  }
}
const isNoonReceived = computed(() => !!book.value || Boolean(warehouse.value?.warehouseName?.includes('Noon实收')))
const rows = ref([])
const openingSources = ref([])
const comparing = ref(false), compareRuns = ref([]), compareRun = ref(null), compareRows = ref([]), compareLoading = ref(false), compareRunsTruncated = ref(false)
const comparePage = ref(1), compareLimit = ref(20), compareTotal = ref(0)
let compareVersion = 0
async function openComparison() {
  comparing.value = true
  compareRuns.value = []; compareRows.value = []; compareRun.value = null
  const res = await listFbnRuns({ siteCode: warehouse.value.siteCode, offset: 0, limit: 200 })
  compareRuns.value = res.data?.rows || []
  compareRunsTruncated.value = Number(res.data?.total || 0) > compareRuns.value.length
  if (compareRuns.value.length) { compareRun.value = compareRuns.value[0].id; comparePage.value = 1; await loadComparison() }
}
async function loadComparison() {
  if (!compareRun.value) return
  const current = ++compareVersion, siteCode = warehouse.value.siteCode, runId = compareRun.value
  compareLoading.value = true
  try {
    if (book.value) {
      const { data } = await bookApi.compare(book.value.book_id, runId)
      if (current !== compareVersion) return
      const offset = (comparePage.value - 1) * compareLimit.value
      compareTotal.value = data.rows.length
      compareRows.value = data.rows.slice(offset, offset + compareLimit.value).map(row => ({
        partnerSku: row.sku, systemAvailable: row.quantity, officialSaleable: row.platform,
        note: row.matched ? '' : '快照未匹配'
      }))
      return
    }
    const res = await listFbnCompare({ siteCode, runId, offset: (comparePage.value - 1) * compareLimit.value, limit: compareLimit.value })
    if (current !== compareVersion) return
    compareRows.value = res.data?.rows || []; compareTotal.value = Number(res.data?.total || 0)
  } finally { if (current === compareVersion) compareLoading.value = false }
}
const snapshotVisible = ref(false), selectedSnapshot = ref(null), snapshotRows = ref([]), snapshotLoading = ref(false)
const snapshotPage = ref(1), snapshotLimit = ref(20), snapshotTotal = ref(0)
let snapshotVersion = 0
function openSnapshot(row) { selectedSnapshot.value = row; snapshotRows.value = []; snapshotPage.value = 1; snapshotVisible.value = true; loadSnapshot() }
async function loadSnapshot() {
  const current = ++snapshotVersion
  const runId = selectedSnapshot.value?.runId
  if (!runId) return
  snapshotLoading.value = true
  try {
    const res = await listFbnRunItems({ siteCode: warehouse.value.siteCode, runId, offset: (snapshotPage.value - 1) * snapshotLimit.value, limit: snapshotLimit.value })
    if (current !== snapshotVersion) return
    snapshotRows.value = res.data?.rows || []
    snapshotTotal.value = Number(res.data?.total || 0)
  } finally { if (current === snapshotVersion) snapshotLoading.value = false }
}
const total = ref(0)
const loading = ref(false)
const query = reactive({ keyword: '', pageNum: 1, limit: 10 })
let version = 0
async function loadStock() {
  const current = ++version
  loading.value = true
  try {
    if (!isNoonReceived.value || !snapshotReady.value) {
      const res = await listWarehouseStock(route.params.id, { keyword: query.keyword, offset: (query.pageNum - 1) * query.limit, limit: query.limit })
      if (current !== version) return
      rows.value = res.data?.rows || []
      total.value = Number(res.data?.total || 0)
      return
    }
    const all = []
    let count = 0
    do {
      const res = await listWarehouseStock(route.params.id, { keyword: '', offset: all.length, limit: 200 })
      if (current !== version) return
      const batch = res.data?.rows || []
      all.push(...batch)
      count = Number(res.data?.total || 0)
      if (!batch.length) break
    } while (all.length < count)
    allStockRows.value = buildInventoryRows(all, snapshotItems.value, query.keyword, onlyDifferences.value)
    total.value = allStockRows.value.length
    rows.value = allStockRows.value.slice((query.pageNum - 1) * query.limit, query.pageNum * query.limit)
  } finally { if (current === version) loading.value = false }
}
function toggleDifferences() {
  onlyDifferences.value = !onlyDifferences.value
  query.pageNum = 1
  loadStock()
}
function search() { query.pageNum = 1; loadStock() }
function reset() { query.keyword = ''; search() }
watch(() => route.params.id, async id => {
  if (!id) return
  ++version
  warehouse.value = null
  ++latestSnapshotVersion
  onlyDifferences.value = false
  snapshotLoadingValues.value = false
  snapshotReady.value = false
  availableRuns.value = []
  selectedRunId.value = null
  snapshotQuantities.value = new Map()
  snapshotItems.value = new Map()
  book.value = null
  comparing.value = false
  ++compareVersion
  rows.value = []
  openingSources.value = []
  snapshotVisible.value = false
  selectedSnapshot.value = null
  ++snapshotVersion
  total.value = 0
  query.pageNum = 1
  const res = await getWarehouse(id)
  if (String(route.params.id) !== String(id)) return
  warehouse.value = res.data
  listWarehouseOpeningSources(id).then(result => {
    if (String(route.params.id) === String(id)) openingSources.value = result.data || []
  })
  loadStock()
  if (res.data?.isFbn && res.data?.warehouseName?.includes('Noon实收')) loadLatestSnapshot(res.data.siteCode)
  if (res.data?.isFbn) {
    const { data } = await bookApi.list(res.data.siteCode)
    if (String(route.params.id) === String(id)) {
      book.value = data.find(row => String(row.warehouse_id) === String(id))
      if (book.value && !res.data?.warehouseName?.includes('Noon实收')) loadLatestSnapshot(res.data.siteCode)
    }
  }
}, { immediate: true })
</script>
<style scoped>
.warehouse-info { margin: 16px 0; }
</style>
