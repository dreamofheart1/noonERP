<template>
  <div class="app-container">
  <el-alert :title="`当前站点：${siteLabel} · ASN：DRAFT → SEALED → RECEIVED（子批次 SEALED 后为 IN_TRANSIT）；仅 DRAFT 可封单、仅 SEALED 可收货；Slot 预约未实现`" type="info" :closable="false" show-icon style="margin-bottom: 12px" />
  <el-alert title="采购 → 头程运输 → ASN 送仓。ASN 草稿会占用数量，取消草稿可释放占用；系统单不代表已在 Noon 建单。" type="warning" :closable="false" show-icon style="margin-bottom: 12px" />

    <el-form :model="queryParams" ref="queryFormRef" size="small" :inline="true" v-show="showSearch">
      <el-form-item label="站点">
        <el-tag type="info" effect="plain">{{ siteLabel }}（顶栏切换）</el-tag>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>

    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5">
        <el-button type="primary" plain icon="Plus" size="mini" v-hasPermi="['noon:inventory:asn:create']" @click="handleCreate">新建 ASN</el-button>
        <el-button plain icon="Refresh" size="mini" v-hasPermi="['noon:inventory:asn:list']" @click="router.push('/noon-official/asn-list')">同步 Noon ASN</el-button>
      </el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList"></right-toolbar>
    </el-row>

    <el-table v-loading="loading" :data="rows" size="small">
      <el-table-column label="ASN 入仓号" min-width="180" show-overflow-tooltip><template #default="scope">{{ scope.row.platformAsnNr || '未填写' }}</template></el-table-column>
      <el-table-column label="关联头程" prop="firstLegNo" min-width="160" show-overflow-tooltip />
      <el-table-column label="站点" prop="siteCode" width="70" />
      <el-table-column label="FBN 仓" prop="warehouseCode" width="130" />
      <el-table-column label="状态" prop="status" width="100">
        <template #default="scope">
          <el-tag :type="scope.row.status === 'RECEIVED' ? 'success' : (scope.row.status === 'SEALED' ? 'warning' : 'info')">{{ { DRAFT: '草稿', SEALED: '已封单', RECEIVED: '已收货', CANCELLED: '已取消' }[scope.row.status] || scope.row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="行数" prop="itemCount" width="70" />
      <el-table-column label="创建时间" prop="createdAt" width="160" />
      <el-table-column label="操作" align="center" min-width="200" class-name="small-padding fixed-width">
        <template #default="scope">
          <el-button link type="primary" size="mini" v-hasPermi="['noon:inventory:asn:list']" @click="handleDetail(scope.row)">详情</el-button>
          <el-button link type="danger" size="mini" v-if="scope.row.status === 'DRAFT'" v-hasPermi="['noon:inventory:asn:create']" @click="handleCancel(scope.row)">取消草稿</el-button>
          <el-button link type="warning" size="mini" v-if="scope.row.status === 'DRAFT'" v-hasPermi="['noon:inventory:asn:seal']" @click="handleSeal(scope.row)">封单发运</el-button>
          <el-button link type="success" size="mini" v-if="scope.row.status === 'SEALED'" v-hasPermi="['noon:inventory:asn:receive']" @click="handleReceive(scope.row)">收货登记</el-button>
        </template>
      </el-table-column>
    </el-table>

    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.pageSize" @pagination="getList" />

    <!-- 新建 ASN 弹窗 -->
    <el-dialog title="新建 ASN" v-model="createOpen" width="1100px" top="4vh" class="asn-create-dialog" append-to-body>
      <el-form ref="createFormRef" :model="createForm" label-width="100px" size="small">
        <el-form-item label="站点" required>
          <el-select v-model="createForm.siteCode" placeholder="请选择授权站点" style="width: 100%" @change="onCreateSiteChange">
            <el-option v-for="s in siteOptions" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="ASN 入仓号">
          <el-input v-model="createForm.platformAsnNr" maxlength="128" placeholder="填写 Noon 平台 ASN 号（可选）" />
          <div style="font-size:12px;color:#909399">这是 Noon 平台的 ASN 号；仅记录编号，不会在 Noon 创建单据。</div>
        </el-form-item>
        <el-form-item v-if="createForm.sourceMode === 'DIRECT_PURCHASE'" label="头程单" required>
          <el-select v-model="createForm.firstLegId" filterable clearable :loading="firstLegLoading" placeholder="请选择已到海外的头程单" style="width:100%" @change="onFirstLegChange">
            <el-option v-for="f in firstLegOptions" :key="f.id" :label="f.shipment_no" :value="f.id" />
          </el-select>
          <div style="font-size:12px;color:#909399">只显示同站点已到海外的头程；只带出已登记采购收货且仍可安排的商品。</div>
        </el-form-item>
        <el-form-item label="明细行">
          <el-table :data="createForm.lines" size="mini">
            <el-table-column label="图片" width="76" align="center"><template #default="s"><el-image v-if="s.row.imageUrl" :src="s.row.imageUrl" :preview-src-list="[s.row.imageUrl]" preview-teleported fit="contain" style="width:48px;height:48px"><template #error>暂无</template></el-image><span v-else>暂无</span></template></el-table-column>
            <el-table-column :label="createForm.sourceMode === 'DIRECT_PURCHASE' ? '采购明细（已收货）' : 'SKU ID'" :min-width="createForm.sourceMode === 'DIRECT_PURCHASE' ? 240 : 110">
              <template #default="s">
                <el-select v-if="createForm.sourceMode === 'DIRECT_PURCHASE'" v-model="s.row.purOrderItemId"
                           filterable placeholder="选择采购单明细" style="width:100%" @change="onPoItemChange(s.row)">
                  <el-option v-for="opt in poItemOptions" :key="opt.id" :label="opt.label" :value="opt.id" />
                </el-select>
                <el-input v-else v-model.number="s.row.skuId" type="number" placeholder="skuId" />
              </template>
            </el-table-column>
            <el-table-column v-if="createForm.sourceMode === 'LOCAL_BATCH'" label="源批次号" min-width="150">
              <template #default="s"><el-input v-model="s.row.batchNo" placeholder="本地仓 OPEN 批次" /></template>
            </el-table-column>
            <el-table-column v-if="createForm.sourceMode === 'DIRECT_PURCHASE'" label="SKU" min-width="130">
              <template #default="s"><span>{{ s.row.skuCode || '—' }}</span></template>
            </el-table-column>
            <el-table-column label="发运量" width="110">
              <template #default="s"><el-input v-model.number="s.row.qtyShipped" type="number" placeholder=">0" /></template>
            </el-table-column>
            <el-table-column width="60">
              <template #default="s"><el-button link type="danger" @click="createForm.lines.splice(s.$index,1)">删</el-button></template>
            </el-table-column>
          </el-table>
          <el-button size="mini" icon="Plus" @click="addLine" style="margin-top: 6px">加一行</el-button>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button @click="createOpen = false">取 消</el-button>
          <el-button type="primary" :loading="submitting" @click="submitCreate">确 定</el-button>
        </div>
      </template>
    </el-dialog>

    <!-- 封单弹窗 -->
    <el-dialog title="封单发运" v-model="sealOpen" width="440px" append-to-body>
      <el-alert type="info" :closable="false" title="封单将生成在途子批次。本地仓模式另会扣减源仓可用；采购直发模式无源仓、不扣减，仅增加 FBN 仓在途。请确认货已实际发运。" />
      <div style="margin-top: 12px">ASN 入仓号：{{ sealTarget?.platformAsnNr || '未填写' }}</div>
      <template #footer>
        <el-button @click="sealOpen = false">取 消</el-button>
        <el-button type="warning" :loading="submitting" @click="doSeal">确认封单</el-button>
      </template>
    </el-dialog>

    <!-- 收货弹窗 -->
    <el-dialog title="收货登记" v-model="receiveOpen" width="900px" append-to-body>
      <el-form ref="receiveFormRef" :model="receiveForm" label-width="90px" size="small">
        <el-form-item label="ASN">
          <span>{{ receiveTarget?.platformAsnNr || '未填写' }}</span>
        </el-form-item>
        <el-form-item label="实收明细">
          <el-table :data="receiveForm.lines" size="mini">
            <el-table-column label="图片" width="76" align="center"><template #default="s"><el-image v-if="s.row.imageUrl" :src="s.row.imageUrl" :preview-src-list="[s.row.imageUrl]" preview-teleported fit="contain" style="width:48px;height:48px"><template #error>暂无</template></el-image><span v-else>暂无</span></template></el-table-column>
            <el-table-column label="SKU" min-width="140" show-overflow-tooltip><template #default="s">{{ s.row.skuCode || s.row.partnerSku || '未找到' }}</template></el-table-column>
            <el-table-column label="发运量" prop="qtyShipped" width="80" />
            <el-table-column label="实收量" width="110">
              <template #default="s"><el-input v-model.number="s.row.qtyReceived" type="number" placeholder="0..发运量" /></template>
            </el-table-column>
            <el-table-column label="短少事件号" min-width="140">
              <template #default="s"><el-input v-model="s.row.shortEventId" placeholder="短少时必填" :disabled="!(s.row.qtyShipped - s.row.qtyReceived > 0)" /></template>
            </el-table-column>
          </el-table>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="receiveOpen = false">取 消</el-button>
        <el-button type="success" :loading="submitting" @click="doReceive">确认收货</el-button>
      </template>
    </el-dialog>

    <!-- 详情弹窗 -->
    <el-dialog title="ASN 详情" v-model="detailOpen" width="1100px" append-to-body>
      <el-descriptions :column="2" border size="small" v-if="detail && detail.head">
        <el-descriptions-item label="ASN 入仓号">{{ detail.head.platformAsnNr || '未填写' }}</el-descriptions-item>
        <el-descriptions-item label="关联头程">{{ detail.head.firstLegNo || '未关联' }}</el-descriptions-item>
        <el-descriptions-item label="站点">{{ detail.head.siteCode }}</el-descriptions-item>
        <el-descriptions-item label="FBN 仓">{{ detail.head.warehouseCode }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ detail.head.status }}</el-descriptions-item>
        <el-descriptions-item label="封单时间">{{ detail.head.sealedAt }}</el-descriptions-item>
      </el-descriptions>
      <div style="margin-top: 12px" v-if="detail && detail.items && detail.items.length">明细 / 批次血缘：</div>
      <el-table :data="(detail && detail.items) || []" size="mini" v-if="detail && detail.items && detail.items.length" style="margin-top: 6px">
        <el-table-column label="图片" width="76" align="center"><template #default="s"><el-image v-if="s.row.imageUrl" :src="s.row.imageUrl" :preview-src-list="[s.row.imageUrl]" preview-teleported fit="contain" style="width:48px;height:48px"><template #error>暂无</template></el-image><span v-else>暂无</span></template></el-table-column>
        <el-table-column label="SKU" min-width="140" show-overflow-tooltip><template #default="s">{{ s.row.skuCode || s.row.partnerSku || '未找到' }}</template></el-table-column>
        <el-table-column label="源批次" prop="batchNo" min-width="150" />
        <el-table-column label="发运量" prop="qtyShipped" width="80" />
        <el-table-column label="实收量" prop="qtyReceived" width="80" />
        <el-table-column label="差异" prop="diffQty" width="70" />
        <el-table-column label="子批次" prop="childBatchNo" min-width="150" />
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup name="Asn">
import { useSiteScope } from "@/composables/useSiteScope"
import { ref, reactive, toRefs, getCurrentInstance, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { listAsn, getAsn, getAsnResult, createAsn, cancelAsn, sealAsn, receiveAsn, listFirstLegAvailableItems } from '@/api/noon/inbound/asn'
import { listFirstLeg } from '@/api/noon/logistics/firstLeg'
import { listWarehouse } from '@/api/noon/masterdata/warehouse'

const { proxy } = getCurrentInstance()
const route = useRoute(), router = useRouter()
const loading = ref(false)
const showSearch = ref(true)
const rows = ref([])
const total = ref(0)
const createOpen = ref(false)
const sealOpen = ref(false)
const receiveOpen = ref(false)
const detailOpen = ref(false)
const submitting = ref(false)
const detail = ref(null)
const sealTarget = ref(null)
const receiveTarget = ref(null)
const poItemOptions = ref([])
const poLoading = ref(false)
const firstLegOptions = ref([]), firstLegLoading = ref(false)
const warehouseOptions = ref([])
const warehouseLoading = ref(false)

const data = reactive({
  queryParams: { pageNum: 1, pageSize: 10, siteCode: null },
  // 新建 ASN 默认站点在 openCreate 时取自当前站点；ALL 时留空，必须由用户选择
  createForm: { siteCode: null, warehouseCode: '', sourceMode: 'DIRECT_PURCHASE', firstLegId: null, platformAsnNr: '', lines: [] },
  receiveForm: { asnId: null, lines: [] }
})
const { queryParams, createForm, receiveForm } = toRefs(data)

function newRequestId(prefix) {
  if (typeof crypto !== 'undefined' && crypto.randomUUID) return prefix + crypto.randomUUID().replace(/-/g, '')
  return prefix + Date.now().toString(36) + Math.random().toString(36).slice(2, 10)
}
function pendingKey(action) { return 'm4:asn:pending:' + action }
function readPending(action) { try { return localStorage.getItem(pendingKey(action)) } catch (e) { return null } }
function writePending(action, rid) { try { localStorage.setItem(pendingKey(action), rid) } catch (e) {} }
function clearPending(action) { try { localStorage.removeItem(pendingKey(action)) } catch (e) {} }

const { siteStore, siteFilter, siteLabel, siteOptions } = useSiteScope(() => {
  queryParams.value.siteCode = siteFilter.value || null
  queryParams.value.pageNum = 1
  getList()
})
queryParams.value.siteCode = siteFilter.value || null

function getList() {
  loading.value = true
  listAsn({
    offset: (queryParams.value.pageNum - 1) * queryParams.value.pageSize,
    limit: queryParams.value.pageSize,
    siteCode: siteFilter.value || undefined
  }).then(res => {
    const payload = res.data || {}
    rows.value = Array.isArray(payload.rows) ? payload.rows : []
    total.value = Number(payload.total || 0)
  }).catch(() => {}).finally(() => { loading.value = false })
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function resetQuery() { queryParams.value = { pageNum: 1, pageSize: 10, siteCode: null }; getList() }

function newLine() {
  return createForm.value.sourceMode === 'DIRECT_PURCHASE'
    ? { skuId: null, batchNo: '', purOrderItemId: null, qtyShipped: null, partnerSku: '' }
    : { skuId: null, batchNo: '', purOrderItemId: null, qtyShipped: null, partnerSku: '' }
}
function addLine() { createForm.value.lines.push(newLine()) }
function onSourceModeChange() { createForm.value.lines = [newLine()]; createForm.value.firstLegId = null; poItemOptions.value = []; if (createForm.value.sourceMode === 'DIRECT_PURCHASE') loadFirstLegOptions() }
function onPoItemChange(row) {
  const opt = poItemOptions.value.find(o => o.id === row.purOrderItemId)
  if (opt) { row.skuId = opt.skuId; row.skuCode = opt.skuCode; row.imageUrl = opt.imageUrl; row.partnerSku = opt.partnerSku || ''; row.qtyReceived = opt.qtyReceived; row.avail = opt.avail; row.qtyShipped = Math.min(row.qtyShipped || opt.avail, opt.avail) || opt.avail }
}

// 拉取当前站点的可直发采购明细：额度由后端权威计算（已收 − 已建直发 ASN − 已本地入库），
// 已发完的明细不返回；不按整单隐藏仍有余额的其他明细。
let poLoadSequence = 0
async function loadPoItems() {
  const id = createForm.value.firstLegId
  const sequence = ++poLoadSequence
  if (!id) { poItemOptions.value = []; return [] }
  poLoading.value = true
  try {
    const res = await listFirstLegAvailableItems(id)
    if (sequence !== poLoadSequence) return []
    const rows = (res.data && res.data.rows) || (Array.isArray(res.data) ? res.data : []) || []
    poItemOptions.value = rows.map(it => {
      const received = Number(it.qtyReceived || 0)
      const shipped = Number(it.directShipped || 0)
      const inbound = Number(it.inboundQty || 0)
      const avail = Number(it.avail || 0)
      return {
        id: it.purOrderItemId, skuId: it.skuId, skuCode: it.skuCode, partnerSku: it.partnerSku, imageUrl: it.imageUrl, orderNo: it.orderNo,
        label: `${it.orderNo || ('PO#' + it.orderId)} · ${it.skuCode || "未找到编码"} · 已收${received} · 已直发${shipped} · 已入库${inbound} · 可发≤${avail}`,
        qtyReceived: received, directShipped: shipped, inboundQty: inbound, avail: avail
      }
    })
    return poItemOptions.value
  } catch (e) { if (sequence === poLoadSequence) poItemOptions.value = []; throw e }
  finally { if (sequence === poLoadSequence) poLoading.value = false }
}
async function loadFirstLegOptions() {
  const site=createForm.value.siteCode
  if (!site || site==='ALL') { firstLegOptions.value=[]; return }
  firstLegLoading.value=true
  try {
    const all=[]; let offset=0, total=0
    do {
      const res=await listFirstLeg({siteCode:site,status:'ARRIVED',offset,limit:200})
      const data=res.data || {}; const batch=Array.isArray(data.rows)?data.rows:[]
      total=Number(data.total || 0); all.push(...batch); offset+=batch.length
      if (!batch.length) break
    } while (offset<total)
    if (createForm.value.siteCode===site) firstLegOptions.value=all
  } finally { firstLegLoading.value=false }
}
async function onFirstLegChange() {
  createForm.value.lines=[]
  if (!createForm.value.firstLegId) { poItemOptions.value=[]; return }
  const selectedId=createForm.value.firstLegId
  const options=await loadPoItems()
  if (createForm.value.firstLegId !== selectedId) return
  createForm.value.lines=options.map(opt => ({...newLine(),purOrderItemId:opt.id,skuId:opt.skuId,skuCode:opt.skuCode,imageUrl:opt.imageUrl,partnerSku:opt.partnerSku || '',qtyReceived:opt.qtyReceived,avail:opt.avail,qtyShipped:opt.avail}))
  if (!options.length) proxy.$modal.msgWarning('该头程没有可安排的采购明细，请检查采购收货或已建 ASN。')
}
// 拉取当前站点已启用、且为 FBN 类型（is_fbn=1 或 warehouse_type=FBN）的仓库，供 ASN 目标仓下拉选择
function loadWarehouseOptions() {
  const site = createForm.value.siteCode
  if (!site || site === 'ALL') { warehouseOptions.value = []; return }
  warehouseLoading.value = true
  listWarehouse({ offset: 0, limit: 200, siteCode: site, status: 'ACTIVE' }).then(res => {
    const rows = (res.data && res.data.rows) || []
    warehouseOptions.value = rows
      .filter(w => w.status === 'ACTIVE' && (w.isFbn === true || w.warehouseType === 'FBN'))
      .map(w => ({
        value: w.warehouseCode,
        label: w.warehouseName ? `${w.warehouseCode} · ${w.warehouseName}` : w.warehouseCode
      }))
  }).catch(() => { warehouseOptions.value = [] }).finally(() => { warehouseLoading.value = false })
}
function onCreateSiteChange() {
  // 仓库绑定站点，换站点后原选项失效：清空已选仓并重新加载
  createForm.value.warehouseCode = ''
  createForm.value.firstLegId = null
  createForm.value.lines = [newLine()]
  poItemOptions.value = []
  loadWarehouseOptions()
  loadFirstLegOptions()
}
async function handleCreate(siteOverride) {
  Object.assign(createForm.value, { siteCode: typeof siteOverride === 'string' ? siteOverride : (siteFilter.value || null), warehouseCode: '', sourceMode: 'DIRECT_PURCHASE', firstLegId: null, platformAsnNr: '' })
  createForm.value.lines = [newLine()]
  poItemOptions.value = []
  createOpen.value = true
  // 默认直发：打开即预加载采购明细与 FBN 仓选项，避免用户再手动触发
  loadWarehouseOptions()
  await loadFirstLegOptions()
}
function submitCreate() {
  const f = createForm.value
  if (!f.siteCode || !f.lines.length) { proxy.$modal.msgWarning('请选择站点并至少保留一行明细'); return }
  const direct = f.sourceMode === 'DIRECT_PURCHASE'
  if (direct && !f.firstLegId) { proxy.$modal.msgWarning('请选择已到海外的头程单'); return }
  for (const l of f.lines) {
    if (!(Number(l.qtyShipped) > 0)) { proxy.$modal.msgWarning('发运量需 >0'); return }
    if (direct) {
      if (!(Number(l.purOrderItemId) > 0)) { proxy.$modal.msgWarning('直发模式需选择已收货的采购明细'); return }
      if (Number(l.qtyShipped) > Number(l.avail || 0)) { proxy.$modal.msgWarning(`发运量不能超过可发额度 ${l.avail || 0}`); return }
    } else if (!(Number(l.skuId) > 0) || !l.batchNo) { proxy.$modal.msgWarning('本地仓模式需填 SKU/源批次'); return }
  }
  submitting.value = true
  const rid = newRequestId('ASN-C')
  writePending('create', rid)
  const body = {
    siteCode: f.siteCode, warehouseCode: undefined, platformAsnNr: f.platformAsnNr || undefined, sourceMode: f.sourceMode, firstLegId: direct ? Number(f.firstLegId) : null, requestId: rid,
    lines: f.lines.map(l => direct
      ? ({ purOrderItemId: Number(l.purOrderItemId), qtyShipped: Number(l.qtyShipped), partnerSku: l.partnerSku || undefined })
      : ({ skuId: Number(l.skuId), batchNo: l.batchNo, qtyShipped: Number(l.qtyShipped), partnerSku: l.partnerSku || undefined }))
  }
  createAsn(body).then(res => {
    proxy.$modal.msgSuccess('ASN 已创建')
    clearPending('create'); createOpen.value = false; getList()
  }).catch(err => proxy.$modal.msgError((err && err.msg) || '新建失败'))
    .finally(() => { submitting.value = false })
}

async function handleCancel(row) {
  await proxy.$modal.confirm('取消草稿会释放采购数量，并解除与平台 ASN 的本地关联；不会修改 Noon。确认取消吗？')
  await cancelAsn(row.asnId)
  proxy.$modal.msgSuccess('草稿已取消，占用已释放')
  getList()
}
function handleSeal(row) { sealTarget.value = row; sealOpen.value = true }
function doSeal() {
  submitting.value = true
  const rid = newRequestId('ASN-S')
  sealAsn({ asnId: sealTarget.value.asnId, requestId: rid }).then(res => {
    proxy.$modal.msgSuccess('封单成功')
    sealOpen.value = false; getList()
  }).catch(err => proxy.$modal.msgError((err && err.msg) || '封单失败'))
    .finally(() => { submitting.value = false })
}

function handleReceive(row) {
  receiveTarget.value = row
  getAsn(row.asnId).then(res => {
    const d = res.data || {}
    receiveForm.value.asnId = row.asnId
    receiveForm.value.lines = (d.items || []).map(it => ({
      asnItemId: it.id, skuId: it.skuId, skuCode: it.skuCode, partnerSku: it.partnerSku, imageUrl: it.imageUrl, qtyShipped: it.qtyShipped,
      qtyReceived: it.qtyShipped, shortEventId: ''
    }))
    receiveOpen.value = true
  }).catch(() => {})
}
function doReceive() {
  const f = receiveForm.value
  for (const l of f.lines) {
    if (!(Number(l.qtyReceived) >= 0) || Number(l.qtyReceived) > l.qtyShipped) { proxy.$modal.msgWarning('实收量需在 0..发运量之间'); return }
    if (l.qtyShipped - l.qtyReceived > 0 && !l.shortEventId) { proxy.$modal.msgWarning('短少行需填短少事件号'); return }
  }
  submitting.value = true
  const rid = newRequestId('ASN-R')
  const body = {
    asnId: f.asnId, requestId: rid,
    lines: f.lines.map(l => ({ asnItemId: l.asnItemId, qtyReceived: Number(l.qtyReceived), shortEventId: l.shortEventId || undefined }))
  }
  receiveAsn(body).then(res => {
    proxy.$modal.msgSuccess('收货成功')
    receiveOpen.value = false; getList()
  }).catch(err => proxy.$modal.msgError((err && err.msg) || '收货失败'))
    .finally(() => { submitting.value = false })
}

function handleDetail(row) {
  getAsn(row.asnId).then(res => { detail.value = res.data; detailOpen.value = true }).catch(() => {})
}

let openingFromFirstLeg=false
async function openFromFirstLeg() {
  if (route.path!=='/noon-logistics/asn' || !route.query.firstLegId || openingFromFirstLeg) return
  const id=Number(route.query.firstLegId), site=String(route.query.firstLegSite || '')
  if (!Number.isSafeInteger(id) || id<=0 || !['AE','SA'].includes(site)) { proxy.$modal.msgWarning('头程信息无效'); return }
  openingFromFirstLeg=true
  try {
    siteStore.setSite(site)
    await handleCreate(site)
    if (!firstLegOptions.value.some(f => Number(f.id)===id)) { proxy.$modal.msgWarning('头程不存在、未到海外或无访问权限'); return }
    createForm.value.firstLegId=id
    await onFirstLegChange()
    const query={...route.query}; delete query.firstLegId; delete query.firstLegSite
    await router.replace({path:route.path,query})
  } finally { openingFromFirstLeg=false }
}
watch(() => [route.path,route.query.firstLegId,route.query.firstLegSite],openFromFirstLeg)
onMounted(openFromFirstLeg)
getList()
</script>

<style>
/* 新建 ASN 弹窗：放大后明细整表展示，去掉弹窗 body 与表格的内部滚动条 */
.asn-create-dialog.el-dialog:not(.is-fullscreen) {
  margin-top: 4vh !important;
}
.asn-create-dialog .el-dialog__body {
  max-height: none !important;
  overflow: visible !important;
}
.asn-create-dialog .el-table,
.asn-create-dialog .el-table__body-wrapper {
  overflow: visible !important;
}
</style>
