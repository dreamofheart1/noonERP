<template>
  <div class="app-container">
  <el-alert :title="`当前站点：${siteLabel} · 仓库绑定站点与履约模式；创建后站点/履约模式不可变`" type="info" :closable="false" show-icon style="margin-bottom: 12px" />
  <el-alert title="FBN 官方仓在此仅为系统内部记录（warehouse_type=FBN、is_fbn=1），用于采购直发入仓的库存归属；不代表已在 Noon 平台创建仓库或预约入仓。" type="warning" :closable="false" show-icon style="margin-bottom: 12px" />

    <InventoryBooks ref="bookDialog" :sites="siteOptions" @changed="getList" />
    <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch" label-width="110px">
        <el-form-item label="仓库编码" prop="warehouseCode">
          <el-input v-model="queryParams.warehouseCode" placeholder="请输入仓库编码" clearable style="width:200px" @keyup.enter="handleQuery" />
        </el-form-item>
        <el-form-item label="站点">
          <el-tag type="info" effect="plain">{{ siteLabel }}（顶栏切换）</el-tag>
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
      <el-col :span="1.5"><el-button plain type="primary" @click="bookDialog.show(queryParams.siteCode)">实收账本</el-button></el-col>
      <el-col :span="1.5"><el-button type="primary" plain icon="Plus" @click="handleAdd" v-hasPermi="['noon:masterdata:warehouse:save']">新增</el-button></el-col>
      <el-col :span="1.5"><el-button type="success" plain icon="Edit" :disabled="single" @click="handleUpdate" v-hasPermi="['noon:masterdata:warehouse:save']">修改</el-button></el-col>
      <el-col :span="1.5"><el-button type="warning" plain icon="Close" :disabled="single" @click="handleDisable" v-hasPermi="['noon:masterdata:warehouse:status']">停用</el-button></el-col>
      <el-col :span="1.5"><el-button type="primary" plain icon="Check" :disabled="single" @click="handleEnable" v-hasPermi="['noon:masterdata:warehouse:status']">启用</el-button></el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList" />
    </el-row>
    <el-table v-loading="loading" :data="warehouseList" @selection-change="handleSelectionChange" border>
      <el-table-column type="selection" width="55" align="center" />
      <el-table-column label="ID" align="center" prop="id" width="80" />
      <el-table-column label="仓库编码" align="center" prop="warehouseCode" show-overflow-tooltip />
      <el-table-column label="站点" align="center" prop="siteCode">
        <template #default="scope">{{ { AE:'AE', SA:'SA' }[scope.row.siteCode] || scope.row.siteCode }}</template>
      </el-table-column>
      <el-table-column label="仓库名称" align="center" prop="warehouseName" show-overflow-tooltip />
      <el-table-column label="仓库类型" align="center" prop="warehouseType">
        <template #default="scope">{{ { LOCAL:'本地仓', TRANSIT:'中转仓', FBN:'FBN', '3PL':'三方仓' }[scope.row.warehouseType] || scope.row.warehouseType }}</template>
      </el-table-column>
      <el-table-column label="履约模式" align="center" prop="fulfillmentMode">
        <template #default="scope">{{ { FBN:'FBN', GLOBAL:'GLOBAL', FBP:'FBP' }[scope.row.fulfillmentMode] || scope.row.fulfillmentMode }}</template>
      </el-table-column>
      <el-table-column label="是否FBN" align="center" prop="isFbn">
        <template #default="scope">{{ { true:'是', false:'否' }[scope.row.isFbn] || scope.row.isFbn }}</template>
      </el-table-column>
      <el-table-column label="状态" align="center" prop="status">
        <template #default="scope">
          <el-tag :type="scope.row.status === 'ACTIVE' ? 'success' : 'info'">{{ scope.row.status === 'ACTIVE' ? '启用' : '停用' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" align="center" class-name="small-padding fixed-width" width="300">
        <template #default="scope">
          <el-button link type="primary" @click="viewStock(scope.row)" v-hasPermi="['noon:inventory:ledger:list']">查看库存</el-button>
          <el-button link type="danger" @click="handleDelete(scope.row)" v-hasPermi="['noon:masterdata:warehouse:status']">删除</el-button>
          <el-button link type="primary" icon="Edit" @click="handleUpdate(scope.row)" v-hasPermi="['noon:masterdata:warehouse:save']">修改</el-button>
          <el-button link type="warning" icon="Close" @click="handleStatus(scope.row, 'INACTIVE')" v-if="scope.row.status === 'ACTIVE'" v-hasPermi="['noon:masterdata:warehouse:status']">停用</el-button>
          <el-button link type="primary" icon="Check" @click="handleStatus(scope.row, 'ACTIVE')" v-if="scope.row.status === 'INACTIVE'" v-hasPermi="['noon:masterdata:warehouse:status']">启用</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit" @update:limit="queryParams.pageNum = 1" @pagination="getList" />
    <el-dialog :title="title" v-model="open" width="600px" append-to-body>
      <el-form ref="warehouseRef" :model="form" :rules="rules" label-width="110px">
      <el-form-item v-if="!form.id" label="创建用途">
        <el-radio-group v-model="createKind"><el-radio value="ordinary">普通仓库</el-radio><el-radio value="noon">Noon 实收仓</el-radio></el-radio-group>
      </el-form-item>
      <template v-if="!form.id && createKind === 'noon'">
        <el-form-item label="站点" prop="siteCode"><el-select v-model="form.siteCode" placeholder="请选择站点" style="width:100%"><el-option v-for="s in siteOptions" :key="s.value" :label="s.label" :value="s.value" /></el-select></el-form-item>
        <el-form-item label="建账起点"><el-radio-group v-model="openingMode"><el-radio value="zero">从零开始</el-radio><el-radio value="snapshot">选择库存快照</el-radio></el-radio-group></el-form-item>
        <el-form-item label="仓库编码" prop="warehouseCode"><el-input v-model="form.warehouseCode" maxlength="64" /></el-form-item>
        <el-form-item label="仓库名称"><el-input v-model="form.warehouseName" maxlength="256" /></el-form-item>
        <el-form-item v-if="openingMode === 'snapshot'" label="期初快照">
          <SnapshotPicker v-model="snapshotId" :site="form.siteCode" placeholder="请选择期初快照" />
        </el-form-item>
        <el-alert :closable="false" type="warning" title="建仓后把已确认实收和已送达销售算入本仓库存。无法匹配的商品列为待核，退货及其他调整暂未自动入账。" />
        <el-form-item><el-checkbox v-model="includeRtv">扣除已确认的退仓和销毁数量</el-checkbox></el-form-item>
        <el-form-item v-if="openingMode === 'zero'" style="margin-top:16px"><el-button :loading="previewLoading" :disabled="form.siteCode !== 'AE'" @click="previewHistory">试算历史数据</el-button></el-form-item>
        <div v-if="preview" class="preview-summary">已入仓 ASN {{ preview.asnCount }} 张 · FBN 已送达 {{ preview.salesCount }} 件 · 待核 {{ preview.issues.length }} 项
          <el-alert type="info" :closable="false" title="仅供核对：按正常实收减去已送达试算，尚未计入退货或其他库存调整，不会创建仓库或修改库存。" />
          <el-table v-if="preview.issues.length" :data="preview.issues" border max-height="180"><el-table-column label="ASN" prop="asn" width="170" /><el-table-column label="待核内容" prop="message" /></el-table>
          <el-table :data="preview.rows" border max-height="260"><el-table-column label="SKU" prop="partnerSku" /><el-table-column label="正常实收" prop="received" /><el-table-column label="已送达" prop="delivered" /><el-table-column label="试算数量" prop="estimated" /></el-table>
        </div>
      </template>
      <template v-else>
      <el-form-item label="仓库编码" prop="warehouseCode">
        <el-input v-model="form.warehouseCode" placeholder="请输入仓库编码" />
      </el-form-item>
      <el-form-item label="站点" prop="siteCode">
        <el-select v-model="form.siteCode" placeholder="请选择授权站点" style="width:100%">
          <el-option v-for="s in siteOptions" :key="s.value" :label="s.label" :value="s.value" />
        </el-select>
      </el-form-item>
      <el-form-item label="仓库名称" prop="warehouseName">
        <el-input v-model="form.warehouseName" placeholder="请输入仓库名称" />
      </el-form-item>
      <el-form-item label="仓库类型" prop="warehouseType">
        <el-select v-model="form.warehouseType" placeholder="请选择仓库类型" style="width:100%">
          <el-option label="本地仓" value="LOCAL" />
          <el-option label="中转仓" value="TRANSIT" />
          <el-option label="FBN" value="FBN" />
          <el-option label="三方仓" value="3PL" />
        </el-select>
      </el-form-item>
      <el-form-item label="履约模式" prop="fulfillmentMode">
        <el-select v-model="form.fulfillmentMode" placeholder="请选择履约模式" style="width:100%">
          <el-option label="FBN" value="FBN" />
          <el-option label="GLOBAL" value="GLOBAL" />
          <el-option label="FBP" value="FBP" />
        </el-select>
      </el-form-item>
      <el-form-item label="是否FBN" prop="isFbn">
        <el-select v-model="form.isFbn" placeholder="请选择是否FBN" style="width:100%">
          <el-option label="是" value="true" />
          <el-option label="否" value="false" />
        </el-select>
      </el-form-item>
      <el-form-item label="状态" prop="status">
        <el-select v-model="form.status" placeholder="请选择状态" style="width:100%">
          <el-option label="启用" value="ACTIVE" />
          <el-option label="停用" value="INACTIVE" />
        </el-select>
      </el-form-item>
      </template>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :loading="creating" @click="submitForm">确 定</el-button>
          <el-button @click="cancel">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="Warehouse">
import { useRouter } from "vue-router"
import { useSiteScope } from "@/composables/useSiteScope"
import InventoryBooks from './InventoryBooks.vue'
import SnapshotPicker from './SnapshotPicker.vue'
const bookDialog = ref(), snapshotId = ref(), creating = ref(false), includeRtv = ref(false)
import { bookApi, listWarehouse, getWarehouse, addWarehouse, updateWarehouse, changeWarehouseStatus, deleteWarehouse } from "@/api/noon/masterdata/warehouse"
import { previewNoonHistory } from "@/api/noon/sellerlab"
const { proxy } = getCurrentInstance()
const router = useRouter()
async function findInventoryBook(row) {
  if (!row.isFbn) return
  const { data } = await bookApi.list(row.siteCode)
  return data.find(book => String(book.warehouse_id) === String(row.id))
}
function viewStock(row) {
  router.push(`/noon-masterdata/warehouse-stock/${row.id}`)
}
const warehouseList = ref([])
const open = ref(false)
const loading = ref(true)
const showSearch = ref(true)
const ids = ref([])
const single = ref(true)
const total = ref(0)
const title = ref("")
const createKind=ref('ordinary'), openingMode=ref('zero'), previewLoading=ref(false), preview=ref(null)
async function previewHistory() {
  if(form.value.siteCode !== 'AE')return
  previewLoading.value=true;preview.value=null
  const site=form.value.siteCode
  try {const res=await previewNoonHistory(site);if(open.value && form.value.siteCode===site && createKind.value==='noon' && openingMode.value==='zero')preview.value=res.data} finally {previewLoading.value=false}
}
const data = reactive({
  form: {},
  queryParams: { pageNum: 1, limit: 10,
    warehouseCode: null,
    siteCode: null,
    status: null,
  },
  rules: {
    warehouseCode: [{ required: true, message: '仓库编码不能为空', trigger: 'blur' }],
    siteCode: [{ required: true, message: '站点不能为空', trigger: 'blur' }],
    warehouseType: [{ required: true, message: '仓库类型不能为空', trigger: 'blur' }],
    fulfillmentMode: [{ required: true, message: '履约模式不能为空', trigger: 'blur' }],
    status: [{ required: true, message: '状态不能为空', trigger: 'blur' }],
  }
})
const { queryParams, form, rules } = toRefs(data)
watch(() => [form.value.siteCode, openingMode.value, createKind.value], () => { preview.value=null; snapshotId.value=null })
const { siteFilter, siteLabel, siteOptions } = useSiteScope(() => {
  queryParams.value.siteCode = siteFilter.value || null
  queryParams.value.pageNum = 1
  getList()
})
queryParams.value.siteCode = siteFilter.value || null
function getList() {
  loading.value = true
  const { pageNum, ...rest } = queryParams.value
  const params = { ...rest, offset: (pageNum - 1) * queryParams.value.limit }
  params.siteCode = siteFilter.value || undefined
  listWarehouse(params).then(res => {
    const payload = res.data || {}
    warehouseList.value = Array.isArray(payload.rows) ? payload.rows : []
    total.value = Number(payload.total || 0)
    loading.value = false
  }).catch(() => { loading.value = false })
}
function cancel() { open.value = false; reset() }
function reset() {
  proxy.resetForm("warehouseRef")
  createKind.value='ordinary';openingMode.value='zero';preview.value=null
  form.value = {
    warehouseCode: null,
    // 新增默认站点取当前站点；ALL 时留空，必须由用户选择（仓库站点创建后不可变）
    siteCode: siteFilter.value || null,
    warehouseName: null,
    warehouseType: null,
    fulfillmentMode: null,
    isFbn: null,
    status: null,
  }
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function resetQuery() { proxy.resetForm("queryRef"); handleQuery() }
function handleSelectionChange(sel) { ids.value = sel.map(i => i.id); single.value = sel.length !== 1 }
function handleAdd() { reset(); includeRtv.value = false; open.value = true; title.value = "添加仓库" }
function handleUpdate(row) {
  reset()
  const _id = row.id || ids.value[0]
  getWarehouse(_id).then(res => { form.value = res.data || {}; open.value = true; title.value = "修改仓库" })
}
function submitForm() {
  proxy.$refs["warehouseRef"].validate(valid => {
    if (!valid) return
    if (!form.value.id && createKind.value === 'noon') {
      if (creating.value) return
      const { siteCode, warehouseCode, warehouseName } = form.value
      const snapshotRunId = openingMode.value === 'snapshot' ? snapshotId.value : null
      if (openingMode.value === 'snapshot' && !snapshotRunId) return proxy.$modal.msgWarning('请选择期初快照')
      creating.value = true
      bookApi.create({ siteCode, warehouseCode, warehouseName, snapshotRunId, includeRtv: includeRtv.value, openingMode: openingMode.value.toUpperCase() })
        .then(() => {
          open.value = false
          getList()
          proxy.$modal.msgSuccess("仓库创建成功")
        }).finally(() => { creating.value = false })
      return
    }
    const op = form.value.id != null ? updateWarehouse(form.value.id, form.value) : addWarehouse(form.value)
    op.then(() => { proxy.$modal.msgSuccess("操作成功"); open.value = false; getList() })
  })
}
function handleStatus(row, status) {
  changeWarehouseStatus(row.id, status).then(() => { proxy.$modal.msgSuccess("操作成功"); getList() })
}
async function handleDelete(row) {
  const book = await findInventoryBook(row)
  const name = row.warehouseName || row.warehouseCode
  const message = book ? `确定删除实收仓“${name}”及其全部账本库存和明细？` : `确定删除仓库“${name}”？`
  try {
    await proxy.$modal.confirm(message)
  } catch {
    return
  }
  if (book) await bookApi.remove(book.book_id)
  else await deleteWarehouse(row.id)
  proxy.$modal.msgSuccess("已删除")
  getList()
}
function handleDisable() { const id = ids.value[0]; if (id) changeWarehouseStatus(id, 'INACTIVE').then(() => { proxy.$modal.msgSuccess("已停用"); getList() }) }
function handleEnable() { const id = ids.value[0]; if (id) changeWarehouseStatus(id, 'ACTIVE').then(() => { proxy.$modal.msgSuccess("已启用"); getList() }) }
getList()
</script>
