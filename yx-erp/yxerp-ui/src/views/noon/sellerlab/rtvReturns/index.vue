<template>
  <div class="app-container">
    <el-alert title="Noon 退仓和销毁记录。明细用于核对，拉取不会修改库存。" type="info" :closable="false" />
    <el-form inline style="margin-top: 16px">
      <el-form-item label="站点">
        <el-select v-model="site" style="width: 100px" @change="load">
          <el-option label="AE" value="AE" />
          <el-option label="SA" value="SA" />
        </el-select>
      </el-form-item>
      <el-form-item label="Partner SKU">
        <el-input v-model="keyword" placeholder="输入商品编码" clearable />
      </el-form-item>
      <el-form-item><el-button type="primary" @click="load">查询</el-button></el-form-item>
      <el-form-item><el-button type="warning" :loading="syncing" v-hasPermi="['noon:masterdata:sku:save']" @click="sync">从 Noon 拉取</el-button></el-form-item>
    </el-form>
    <el-table v-loading="loading" :data="filteredRows" border>
      <el-table-column type="expand">
        <template #default="{row}">
          <el-table :data="row.lines" border>
            <el-table-column label="Partner SKU" prop="partnerSku" />
            <el-table-column label="Noon SKU" prop="sku" />
            <el-table-column label="数量" prop="quantity" />
            <el-table-column label="库存状况" prop="condition" />
          </el-table>
        </template>
      </el-table-column>
      <el-table-column label="退仓申请号" prop="request_nr" min-width="200" />
      <el-table-column label="运输单号" min-width="180">
        <template #default="{row}">{{ row.shipment_nr.startsWith('REQUEST:') ? '尚未生成' : row.shipment_nr }}</template>
      </el-table-column>
      <el-table-column label="申请状态" prop="request_status" />
      <el-table-column label="类型" prop="request_type" />
      <el-table-column label="处理方式" min-width="150">
        <template #default="{row}">{{ { 'stock_rtv dispose': '销毁', 'stock_rtv delivery': '退回卖家' }[row.disposition] || row.disposition || '—' }}</template>
      </el-table-column>
      <el-table-column label="运输状态" min-width="150">
        <template #default="{row}">{{ { created: '已创建', shipment_delivered: '已送达' }[row.shipment_status] || row.shipment_status || '—' }}</template>
      </el-table-column>
      <el-table-column label="运输时间" prop="shipped_at" min-width="160" />
      <el-table-column label="拉取时间" prop="synced_at" min-width="160" />
    </el-table>
  </div>
</template>

<script setup name="NoonRtvReturns">
import request from '@/utils/request'
const { proxy } = getCurrentInstance()
const site = ref('AE'), rows = ref([]), loading = ref(false), syncing = ref(false), keyword = ref('')
const filteredRows = computed(() => {
  const query = keyword.value.trim().toLowerCase()
  if (!query) return rows.value
  return rows.value.filter(row => (row.lines || []).some(line =>
    (line.partnerSku || '').toLowerCase().includes(query)))
})
let version = 0
async function load() {
  const current = ++version, selected = site.value
  loading.value = true
  try {
    const result = await request({ url: '/noon/sellerlab/rtv', params: { siteCode: selected } })
    if (version === current) rows.value = (result.data || []).map(row => ({
      ...row, lines: typeof row.lines_json === 'string' ? JSON.parse(row.lines_json) : row.lines_json
    }))
  } finally {
    if (version === current) loading.value = false
  }
}
async function sync() {
  const selected = site.value
  syncing.value = true
  try {
    const result = await request({ url: '/noon/sellerlab/rtv/sync', method: 'post', params: { siteCode: selected }, timeout: 600000 })
    proxy.$modal.msgSuccess(`已拉取 ${result.data} 条退仓运输单`)
    if (site.value === selected) await load()
  } finally {
    syncing.value = false
  }
}
load()
</script>
