<template>
  <el-dialog v-model="visible" title="Noon 实收账本 · 试算" width="88%" destroy-on-close>
    <el-alert type="warning" :closable="false" title="各仓独立核算，数量不能相加。按正常实收和已送达销售试算，暂未计入退货及其他调整。同步后请更新账本。试算仓保持停用，不影响业务库存。" />
    <el-form inline style="margin-top:16px">
      <el-form-item label="站点">
        <el-select v-model="site" style="width:150px" :disabled="busy" @change="load">
          <el-option v-for="s in sites" :key="s.value" :label="s.label" :value="s.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="对账快照">
        <SnapshotPicker v-model="snapshot" :site="site" placeholder="最新快照" @update:model-value="clearDetail" />
      </el-form-item>
    </el-form>
    <div v-loading="busy">
      <el-table :data="books" border max-height="260">
        <el-table-column prop="warehouse_code" label="仓库编码" />
        <el-table-column prop="warehouse_name" label="名称" />
        <el-table-column label="起点"><template #default="{row}">{{ row.opening_snapshot_id ? '快照 #' + row.opening_snapshot_id : '从零开始' }}</template></el-table-column>
        <el-table-column prop="calculated_at" label="上次更新（北京时间）" min-width="180" />
        <el-table-column prop="issue_count" label="待核项" width="90" />
        <el-table-column label="操作" width="190">
          <template #default="{row}">
            <el-button link type="primary" v-hasPermi="['noon:inventory:ledger:list']" @click="compare(row)">对账</el-button>
            <el-button link type="primary" v-hasPermi="['noon:masterdata:warehouse:save']" @click="refresh(row)">更新</el-button>
            <el-button link type="danger" v-hasPermi="['noon:masterdata:warehouse:status']" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template v-if="detail">
        <h3>{{ detail.code }} · {{ detail.snapshotId ? '快照 #' + detail.snapshotId + ' · ' + new Date(detail.capturedAt).toLocaleString() : '暂无快照' }}</h3>
        <el-alert type="info" :closable="false" title="差异为上次更新的账本数量减快照可售。历史快照可能有时间差，未匹配按零展示，需核对。" />
        <details v-if="detail.issues.length"><summary>待核 {{ detail.issues.length }} 项，结果可能不完整</summary>
          <div style="max-height:150px;overflow:auto"><div v-for="(issue,i) in detail.issues" :key="i">{{ issue }}</div></div>
        </details>
        <el-input v-model="search" clearable placeholder="搜索 Partner SKU" style="width:240px;margin:12px 0" @input="page=1" />
        <el-table :data="filtered.slice((page-1)*50,page*50)" border max-height="320">
          <el-table-column prop="sku" label="Partner SKU" />
          <el-table-column prop="quantity" label="账本数量" />
          <el-table-column prop="platform" label="快照可售" />
          <el-table-column prop="difference" label="差异" />
          <el-table-column label="核对"><template #default="{row}">{{ !row.matched ? '快照未匹配' : row.difference ? '有差异' : '一致' }}</template></el-table-column>
        </el-table>
        <el-pagination v-model:current-page="page" :page-size="50" :total="filtered.length" layout="total,prev,pager,next" />
      </template>
    </div>
  </el-dialog>
</template>
<script setup>
import SnapshotPicker from './SnapshotPicker.vue'
import { bookApi } from '@/api/noon/masterdata/warehouse'
const props = defineProps({ sites: Array })
const emit = defineEmits(['changed'])
const { proxy } = getCurrentInstance()
const visible = ref(false), busy = ref(false), site = ref(), snapshot = ref()
const books = ref([]), detail = ref(), page = ref(1), search = ref('')
const filtered = computed(() => detail.value.rows.filter(r => r.sku.toLowerCase().includes(search.value.toLowerCase())))
let version = 0
function clearDetail() {
  version++
  detail.value = null
  page.value = 1
  search.value = ''
}
async function load() {
  clearDetail()
  books.value = []
  if (!site.value) return
  const current = site.value
  busy.value = true
  try {
    const res = await bookApi.list(current)
    if (site.value === current) books.value = res.data
  } finally { busy.value = false }
}
async function show(initial, book) {
  site.value = initial || props.sites[0]?.value
  snapshot.value = null
  visible.value = true
  await load()
  if (book) await compare(book)
}
async function compare(row) {
  clearDetail()
  const token = version
  busy.value = true
  try {
    const { data } = await bookApi.compare(row.book_id, snapshot.value)
    if (version === token) detail.value = { ...data, code: row.warehouse_code }
  } finally { busy.value = false }
}
async function refresh(row) {
  busy.value = true
  try {
    await bookApi.refresh(row.book_id)
    await load()
    proxy.$modal.msgSuccess('已更新试算账本')
  } finally { busy.value = false }
}
async function remove(row) {
  await proxy.$modal.confirm('删除 ' + site.value + ' 实收仓“' + row.warehouse_code + '”及其试算记录？平台原始数据将保留。')
  busy.value = true
  try {
    await bookApi.remove(row.book_id)
    emit('changed')
    await load()
  } finally { busy.value = false }
}
defineExpose({ show })
</script>
