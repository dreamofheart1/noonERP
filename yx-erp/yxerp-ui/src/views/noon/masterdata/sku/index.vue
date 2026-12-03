<template>
  <div class="app-container">
  <el-alert title="全局主数据：本页不随顶栏站点切换过滤（站点为记录属性）；站点级数据权限仍由服务端 SiteAuthGuard 控制。" type="info" :closable="false" show-icon style="margin-bottom: 12px" />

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
      <el-col :span="1.5"><NoonSyncButton @completed="getList" v-hasPermi="['noon:masterdata:sku:save']" /></el-col>
      <el-col :span="1.5"><el-button plain icon="Sort" @click="openSort" v-hasPermi="['noon:masterdata:sku:save']">排序设置</el-button></el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList" />
    </el-row>
    <el-table v-loading="loading" :data="skuList" @selection-change="handleSelectionChange" border>
      <el-table-column type="selection" width="55" align="center" />
      <el-table-column label="商品图" align="center" width="100">
        <template #default="scope">
          <el-image v-if="scope.row.imageUrl" :src="scope.row.imageUrl" :preview-src-list="[scope.row.imageUrl]"
            fit="cover" style="width:56px;height:56px;border-radius:4px">
            <template #error><div class="image-empty">暂无图片</div></template>
          </el-image>
          <span v-else class="image-empty">暂无图片</span>
        </template>
      </el-table-column>
      <el-table-column label="SKU编码" align="center" prop="skuCode" show-overflow-tooltip />
      <el-table-column label="SPU编码" align="center" prop="spuId" show-overflow-tooltip />
      <el-table-column label="英文名" align="center" prop="nameEn" show-overflow-tooltip />
      <el-table-column label="Noon类目码" align="center" prop="categoryCode" show-overflow-tooltip />
      <el-table-column label="原产国" align="center" prop="originCountry" show-overflow-tooltip />
      <el-table-column label="品牌" align="center" prop="brand" show-overflow-tooltip />
      <el-table-column label="状态" align="center" prop="status">
        <template #default="scope">
          <el-tag :type="scope.row.status === 'ACTIVE' ? 'success' : 'info'">{{ scope.row.status === 'ACTIVE' ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" align="center" class-name="small-padding fixed-width" width="260">
        <template #default="scope">
          <el-button link type="success" icon="ShoppingCart" @click="toPurchaseOrder(scope.row)" v-if="scope.row.status === 'ACTIVE'" v-hasPermi="['noon:purchasing:order:add']">转采购</el-button>
          <el-button link type="primary" icon="Edit" @click="handleUpdate(scope.row)" v-hasPermi="['noon:masterdata:sku:save']">修改</el-button>
          <el-button link type="warning" icon="Close" @click="handleStatus(scope.row, 'INACTIVE')" v-if="scope.row.status === 'ACTIVE'" v-hasPermi="['noon:masterdata:sku:status']">停用</el-button>
          <el-button link type="primary" icon="Check" @click="handleStatus(scope.row, 'ACTIVE')" v-if="scope.row.status === 'INACTIVE'" v-hasPermi="['noon:masterdata:sku:status']">启用</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit" @update:limit="queryParams.pageNum = 1" @pagination="getList" />
    <el-dialog v-model="sortOpen" title="SKU 排序设置" width="min(1100px, 94vw)" append-to-body :close-on-click-modal="false" :before-close="closeSort">
      <div style="margin-bottom:12px;color:#606266">序号越小越靠前；留空的商品按原顺序排列。可跨页调整，最后一起保存。</div>
      <el-input v-model="sortSearch" placeholder="搜索 SKU 编码" clearable style="width:240px;margin-bottom:12px" @keyup.enter="searchSort" @clear="searchSort" />
      <el-button icon="Search" @click="searchSort">搜索</el-button>
      <el-table :data="sortRows" v-loading="sortLoading" height="min(65vh, 650px)" border>
        <el-table-column label="商品图" width="85" align="center">
          <template #default="scope">
            <el-image v-if="scope.row.imageUrl" :src="scope.row.imageUrl" :preview-src-list="[scope.row.imageUrl]" fit="cover" style="width:56px;height:56px;border-radius:4px">
              <template #error><div class="image-empty">暂无图片</div></template>
            </el-image>
            <div v-else class="image-empty">暂无图片</div>
          </template>
        </el-table-column>
        <el-table-column label="SKU编码" prop="skuCode" min-width="160" show-overflow-tooltip />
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
import { listSku, getSku, addSku, updateSku, changeSkuStatus, updateSkuSort } from "@/api/noon/masterdata/sku"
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
function markSort(row) { sortEdits[row.id] = { id: row.id, sortOrder: row.sortOrder ?? null } }
async function loadSort() {
  sortLoading.value = true
  try {
    const res = await listSku({ offset: (sortPage.value - 1) * sortLimit.value, limit: sortLimit.value, skuCode: sortSearch.value || undefined })
    const data = res.data || {}; sortTotal.value = Number(data.total || 0)
    sortRows.value = (data.rows || []).map(row => ({ ...row, sortOrder: sortEdits[row.id]?.sortOrder ?? (row.id in sortEdits ? null : row.sortOrder) }))
  } finally { sortLoading.value = false }
}
function searchSort() { sortPage.value = 1; loadSort() }
async function saveSort() {
  const edits = Object.values(sortEdits)
  if (!edits.length) { sortOpen.value = false; return }
  if (edits.length > 200) { proxy.$modal.msgWarning('一次最多保存 200 条，请分批保存'); return }
  sortSaving.value = true
  try { await updateSkuSort(edits); clearSortEdits(); sortOpen.value = false; queryParams.value.pageNum = 1; getList(); proxy.$modal.msgSuccess('排序已保存') }
  finally { sortSaving.value = false }
}
const skuList = ref([])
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
  const { pageNum, ...rest } = queryParams.value
  const params = { ...rest, offset: (pageNum - 1) * queryParams.value.limit }
  listSku(params).then(res => {
    const payload = res.data || {}
    skuList.value = Array.isArray(payload.rows) ? payload.rows : []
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
function handleSelectionChange(sel) { ids.value = sel.map(i => i.id); single.value = sel.length !== 1 }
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
