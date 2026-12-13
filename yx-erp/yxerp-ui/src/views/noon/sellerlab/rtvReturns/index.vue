<template>
  <div class="app-container">
    <el-alert title="Noon 退仓和销毁记录。明细用于核对，拉取不会修改库存。" type="info" :closable="false" />
    <div class="conditions"><div class="conditions-title">从 Noon 拉取</div>
      <el-form inline><el-form-item label="站点"><el-select v-model="syncSite" style="width:100px" :disabled="syncing"><el-option label="AE" value="AE" /><el-option label="SA" value="SA" /></el-select></el-form-item>
        <el-form-item><el-button type="warning" :loading="syncing" v-hasPermi="['noon:masterdata:sku:save']" @click="sync">从 Noon 拉取</el-button></el-form-item>
      </el-form>
    </div>
    <div class="conditions"><div class="conditions-title">查询退仓记录</div>
    <el-form inline>
      <el-form-item label="站点">
        <el-select v-model="site" style="width: 100px" @change="onSiteChange">
          <el-option label="AE" value="AE" />
          <el-option label="SA" value="SA" />
        </el-select>
      </el-form-item>
      <el-form-item label="Partner SKU">
        <el-input v-model="keyword" placeholder="输入商品编码" clearable />
      </el-form-item>
      <el-form-item label="运输状态">
        <el-select v-model="shipmentStatus" clearable placeholder="全部状态" style="width:140px">
          <el-option v-for="status in shipmentStatuses" :key="status" :label="statusLabel(status)" :value="status" />
        </el-select>
      </el-form-item>
      <el-form-item><el-button type="primary" @click="load">查询</el-button><el-button @click="resetFilters">重置</el-button></el-form-item>
    </el-form>
    </div>
    <div class="rtv-count">
      当前站点共 {{ rows.length }} 条，筛选后显示 {{ filteredRows.length }} 条
      <span v-if="keyword.trim() && missingDetailsCount">；{{ missingDetailsCount }} 条未获取商品明细，无法按 SKU 匹配</span>
    </div>
    <el-table v-loading="loading" :data="filteredRows" border>
      <el-table-column type="expand">
        <template #default="{row}">
          <el-alert v-if="!row.lines?.length" type="info" :closable="false" show-icon
            title="当前未获取到运输单商品明细，请到 Noon 核对申请详情。" />
          <el-table v-else :data="row.lines" border>
            <el-table-column label="Partner SKU" prop="partnerSku" />
            <el-table-column label="Noon SKU" prop="sku" />
            <el-table-column label="打包数量" prop="quantity" />
            <el-table-column label="申请数量" prop="requested" />
            <el-table-column label="已处理" prop="processed" />
            <el-table-column label="已取消" prop="cancelled" />
            <el-table-column label="原因" prop="reason" />
            <el-table-column label="库存状况" prop="condition" />
          </el-table>
        </template>
      </el-table-column>
      <el-table-column label="商品" min-width="230">
        <template #default="{row}">
          <div v-for="(item, index) in row.lines" :key="index" class="rtv-product">
            <el-image v-if="item.imageUrl" :src="item.imageUrl" :preview-src-list="[item.imageUrl]" preview-teleported fit="contain" class="rtv-image">
              <template #error><span>暂无图片</span></template>
            </el-image>
            <span v-else class="rtv-image">暂无图片</span>
            <span>{{ item.partnerSku || item.sku || '商品编码未提供' }}</span>
          </div>
          <span v-if="!row.lines?.length">明细未获取</span>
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
        <template #default="{row}">{{ statusLabel(row.shipment_status) }}</template>
      </el-table-column>
      <el-table-column label="运输时间" prop="shipped_at" min-width="160" />
      <el-table-column label="确认状态" min-width="110">
        <template #default="{row}">{{ row.confirmed_lines ? '已确认' : '未确认' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{row}"><el-button v-if="row.request_status?.toLowerCase() === 'closed' && row.lines?.length" link type="primary" v-hasPermi="['noon:masterdata:sku:save']" @click="openConfirm(row)">{{ row.confirmed_lines ? '修改确认' : '确认' }}</el-button></template>
      </el-table-column>
    </el-table>
    <el-dialog v-model="confirmOpen" title="确认退仓数量" width="680px">
      <el-alert title="请核对实际离开 Noon 仓库的商品、数量和出仓时间。默认填入平台运输时间，请确认是否为北京时间。申请明细的已取消数量不会自动扣减。" type="info" :closable="false" />
      <el-alert v-if="confirmRow?.confirmed_lines" title="修改确认数量不会自动改变已建仓库的库存。" type="info" :closable="false" />
      <el-form label-width="160px" style="margin-top:16px">
        <el-form-item label="实际出仓时间（北京时间）" required>
          <el-date-picker v-model="occurredAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" />
        </el-form-item>
      </el-form>
      <el-table :data="confirmLines" border>
        <el-table-column label="Partner SKU" prop="partnerSku" />
        <el-table-column label="数量上限" prop="max" />
        <el-table-column label="确认扣除数量"><template #default="{row}"><el-input-number v-model="row.quantity" :min="0" :max="row.max" :precision="0" /></template></el-table-column>
      </el-table>
      <template #footer><el-button @click="confirmOpen=false">取消</el-button><el-button type="primary" :loading="confirming" @click="saveConfirm">确认</el-button></template>
    </el-dialog>
  </div>
