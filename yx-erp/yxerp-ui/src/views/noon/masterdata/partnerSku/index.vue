<template>
  <div class="app-container">


    <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch" label-width="110px">
        <el-form-item label="Partner SKU" prop="partnerSku">
          <el-input v-model="queryParams.partnerSku" placeholder="请输入Partner SKU" clearable style="width:200px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="SKU ID" prop="skuId">
          <el-input v-model="queryParams.skuId" placeholder="请输入SKU ID" clearable style="width:200px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-select v-model="queryParams.status" placeholder="请选择状态" clearable style="width:200px">
          <el-option label="启用" value="ACTIVE" />
          <el-option label="停用" value="INACTIVE" />
          </el-select>
        </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>
    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5"><el-button type="primary" plain icon="Plus" @click="handleAdd" v-hasPermi="['noon:masterdata:partnerSku:save']">新增</el-button></el-col>
      <el-col :span="1.5"><el-button type="success" plain icon="Edit" :disabled="single" @click="handleUpdate" v-hasPermi="['noon:masterdata:partnerSku:save']">修改</el-button></el-col>
      <el-col :span="1.5"><el-button type="warning" plain icon="Close" :disabled="single" @click="handleDisable" v-hasPermi="['noon:masterdata:partnerSku:status']">停用</el-button></el-col>
      <el-col :span="1.5"><el-button type="primary" plain icon="Check" :disabled="single" @click="handleEnable" v-hasPermi="['noon:masterdata:partnerSku:status']">启用</el-button></el-col>
      <el-col :span="1.5">
        <el-select v-model="pageSite" aria-label="数量及同步站点" style="width:136px">
          <el-option label="全部站点" value="ALL" />
          <el-option v-for="site in siteOptions" :key="site.value" :label="site.label" :value="site.value" />
        </el-select>
      </el-col>
      <el-col :span="1.5"><NoonSyncButton :scope="pageSite" @completed="getList" v-hasPermi="['noon:masterdata:sku:save']" /></el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList" />
    </el-row>
    <el-table row-key="id" :expand-row-keys="expandedIds" v-loading="loading" :data="partnerSkuList" @selection-change="handleSelectionChange" @expand-change="handleExpandChange" border>
      <el-table-column type="expand">
        <template #default="props">
          <div class="expand-panel">
            <div v-if="!quantityMap[props.row.id]" class="expand-loading">正在加载数量分布…</div>
            <el-alert v-else-if="quantityMap[props.row.id].error" type="warning" :closable="false" title="数量分布加载失败，请收起后重试" />
            <template v-else>
              <table class="distribution">
                <thead><tr>
                  <th>站点</th>
                  <th v-for="col in columns" :key="col.key">{{ col.label }}</th>
                  <th>官方仓快照时间</th>
                </tr></thead>
                <tbody>
                  <tr v-for="item in quantityMap[props.row.id].rows" :key="item.siteCode">
                    <th>{{ item.name }}</th>
                    <td v-for="col in columns" :key="col.key">
                      <el-popover v-if="item.details[col.key]?.docs?.length" placement="top" :width="300" trigger="hover">
                        <template #reference><span class="doc-count">{{ item[col.key] }}</span></template>
                        <div>{{ item.details[col.key].source }}</div>
                        <div v-for="(doc,i) in item.details[col.key].docs" :key="i">{{ doc.docNo }} · {{ doc.qty }} 件</div>
                      </el-popover>
                      <template v-else>{{ item[col.key] }}</template>
                    </td>
                    <td>{{ item.time }}</td>
                  </tr>
                </tbody>
              </table>
              <div class="stage-guide">采购、运输和本地仓按系统 SKU 统计，悬停蓝色数字可查看单据。官方仓按 Partner SKU 取各站最新快照，缺失按 0 计算。</div>
              <div v-for="note in quantityMap[props.row.id].notes" :key="note" class="pending-box">{{ note }}</div>
            </template>
          </div>
        </template>
      </el-table-column>
      <el-table-column type="selection" width="55" align="center" />
      <el-table-column label="商品图" align="center" width="100">
        <template #default="scope">
          <el-image v-if="scope.row.imageUrl" :src="scope.row.imageUrl" :preview-src-list="[scope.row.imageUrl]"
            preview-teleported fit="cover" style="width:56px;height:56px;border-radius:4px">
            <template #error><div class="image-empty">暂无图片</div></template>
          </el-image>
          <span v-else class="image-empty">暂无图片</span>
        </template>
      </el-table-column>
      <el-table-column label="Partner SKU" align="center" prop="partnerSku" show-overflow-tooltip />
      <el-table-column label="适用站点" align="center" prop="siteCode">
        <template #default="scope">{{ { AE:'AE', SA:'SA', SHARED:'AE / SA 共用' }[scope.row.siteCode] || scope.row.siteCode }}</template>
      </el-table-column>
      <el-table-column label="业务模式" align="center" prop="businessModel" show-overflow-tooltip />
      <el-table-column label="条形码" align="center" prop="barcode" show-overflow-tooltip />
      <el-table-column label="Noon SKU" align="center" prop="noonSku" show-overflow-tooltip />
      <el-table-column label="同步时间" align="center" prop="syncedAt" width="170" />
      <el-table-column label="状态" align="center" prop="status">
        <template #default="scope">
          <el-tag :type="scope.row.status === 'ACTIVE' ? 'success' : 'info'">{{ scope.row.status === 'ACTIVE' ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" align="center" class-name="small-padding fixed-width" width="245">
        <template #default="scope">
          <el-button link type="primary" icon="Printer" @click="labelPrint.open(scope.row)">打印标签</el-button>
          <el-button link type="primary" icon="Edit" @click="handleUpdate(scope.row)" v-hasPermi="['noon:masterdata:partnerSku:save']">修改</el-button>
          <el-button link type="warning" icon="Close" @click="handleStatus(scope.row, 'INACTIVE')" v-if="scope.row.status === 'ACTIVE'" v-hasPermi="['noon:masterdata:partnerSku:status']">停用</el-button>
          <el-button link type="primary" icon="Check" @click="handleStatus(scope.row, 'ACTIVE')" v-if="scope.row.status === 'INACTIVE'" v-hasPermi="['noon:masterdata:partnerSku:status']">启用</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit" @update:limit="queryParams.pageNum = 1" @pagination="getList" />
    <LabelPrint ref="labelPrint" />
    <el-dialog :title="title" v-model="open" width="600px" append-to-body>
      <el-form ref="partnerSkuRef" :model="form" :rules="rules" label-width="110px">
      <el-form-item label="Partner SKU" prop="partnerSku">
        <el-input v-model="form.partnerSku" placeholder="请输入Partner SKU" />
      </el-form-item>
      <el-form-item label="SKU ID" prop="skuId">
        <el-input-number v-model="form.skuId" :min="1" :precision="0" style="width:100%" placeholder="请输入SKU ID" />
      </el-form-item>
      <el-form-item label="站点" prop="siteCode">
        <el-select v-model="form.siteCode" :disabled="form.businessModel?.toLowerCase() === 'noon'" placeholder="请选择站点" style="width:100%">
          <el-option label="AE / SA 共用" value="SHARED" />
          <el-option label="AE" value="AE" />
          <el-option label="SA" value="SA" />
        </el-select>
      </el-form-item>
      <el-form-item label="业务模式" prop="businessModel">
        <el-select v-model="form.businessModel" @change="model => form.siteCode = model === 'noon' ? 'SHARED' : 'AE'">
          <el-option v-for="model in ['noon','supermall','Global']" :key="model" :value="model" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="form.siteCode !== 'SHARED'" label="Offer编码"  prop="offerCode">
        <el-input v-model="form.offerCode" placeholder="请输入Offer编码" />
      </el-form-item>
      <el-form-item label="条形码" prop="barcode">
        <el-input v-model="form.barcode" placeholder="请输入条形码" />
      </el-form-item>
      <el-form-item label="状态" prop="status">
        <el-select v-model="form.status" placeholder="请选择状态" style="width:100%">
          <el-option label="启用" value="ACTIVE" />
          <el-option label="停用" value="INACTIVE" />
        </el-select>
      </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitForm">确 定</el-button>
          <el-button @click="cancel">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="PartnerSku">
import { useSiteScope } from '@/composables/useSiteScope'
import NoonSyncButton from "../components/NoonSyncButton.vue"
import LabelPrint from "./components/LabelPrint.vue"
import { listPartnerSku, getPartnerSku, addPartnerSku, updatePartnerSku, changePartnerSkuStatus, getPartnerSkuQuantity } from "@/api/noon/masterdata/partnerSku"
const { proxy } = getCurrentInstance()
const labelPrint = ref(null)
const partnerSkuList = ref([])
const open = ref(false)
const loading = ref(true)
const showSearch = ref(true)
const ids = ref([])
const single = ref(true)
const total = ref(0)
const title = ref("")
const { siteCode, siteOptions } = useSiteScope()
const expandedIds = ref([])
const pageSite = ref(siteCode.value)
const siteFilter = computed(() => pageSite.value === 'ALL' ? null : pageSite.value)
watch(siteCode, site => { pageSite.value = site })
watch(pageSite, () => getList())
const columns = [
  { key: 'PURCHASING', label: '采购中' },
  { key: 'FIRST_LEG_IN_TRANSIT', label: '头程中' },
  { key: 'IN_TRANSIT', label: '送仓中' },
  { key: 'LOCAL_AVAILABLE', label: '本地仓可用' },
  { key: 'saleable', label: '官方仓可售' },
  { key: 'nonSaleable', label: '官方仓不可售' },
  { key: 'officialTotal', label: '官方仓合计' }
]
const quantityMap = reactive({})
const pending = new Map()
async function handleExpandChange(row, expandedRows) {
  expandedIds.value = expandedRows.map(r => r.id)
  const id = row.id
  delete quantityMap[id]
  pending.delete(id)
  if (!expandedRows.some(r => r.id === id)) return
  const token = Symbol()
  pending.set(id, token)
  const sites = row.siteCode !== 'SHARED' ? [row.siteCode] : siteFilter.value ? [siteFilter.value]
    : siteOptions.value.map(option => option.value).filter(code => ['AE','SA'].includes(code))
  try {
    if (!sites.length) throw new Error('没有可用站点')
    const results = await Promise.all(sites.map(site => getPartnerSkuQuantity(id, site)))
    if (pending.get(id) !== token) return
    const notes = []
    const rows = results.map(({ data }) => {
      const { siteCode, officialStock: stock, stages, scopeNote, pendingStages } = data
      const name = { AE: '阿联酋', SA: '沙特' }[siteCode] || siteCode
      const saleable = stock?.saleable ?? 0
      const nonSaleable = stock?.nonSaleable ?? 0
      const time = stock ? String(stock.capturedAt).replace('T',' ').slice(0,19)
        + (stock.saleable == null && stock.nonSaleable == null ? '（无此商品）' : '') : '暂无快照'
      const item = { name, siteCode, time, saleable, nonSaleable, officialTotal: saleable + nonSaleable, details: {} }
      for (const stage of stages) {
        item[stage.stage] = stage.qty
        item.details[stage.stage] = stage
      }
      if (data.sharedMappingCount > 1 || scopeNote.includes('请核对')) notes.push(name + ' · ' + scopeNote)
      for (const issue of pendingStages) notes.push(name + ' · ' + issue.label + ' ' + issue.reason)
      return item
    })
    if (rows.length > 1) {
      const total = { name: '合计', siteCode: 'ALL', time: '', details: {} }
      for (const { key } of columns) total[key] = rows.reduce((sum, item) => sum + item[key], 0)
      rows.push(total)
    }
    quantityMap[id] = { rows, notes }
  } catch {
    if (pending.get(id) === token) quantityMap[id] = { error: true }
  } finally {
    if (pending.get(id) === token) pending.delete(id)
  }
}
const data = reactive({
  form: {},
  queryParams: { pageNum: 1, limit: 10,
    partnerSku: null,
    skuId: null,
    status: null,
  },
  rules: {
    partnerSku: [{ required: true, message: 'Partner SKU不能为空', trigger: 'blur' }],
    skuId: [{ required: true, message: 'SKU ID不能为空', trigger: 'blur' }],
    siteCode: [{ required: true, message: '站点不能为空', trigger: 'blur' }],
    status: [{ required: true, message: '状态不能为空', trigger: 'blur' }],
  }
})
const { queryParams, form, rules } = toRefs(data)
let listRequest = 0
function getList() {
  const request = ++listRequest
  loading.value = true
  const { pageNum, ...rest } = queryParams.value
  const params = { ...rest, siteCode: siteFilter.value, offset: (pageNum - 1) * queryParams.value.limit }
  listPartnerSku(params).then(res => {
    if (request !== listRequest) return
    pending.clear()
    for (const id of Object.keys(quantityMap)) delete quantityMap[id]
    const payload = res.data || {}
    partnerSkuList.value = Array.isArray(payload.rows) ? payload.rows : []
    const expanded = partnerSkuList.value.filter(row => expandedIds.value.includes(row.id))
    expandedIds.value = expanded.map(row => row.id)
    expanded.forEach(row => handleExpandChange(row, expanded))
    total.value = Number(payload.total || 0)
    loading.value = false
  }).catch(() => { if (request === listRequest) { partnerSkuList.value = []; total.value = 0; loading.value = false } })
}
function cancel() { open.value = false; reset() }
function reset() {
  form.value = {
    partnerSku: null,
    skuId: null,
    siteCode: 'SHARED',
    businessModel: 'noon',
    offerCode: null,
    barcode: null,
    status: null,
  }
  proxy.resetForm("partnerSkuRef")
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function resetQuery() { proxy.resetForm("queryRef"); handleQuery() }
function handleSelectionChange(sel) { ids.value = sel.map(i => i.id); single.value = sel.length !== 1 }
function handleAdd() { reset(); open.value = true; title.value = "添加Partner SKU映射" }
function handleUpdate(row) {
  reset()
  const _id = row.id || ids.value[0]
  getPartnerSku(_id).then(res => { form.value = res.data || {}; open.value = true; title.value = "修改Partner SKU映射" })
}
function submitForm() {
  proxy.$refs["partnerSkuRef"].validate(valid => {
    if (!valid) return
    const op = form.value.id != null ? updatePartnerSku(form.value.id, form.value) : addPartnerSku(form.value)
    op.then(() => { proxy.$modal.msgSuccess("操作成功"); open.value = false; getList() })
  })
}
function handleStatus(row, status) {
  changePartnerSkuStatus(row.id, status).then(() => { proxy.$modal.msgSuccess("操作成功"); getList() })
}
function handleDisable() { const id = ids.value[0]; if (id) changePartnerSkuStatus(id, 'INACTIVE').then(() => { proxy.$modal.msgSuccess("已停用"); getList() }) }
function handleEnable() { const id = ids.value[0]; if (id) changePartnerSkuStatus(id, 'ACTIVE').then(() => { proxy.$modal.msgSuccess("已启用"); getList() }) }

getList()
</script>

<style scoped>
.image-empty { width: 56px; height: 56px; line-height: 56px; color: #909399; font-size: 12px; background: #f5f7fa; border-radius: 4px; }
.expand-panel { padding: 8px 20px 16px 56px; }
.expand-loading { color: #909399; font-size: 13px; }
.distribution { width: 100%; border-collapse: collapse; font-size: 13px; }
.distribution th, .distribution td { padding: 10px 6px; text-align: center; border: 1px solid var(--el-border-color-light); }
.distribution thead, .distribution tbody tr:nth-child(3) { background: var(--el-fill-color-light); font-weight: 600; }
.doc-count { color: var(--el-color-primary); cursor: help; border-bottom: 1px dotted; }
.stage-guide { margin-top: 10px; color: var(--el-text-color-secondary); line-height: 1.6; font-size: 13px; }
.pending-box { margin-top: 12px; padding: 10px 12px; background: #fdf6ec; border-radius: 4px; color: #b88230; font-size: 12px; line-height: 1.8; }
</style>
