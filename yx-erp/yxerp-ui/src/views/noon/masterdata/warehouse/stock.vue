<template>
  <div class="app-container">
    <el-button icon="ArrowLeft" @click="router.push('/noon-masterdata/warehouse')">返回仓库管理</el-button>
    <el-descriptions v-if="warehouse" :column="3" border class="warehouse-info">
      <el-descriptions-item label="仓库名称">{{ warehouse.warehouseName || '—' }}</el-descriptions-item>
      <el-descriptions-item label="仓库编码">{{ warehouse.warehouseCode }}</el-descriptions-item>
      <el-descriptions-item label="站点">{{ warehouse.siteCode }}</el-descriptions-item>
    </el-descriptions>
    <el-alert title="这里显示系统中该仓库的库存台账，不是 Noon 官方库存快照。" type="info" :closable="false" show-icon class="warehouse-info" />
    <el-form :inline="true" @submit.prevent="search">
      <el-form-item label="商品"><el-input v-model="query.keyword" placeholder="SKU 或商品名称" clearable @keyup.enter="search" /></el-form-item>
      <el-form-item><el-button type="primary" icon="Search" @click="search">搜索</el-button><el-button icon="Refresh" @click="reset">重置</el-button></el-form-item>
    </el-form>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column label="图片" width="95" align="center"><template #default="{ row }"><el-image v-if="row.imageUrl" :src="row.imageUrl" :preview-src-list="[row.imageUrl]" preview-teleported fit="contain" style="width:60px;height:60px"><template #error>暂无图片</template></el-image><span v-else>暂无图片</span></template></el-table-column>
      <el-table-column label="SKU" prop="skuCode" min-width="160" show-overflow-tooltip />
      <el-table-column label="商品名称" min-width="200" show-overflow-tooltip><template #default="{ row }">{{ row.nameEn || row.nameAr || '—' }}</template></el-table-column>
      <el-table-column label="可用" prop="qtyAvailable" width="110" align="center" />
      <el-table-column label="在途" prop="qtyInTransit" width="110" align="center" />
      <el-table-column label="预留" prop="qtyReserved" width="110" align="center" />
      <el-table-column label="不可售" prop="qtyUnsellable" width="110" align="center" />
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="query.pageNum" v-model:limit="query.limit" @update:limit="query.pageNum = 1" @pagination="loadStock" />
  </div>
</template>
<script setup name="WarehouseStockDetail">
import { useRoute, useRouter } from 'vue-router'
import { getWarehouse } from '@/api/noon/masterdata/warehouse'
import { listWarehouseStock } from '@/api/noon/inventory/ledger'
const route = useRoute()
const router = useRouter()
const warehouse = ref(null)
const rows = ref([])
const total = ref(0)
const loading = ref(false)
const query = reactive({ keyword: '', pageNum: 1, limit: 10 })
let version = 0
async function loadStock() {
  const current = ++version
  loading.value = true
  try {
    const res = await listWarehouseStock(route.params.id, { keyword: query.keyword, offset: (query.pageNum - 1) * query.limit, limit: query.limit })
    if (current !== version) return
    rows.value = res.data?.rows || []
    total.value = Number(res.data?.total || 0)
  } finally { if (current === version) loading.value = false }
}
function search() { query.pageNum = 1; loadStock() }
function reset() { query.keyword = ''; search() }
watch(() => route.params.id, async id => {
  if (!id) return
  ++version
  warehouse.value = null
  rows.value = []
  total.value = 0
  query.pageNum = 1
  const res = await getWarehouse(id)
  if (String(route.params.id) !== String(id)) return
  warehouse.value = res.data
  loadStock()
}, { immediate: true })
</script>
<style scoped>
.warehouse-info { margin: 16px 0; }
</style>
