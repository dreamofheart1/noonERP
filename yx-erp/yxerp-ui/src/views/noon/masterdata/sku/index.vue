<template>
  <div class="app-container">


    <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch" label-width="110px">
        <el-form-item label="SKU编码" prop="skuCode">
          <el-input v-model="queryParams.skuCode" placeholder="请输入SKU编码" clearable style="width:200px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="英文名" prop="nameEn">
          <el-input v-model="queryParams.nameEn" placeholder="请输入英文名" clearable style="width:200px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="品牌" prop="brand">
          <el-input v-model="queryParams.brand" placeholder="请输入品牌" clearable style="width:200px" @keyup.enter="handleQuery" />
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
      <el-col :span="1.5"><el-button type="primary" plain icon="Plus" @click="handleAdd" v-hasPermi="['noon:masterdata:sku:save']">新增</el-button></el-col>
      <el-col :span="1.5"><el-button type="success" plain icon="Edit" :disabled="single" @click="handleUpdate" v-hasPermi="['noon:masterdata:sku:save']">修改</el-button></el-col>
      <el-col :span="1.5"><el-button type="warning" plain icon="Close" :disabled="single" @click="handleDisable" v-hasPermi="['noon:masterdata:sku:status']">停用</el-button></el-col>
      <el-col :span="1.5"><el-button type="primary" plain icon="Check" :disabled="single" @click="handleEnable" v-hasPermi="['noon:masterdata:sku:status']">启用</el-button></el-col>
      <el-col :span="1.5"><el-button type="danger" plain icon="Delete" :disabled="single || loading" :loading="deleting" @click="handleDelete" v-hasPermi="['noon:masterdata:sku:save']">删除</el-button></el-col>
      <el-col :span="1.5"><NoonSyncButton @completed="getList" v-hasPermi="['noon:masterdata:sku:save']" /></el-col>
      <el-col :span="1.5"><el-button type="primary" plain :disabled="ids.length === 0" @click="openSpu" v-hasPermi="['noon:masterdata:sku:save']">设置 SPU</el-button></el-col>
      <el-col :span="1.5"><el-button plain :disabled="ids.length === 0" @click="removeSpu" v-hasPermi="['noon:masterdata:sku:save']">移出分组</el-button></el-col>
      <el-col :span="1.5"><el-button type="success" plain :disabled="ids.length === 0" @click="purchaseSelected" v-hasPermi="['noon:purchasing:order:add']">所选转采购</el-button></el-col>
      <el-col :span="1.5"><el-button plain icon="Sort" @click="openSort" v-hasPermi="['noon:masterdata:sku:save']">排序设置</el-button></el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList" />
    </el-row>
    <el-table ref="skuTable" v-loading="loading" :data="skuList" row-key="nodeKey" :tree-props="{ children: 'children', checkStrictly: true }" @select="handleTreeSelect" @selection-change="handleSelectionChange" border>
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
      <el-table-column label="SKU / 商品组" align="center" prop="skuCode" show-overflow-tooltip><template #default="scope">{{ scope.row.isGroup ? scope.row.groupName + '（' + scope.row.children.length + ' 个 SKU）' : scope.row.skuCode }}</template></el-table-column>
      <el-table-column label="SPU编码" align="center" prop="spuId" show-overflow-tooltip />
      <el-table-column label="英文名" align="center" prop="nameEn" show-overflow-tooltip />
      <el-table-column label="Noon类目码" align="center" prop="categoryCode" show-overflow-tooltip />
      <el-table-column label="原产国" align="center" prop="originCountry" show-overflow-tooltip />
      <el-table-column label="品牌" align="center" prop="brand" show-overflow-tooltip />
      <el-table-column label="状态" align="center" prop="status">
        <template #default="scope">
          <el-tag v-if="!scope.row.isGroup" :type="scope.row.status === 'ACTIVE' ? 'success' : 'info'">{{ scope.row.status === 'ACTIVE' ? '启用' : '停用' }}</el-tag><span v-else>商品组</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" align="center" class-name="small-padding fixed-width" width="260">
        <template #default="scope">
          <el-button v-if="scope.row.isGroup" link type="success" icon="ShoppingCart" @click="purchaseGroup(scope.row)" v-hasPermi="['noon:purchasing:order:add']">整组转采购</el-button>
          <template v-else>
          <el-button link type="success" icon="ShoppingCart" @click="toPurchaseOrder(scope.row)" v-if="scope.row.status === 'ACTIVE'" v-hasPermi="['noon:purchasing:order:add']">转采购</el-button>
          <el-button link type="primary" icon="Edit" @click="handleUpdate(scope.row)" v-hasPermi="['noon:masterdata:sku:save']">修改</el-button>
          <el-button link type="warning" icon="Close" @click="handleStatus(scope.row, 'INACTIVE')" v-if="scope.row.status === 'ACTIVE'" v-hasPermi="['noon:masterdata:sku:status']">停用</el-button>
          <el-button link type="primary" icon="Check" @click="handleStatus(scope.row, 'ACTIVE')" v-if="scope.row.status === 'INACTIVE'" v-hasPermi="['noon:masterdata:sku:status']">启用</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit" @update:limit="queryParams.pageNum = 1" @pagination="getList" />
    <el-dialog v-model="spuOpen" title="设置商品组（SPU）" width="520px" append-to-body>
      <p>已选择 {{ ids.length }} 个 SKU，设置后仍分别管理库存和采购。</p>
      <el-form label-width="100px">
        <el-form-item label="SPU 编码"><el-select v-model="spuCode" filterable allow-create default-first-option placeholder="选择已有编码或输入新编码" style="width:100%"><el-option v-for="o in spuOptions" :key="o.code" :label="o.name + '（' + o.code + '）'" :value="o.code" /></el-select></el-form-item>
        <el-form-item v-if="!spuOptions.some(o => o.code === spuCode)" label="商品组名称"><el-input v-model="spuName" placeholder="新建时填写，可留空使用编码" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="spuOpen=false">取消</el-button><el-button type="primary" :loading="spuSaving" @click="saveSpu">保存</el-button></template>
    </el-dialog>
    <el-dialog v-model="sortOpen" title="SKU 排序设置" width="min(1100px, 94vw)" append-to-body :close-on-click-modal="false" :before-close="closeSort">
      <div style="margin-bottom:12px;color:#606266">组和未分组商品混排；展开组可设置组内顺序。序号越小越靠前，留空按原顺序排列。</div>
      <el-input v-model="sortSearch" placeholder="搜索 SKU 编码" clearable style="width:240px;margin-bottom:12px" @keyup.enter="searchSort" @clear="searchSort" />
      <el-button icon="Search" @click="searchSort">搜索</el-button>
      <el-table :data="sortRows" v-loading="sortLoading" height="min(65vh, 650px)" row-key="nodeKey" :tree-props="{ children: 'children' }" border>
        <el-table-column label="商品图" width="85" align="center">
          <template #default="scope">
            <el-image v-if="scope.row.imageUrl" :src="scope.row.imageUrl" :preview-src-list="[scope.row.imageUrl]" preview-teleported fit="cover" style="width:56px;height:56px;border-radius:4px">
              <template #error><div class="image-empty">暂无图片</div></template>
            </el-image>
            <div v-else class="image-empty">暂无图片</div>
          </template>
        </el-table-column>
        <el-table-column label="商品组 / SKU" prop="skuCode" min-width="160" show-overflow-tooltip><template #default="scope">{{ scope.row.isGroup ? scope.row.groupName + '（组）' : scope.row.skuCode }}</template></el-table-column>
        <el-table-column label="商品名称" prop="nameEn" min-width="200" show-overflow-tooltip />
        <el-table-column label="排序序号" width="175" align="center"><template #default="scope">
          <el-input-number v-model="scope.row.sortOrder" :min="0" :max="999999" :precision="0" controls-position="right" style="width:135px" @change="markSort(scope.row)" />
        </template></el-table-column>
      </el-table>
      <pagination v-show="sortTotal > 0" :total="sortTotal" v-model:page="sortPage" v-model:limit="sortLimit" @pagination="loadSort" />
      <template #footer><el-button @click="closeSort">关闭</el-button><el-button type="primary" :loading="sortSaving" @click="saveSort">保存排序</el-button></template>
    </el-dialog>
    <el-dialog :title="title" v-model="open" width="600px" append-to-body>
      <el-form ref="skuRef" :model="form" :rules="rules" label-width="110px">
      <el-form-item label="SKU编码" prop="skuCode">
        <el-input v-model="form.skuCode" placeholder="请输入SKU编码" />
      </el-form-item>
      <el-form-item label="SPU编码" prop="spuId">
        <el-input v-model="form.spuId" placeholder="请输入SPU编码" />
      </el-form-item>
      <el-form-item label="英文名" prop="nameEn">
        <el-input v-model="form.nameEn" placeholder="请输入英文名" />
      </el-form-item>
      <el-form-item label="阿拉伯语名" prop="nameAr">
        <el-input v-model="form.nameAr" placeholder="请输入阿拉伯语名" />
      </el-form-item>
      <el-form-item label="Noon类目码" prop="categoryCode">
        <el-input v-model="form.categoryCode" placeholder="请输入Noon类目码" />
      </el-form-item>
      <el-form-item label="HS编码" prop="hsCode">
        <el-input v-model="form.hsCode" placeholder="请输入HS编码" />
      </el-form-item>
      <el-form-item label="原产国" prop="originCountry">
        <el-input v-model="form.originCountry" placeholder="请输入原产国" />
      </el-form-item>
      <el-form-item label="品牌" prop="brand">
        <el-input v-model="form.brand" placeholder="请输入品牌" />
      </el-form-item>
      <el-form-item label="规格JSON" prop="specJson">
        <el-input v-model="form.specJson" placeholder="请输入规格JSON" />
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

