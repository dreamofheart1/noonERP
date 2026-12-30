<template>
  <div class="app-container">
    <el-button icon="ArrowLeft" @click="router.push('/noon-masterdata/warehouse')">返回仓库管理</el-button>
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
    <el-alert title="这里显示系统库存；拉取或确认新数据后，可手动更新库存。" type="info" :closable="false" show-icon class="warehouse-info" />
    <div v-if="book" class="warehouse-info">
      <el-button type="primary" :loading="updatingStock === 'update'" :disabled="!!updatingStock" v-hasPermi="['noon:masterdata:warehouse:save']" @click="updateStock">更新库存</el-button>
      <el-button :loading="updatingStock === 'recalculate'" :disabled="!!updatingStock" v-hasPermi="['noon:masterdata:warehouse:save']" @click="recalculateStock">从头重新计算</el-button>
      <span style="margin-left:12px">上次计算：{{ book.calculated_at || '—' }}</span>
    </div>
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
      <el-form-item v-if="lossData">
        <el-select v-model="reasonFilter" style="width:160px" clearable placeholder="全部原因" @change="search">
          <el-option label="有丢失记录" value="lost"/>
          <el-option label="有未解释差异" value="unknown"/>
        </el-select>
      </el-form-item>
      <el-form-item v-if="book && isNoonReceived">
        <el-checkbox v-hasPermi="['noon:inventory:ledger:list']" v-model="positiveLossOnly" :disabled="exporting" style="margin-right:12px">仅导出净丢失大于 0</el-checkbox>
        <el-button v-hasPermi="['noon:inventory:ledger:list']" icon="Download" :loading="exporting"
          :disabled="!selectedRunId || snapshotLoadingValues || !snapshotReady || !!updatingStock || loading"
          title="按所选快照及左侧勾选条件导出差异和单据明细，不受搜索和分页影响" @click="exportDifferences">下载差异报告</el-button>
      </el-form-item>
    </el-form>
    <el-alert v-if="lossData" :title="lossData.note + ' 未解释差异 = 快照时应有量 − 快照合计 − 净丢失，仅供核查。'" type="info" :closable="false" />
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
      <template v-if="lossData">
        <el-table-column label="快照时应有量" prop="expected" width="125" align="center"/>
        <el-table-column label="库存差异" prop="difference" width="98" align="center"/>
        <el-table-column label="累计丢失" prop="lost" width="98" align="center"/>
        <el-table-column label="累计找回" prop="found" width="98" align="center"/>
        <el-table-column label="净丢失" prop="netLoss" width="94" align="center"/>
        <el-table-column label="未解释差异" prop="unknown" width="115" align="center"/>
      </template>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="query.pageNum" v-model:limit="query.limit" @update:limit="query.pageNum = 1" @pagination="loadStock" />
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
import request, { download } from '@/utils/request'
import { useRoute, useRouter } from 'vue-router'
import { bookApi, getWarehouse } from '@/api/noon/masterdata/warehouse'
import { listWarehouseStock, listWarehouseOpeningSources } from '@/api/noon/inventory/ledger'
import { listFbnRunItems, listFbnRuns } from '@/api/noon/sellerlab'
import { buildInventoryRows } from './inventoryDifferences'
const route = useRoute()
const router = useRouter()
const { proxy } = getCurrentInstance()
const warehouse = ref(null)
const book = ref(null)
const exporting = ref(false)
const positiveLossOnly = ref(false)
const lossData = ref(null), reasonFilter = ref('')

async function exportDifferences() {
  if (exporting.value) return
  exporting.value = true
  try {
    const id = book.value.book_id
    await download(`/noon/inventory/books/${id}/differences.xlsx`, { snapshotId: selectedRunId.value, positiveLossOnly: positiveLossOnly.value },
      `Noon-FBN-${warehouse.value.siteCode}-${id}-snapshot-${selectedRunId.value}${positiveLossOnly.value ? "-positive-loss" : ""}.xlsx`, { timeout: 90000 })
  } finally {
    exporting.value = false
  }
}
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
    if (selectedRunId.value) await loadSelectedSnapshot()
    else await loadStock()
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
  lossData.value = null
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
  if (book.value && proxy.$auth.hasPermi('noon:inventory:ledger:list')) {
    const { data } = await request({ url: `/noon/inventory/books/${book.value.book_id}/losses`, params: { snapshotId: runId } })
    if (version !== latestSnapshotVersion) return
    lossData.value = data
    for (const skuCode of Object.keys({ ...data.items, ...data.expected })) {
      if (!items.has(skuCode)) items.set(skuCode, { skuCode, qty: 0 })
    }
  }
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
    allStockRows.value = buildInventoryRows(all, snapshotItems.value, query.keyword, onlyDifferences.value && !lossData.value)
    if (lossData.value) {
      allStockRows.value = allStockRows.value.map(row => {
        const { lost = 0, found = 0 } = lossData.value.items[row.skuCode] || {}
        const expected = lossData.value.expected[row.skuCode] ?? 0
        const difference = expected - (snapshotQuantities.value.get(row.skuCode) ?? 0)
        const netLoss = lost - found
        return { ...row, expected, difference, lost, found, netLoss, unknown: difference - netLoss }
      }).filter(row => (!onlyDifferences.value || row.difference !== 0) && (!reasonFilter.value || row[reasonFilter.value] !== 0))
    }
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
function reset() { reasonFilter.value = ''; query.keyword = ''; search() }
watch(() => route.params.id, async id => {
  if (!id) return
  ++version
  warehouse.value = null
  ++latestSnapshotVersion
  reasonFilter.value = ''
  onlyDifferences.value = false
  snapshotLoadingValues.value = false
  lossData.value = null
  snapshotReady.value = false
  availableRuns.value = []
  selectedRunId.value = null
  snapshotQuantities.value = new Map()
  snapshotItems.value = new Map()
  book.value = null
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

  if (res.data?.isFbn) {
    const { data } = await bookApi.list(res.data.siteCode)
    if (String(route.params.id) === String(id)) {
      book.value = data.find(row => String(row.warehouse_id) === String(id))
      if (book.value || res.data?.warehouseName?.includes('Noon实收')) loadLatestSnapshot(res.data.siteCode)
    }
  }
}, { immediate: true })
</script>
<style scoped>
.warehouse-info { margin: 16px 0; }
</style>