</template>

<script setup name="NoonRtvReturns">
import useSiteStore from '@/store/modules/site'
import request from '@/utils/request'
const { proxy } = getCurrentInstance()
const siteStore = useSiteStore()
const initialSite = ['AE', 'SA'].includes(siteStore.siteCode) ? siteStore.siteCode : 'AE'
const site = ref(initialSite), syncSite = ref(initialSite), rows = ref([]), loading = ref(false), syncing = ref(false), keyword = ref(''), shipmentStatus = ref('')
function statusLabel(status) {
  return { created: '已创建', shipment_delivered: '已送达' }[status] || status || '—'
}
const shipmentStatuses = computed(() => [...new Set(rows.value.map(row => row.shipment_status).filter(Boolean))].sort())
const filteredRows = computed(() => {
  const query = keyword.value.trim().toLowerCase()
  return rows.value.filter(row =>
    (!shipmentStatus.value || row.shipment_status === shipmentStatus.value) &&
    (!query || (row.lines || []).some(line => (line.partnerSku || '').toLowerCase().includes(query))))
})
const missingDetailsCount = computed(() => rows.value.filter(row => !row.lines?.length).length)
function resetFilters() {
  keyword.value = ''
  shipmentStatus.value = ''
  load()
}
function onSiteChange() {
  shipmentStatus.value = ''
  load()
}
const confirmOpen = ref(false), confirming = ref(false), confirmLines = ref([]), occurredAt = ref(null)
let confirmRow
function openConfirm(row) {
  confirmRow = { ...row, site_code: site.value }
  const match = String(row.occurred_at || row.shipped_at || '').match(/^(\d{4}-\d{2}-\d{2})[ T](\d{2}:\d{2})(?::(\d{2}))?/)
  occurredAt.value = match ? `${match[1]}T${match[2]}:${match[3] || '00'}` : null
  const totals = new Map()
  for (const line of row.lines || []) {
    const previous = totals.get(line.partnerSku) || { max: 0, confirmed: 0 }
    previous.max += Number(line.source === 'REQUEST' ? line.requested : line.quantity) || 0
    previous.confirmed += Number(line.source === 'REQUEST' ? line.processed : line.quantity) || 0
    totals.set(line.partnerSku, previous)
  }
  const previous = typeof row.confirmed_lines === 'string' ? JSON.parse(row.confirmed_lines) : row.confirmed_lines
  const confirmed = new Map((previous || []).map(line => [line.partnerSku, line.quantity]))
  confirmLines.value = [...totals].map(([partnerSku, value]) => ({ partnerSku, max: value.max, quantity: confirmed.get(partnerSku) ?? value.confirmed }))
  confirmOpen.value = true
}
async function saveConfirm() {
  if (!occurredAt.value) return proxy.$modal.msgWarning('请填写实际出仓时间')
  confirming.value = true
  try {
    await request({ url: '/noon/sellerlab/rtv/confirm', method: 'post', data: {
      siteCode: confirmRow.site_code, shipmentNr: confirmRow.shipment_nr, occurredAt: occurredAt.value,
      lines: confirmLines.value.map(({partnerSku, quantity}) => ({partnerSku, quantity}))
    } })
    confirmOpen.value = false
    proxy.$modal.msgSuccess('已确认')
    await load()
  } finally { confirming.value = false }
}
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
  const selected = syncSite.value
  syncing.value = true
  try {
    const result = await request({ url: '/noon/sellerlab/rtv/sync', method: 'post', params: { siteCode: selected }, timeout: 600000 })
    proxy.$modal.msgSuccess(`已拉取 ${result.data} 条退仓运输单`)
    if (site.value === selected) await load()
  } finally {
    syncing.value = false
  }
}
watch(() => siteStore.siteCode, value => {
  if (!['AE', 'SA'].includes(value)) return
  syncSite.value = value
  if (site.value !== value) {
    site.value = value
    onSiteChange()
  }
})
load()
</script>

<style scoped>
.rtv-count { margin: 0 0 12px; color: #606266; }
.conditions { margin: 12px 0; padding: 12px 14px 0; border: 1px solid #e4e7ed; border-radius: 4px; }
.conditions-title { font-weight: 600; margin-bottom: 12px; }
.rtv-product { display: flex; align-items: center; gap: 8px; margin: 4px 0; }
.rtv-image { width: 44px; height: 44px; flex: 0 0 44px; font-size: 11px; display: flex; align-items: center; justify-content: center; }
</style>