<script setup name="Sku">
import NoonSyncButton from "../components/NoonSyncButton.vue"
import { listSkuGroups, listSpuOptions, assignSpu, unassignSpu, updateGroupSort, getSku, addSku, updateSku, changeSkuStatus, deleteSku } from "@/api/noon/masterdata/sku"
import { useRouter } from "vue-router"
const { proxy } = getCurrentInstance()
const router = useRouter()
const sortOpen = ref(false), sortLoading = ref(false), sortSaving = ref(false)
const sortRows = ref([]), sortTotal = ref(0), sortPage = ref(1), sortLimit = ref(20), sortSearch = ref('')
const sortEdits = reactive({})
function clearSortEdits() { Object.keys(sortEdits).forEach(k => delete sortEdits[k]) }
function openSort() { clearSortEdits(); sortPage.value = 1; sortSearch.value = ''; sortOpen.value = true; loadSort() }
function closeSort(done) {
  if (sortSaving.value) return
  const close = () => { clearSortEdits(); sortOpen.value = false; if (typeof done === 'function') done() }
  if (Object.keys(sortEdits).length) proxy.$modal.confirm('还有未保存的排序，确定关闭吗？').then(close).catch(() => {})
  else close()
}
function markSort(row) { sortEdits[row.nodeKey] = row.isGroup ? { code: row.spuId, sortOrder: row.sortOrder ?? null, group: true } : { id: row.id, sortOrder: row.sortOrder ?? null, group: false } }
function renderGroup(g) {
  const children = g.children.map(x => ({ ...x, nodeKey: 'sku:' + x.id, isGroup: false }))
  if (!g.grouped) return children[0]
  return { nodeKey: g.key, isGroup: true, groupName: g.name, spuId: g.code, sortOrder: g.sortOrder, imageUrl: children[0]?.imageUrl, nameEn: g.name, children }
}
function applySortEdits(row) {
  if (row.nodeKey in sortEdits) row.sortOrder = sortEdits[row.nodeKey].sortOrder
  if (row.children) row.children.forEach(applySortEdits)
  return row
}
async function loadSort() {
  sortLoading.value = true
  try {
    const res = await listSkuGroups({ offset: (sortPage.value - 1) * sortLimit.value, limit: sortLimit.value, keyword: sortSearch.value || undefined })
    const data = res.data || {}; sortTotal.value = Number(data.total || 0)
    sortRows.value = (data.rows || []).map(g => applySortEdits(renderGroup(g)))
  } finally { sortLoading.value = false }
}
function searchSort() { sortPage.value = 1; loadSort() }
async function saveSort() {
  const edits = Object.values(sortEdits)
  if (!edits.length) { sortOpen.value = false; return }
  if (edits.length > 200) { proxy.$modal.msgWarning('一次最多保存 200 条，请分批保存'); return }
  sortSaving.value = true
  try { await updateGroupSort({ groups: edits.filter(x => x.group).map(({code,sortOrder}) => ({code,sortOrder})), skus: edits.filter(x => !x.group).map(({id,sortOrder}) => ({id,sortOrder})) }); clearSortEdits(); sortOpen.value = false; queryParams.value.pageNum = 1; getList(); proxy.$modal.msgSuccess('排序已保存') }
  finally { sortSaving.value = false }
}
const spuOpen = ref(false), spuSaving = ref(false), spuCode = ref(''), spuName = ref(''), spuOptions = ref([]), selectedRows = ref([])
async function openSpu() {
  if (!ids.value.length) return
  const res = await listSpuOptions(); spuOptions.value = res.data || []
  spuCode.value = ''; spuName.value = ''; spuOpen.value = true
}
async function saveSpu() {
  const code = spuCode.value.trim()
  if (!code) { proxy.$modal.msgWarning('请选择或输入 SPU 编码'); return }
  const others = selectedRows.value.filter(r => r.spuId && r.spuId !== code)
  if (others.length) {
    try { await proxy.$modal.confirm(`${others.length} 个 SKU 已属于其他商品组，确定调整吗？`) } catch { return }
  }
  spuSaving.value = true
  try { await assignSpu({ ids: ids.value, code, name: spuName.value, overwrite: others.length > 0 }); spuOpen.value = false; proxy.$modal.msgSuccess('商品组已保存'); getList() }
  finally { spuSaving.value = false }
}
async function removeSpu() {
  if (!ids.value.length) return
  try { await proxy.$modal.confirm(`将选中的 ${ids.value.length} 个 SKU 移出商品组？原有 SKU 和排序号保留。`) } catch { return }
  await unassignSpu(ids.value); proxy.$modal.msgSuccess('已移出分组'); getList()
}
function purchaseRows(rows) {
  const active = rows.filter(r => r.status === 'ACTIVE')
  if (active.length !== rows.length) { proxy.$modal.msgWarning('所选商品包含已停用 SKU，请先取消选择'); return }
  const values = [...new Set(active.map(r => r.id))]
  if (!values.length) return
  if (values.length > 100) { proxy.$modal.msgWarning('一次最多选择 100 个 SKU，请分批采购'); return }
  router.push({ path: '/noon-purchasing/order', query: { skuIds: values.join(',') } })
}
function purchaseSelected() { purchaseRows(selectedRows.value) }
function purchaseGroup(group) { purchaseRows(group.children) }
const skuList = ref([])
const skuTable = ref(null)
const open = ref(false)
const loading = ref(true)
const showSearch = ref(true)
const ids = ref([])
const single = ref(true)
const total = ref(0)
const title = ref("")
const data = reactive({
  form: {},
  queryParams: { pageNum: 1, limit: 10,
    skuCode: null,
    nameEn: null,
    brand: null,
    status: null,
  },
  rules: {
    skuCode: [{ required: true, message: 'SKU编码不能为空', trigger: 'blur' }],
    status: [{ required: true, message: '状态不能为空', trigger: 'blur' }],
  }
})
const { queryParams, form, rules } = toRefs(data)
function getList() {
  loading.value = true
  const { pageNum, limit, skuCode, ...rest } = queryParams.value
  const params = { ...rest, keyword: skuCode, limit, offset: (pageNum - 1) * limit }
  listSkuGroups(params).then(res => {
    const payload = res.data || {}
    skuList.value = (payload.rows || []).map(renderGroup)
    total.value = Number(payload.total || 0)
    loading.value = false
  }).catch(() => { loading.value = false })
}
function cancel() { open.value = false; reset() }
function reset() {
  form.value = {
    skuCode: null,
    spuId: null,
    nameEn: null,
    nameAr: null,
    categoryCode: null,
    hsCode: null,
    originCountry: null,
    brand: null,
    specJson: null,
    status: null,
  }
  proxy.resetForm("skuRef")
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function resetQuery() { proxy.resetForm("queryRef"); handleQuery() }
function handleTreeSelect(selection, row) {
  const selected = item => selection.some(x => x.nodeKey === item.nodeKey)
  if (row.isGroup) {
    row.children.forEach(child => skuTable.value.toggleRowSelection(child, selected(row)))
  } else {
    const parent = skuList.value.find(group => group.isGroup && group.children.some(child => child.nodeKey === row.nodeKey))
    if (parent) skuTable.value.toggleRowSelection(parent, parent.children.every(selected))
  }
}
function handleSelectionChange(sel) {
  const unique = new Map()
  sel.filter(row => !row.isGroup).forEach(row => unique.set(row.id, row))
  selectedRows.value = [...unique.values()]; ids.value = [...unique.keys()]; single.value = ids.value.length !== 1
}
const deleting = ref(false)
async function handleDelete() {
  if (deleting.value || selectedRows.value.length !== 1) return
  const { id, skuCode } = selectedRows.value[0]
  try {
    await proxy.$modal.confirm(`确定永久删除 SKU「${skuCode}」吗？删除后无法恢复，已关联业务的商品只能停用。`)
  } catch { return }
  deleting.value = true
  try {
    await deleteSku(id)
    proxy.$modal.msgSuccess("已删除")
    skuTable.value.clearSelection()
    if (skuList.value.length === 1 && queryParams.value.pageNum > 1) queryParams.value.pageNum--
    getList()
  } finally {
    deleting.value = false
  }
}
function handleAdd() { reset(); open.value = true; title.value = "添加SKU" }
function toPurchaseOrder(row) {
  router.push({ path: '/noon-purchasing/order', query: { skuId: row.id } })
}
function handleUpdate(row) {
  reset()
  const _id = row.id || ids.value[0]
  getSku(_id).then(res => { form.value = res.data || {}; open.value = true; title.value = "修改SKU" })
}
function submitForm() {
  proxy.$refs["skuRef"].validate(valid => {
    if (!valid) return
    const op = form.value.id != null ? updateSku(form.value.id, form.value) : addSku(form.value)
    op.then(() => { proxy.$modal.msgSuccess("操作成功"); open.value = false; getList() })
  })
}
function handleStatus(row, status) {
  changeSkuStatus(row.id, status).then(() => { proxy.$modal.msgSuccess("操作成功"); getList() })
}
function handleDisable() { const id = ids.value[0]; if (id) changeSkuStatus(id, 'INACTIVE').then(() => { proxy.$modal.msgSuccess("已停用"); getList() }) }
function handleEnable() { const id = ids.value[0]; if (id) changeSkuStatus(id, 'ACTIVE').then(() => { proxy.$modal.msgSuccess("已启用"); getList() }) }

getList()
</script>

<style scoped>
.image-empty { width: 56px; height: 56px; line-height: 56px; color: #909399; font-size: 12px; background: #f5f7fa; border-radius: 4px; }
</style>
