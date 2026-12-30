<template>
  <div class="app-container">
  <el-form :model="filters" :inline="true" v-show="showSearch" label-width="100px">
    <el-form-item label="头程单号"><el-input v-model="filters.shipmentNo" placeholder="请输入头程单号" clearable style="width:200px" @keyup.enter="searchFirstLegs" /></el-form-item>
    <el-form-item label="运单号"><el-input v-model="filters.trackingNo" placeholder="请输入运单号" clearable style="width:200px" @keyup.enter="searchFirstLegs" /></el-form-item>
    <el-form-item label="状态"><el-select v-model="filters.status" placeholder="请选择状态" clearable style="width:200px"><el-option label="待发运" value="DRAFT" /><el-option label="运输中" value="IN_TRANSIT" /><el-option label="已到海外" value="ARRIVED" /><el-option label="已取消" value="CANCELLED" /></el-select></el-form-item>
    <el-form-item><el-button type="primary" icon="Search" @click="searchFirstLegs">搜索</el-button><el-button icon="Refresh" @click="resetFirstLegs">重置</el-button></el-form-item>
  </el-form>
  <el-row :gutter="10" class="mb8"><right-toolbar v-model:showSearch="showSearch" @queryTable="loadFirstLegs" /></el-row>
    <el-table :data="firstLegRows" v-loading="firstLegLoading" border>
      <el-table-column label="头程单号" prop="shipment_no" min-width="170" />
      <el-table-column label="站点" prop="site_code" width="70" />
      <el-table-column label="创建日期" width="120"><template #default="s">{{ proxy.parseTime(s.row.created_at, '{y}-{m}-{d}') || '—' }}</template></el-table-column>
      <el-table-column label="状态" width="100"><template #default="s">{{ {DRAFT:'待发运',IN_TRANSIT:'运输中',ARRIVED:'已到海外',CANCELLED:'已取消'}[s.row.status] || s.row.status }}</template></el-table-column>
      <el-table-column label="采购单" width="100"><template #default="s"><el-button link @click="showFirstLegOrders(s.row)">{{ s.row.po_count }} 单</el-button></template></el-table-column>
      <el-table-column label="承运商" prop="carrier" min-width="100" />
      <el-table-column label="运单号" prop="tracking_no" min-width="140" />
      <el-table-column label="运费" width="130"><template #default="s">{{ s.row.freight_amount == null ? '未填写' : `${s.row.freight_amount} ${s.row.currency}` }}</template></el-table-column>
      <el-table-column label="操作" min-width="350"><template #default="s">
        <el-button link type="primary" @click="router.push('/noon-logistics/first-leg-detail/' + s.row.id)">详情</el-button>
        <el-button v-if="s.row.status==='ARRIVED'" link type="success" v-hasPermi="['noon:inventory:asn:create']" @click="router.push({path:'/noon-logistics/asn',query:{firstLegId:s.row.id,firstLegSite:s.row.site_code}})">新建 ASN</el-button>
        <el-button v-if="s.row.status!=='CANCELLED'" link type="primary" v-hasPermi="['noon:inventory:shipment:create']" @click="editFirstLeg(s.row)">修改</el-button>
        <el-button v-if="s.row.status==='DRAFT'" link type="primary" v-hasPermi="['noon:inventory:shipment:create']" @click="transitionFirstLeg(s.row,'ship')">确认发运</el-button>
        <el-button v-if="s.row.status==='DRAFT'" link type="danger" v-hasPermi="['noon:inventory:shipment:create']" @click="transitionFirstLeg(s.row,'cancel')">取消</el-button>
        <el-button v-if="s.row.status==='IN_TRANSIT'" link type="success" v-hasPermi="['noon:inventory:shipment:create']" @click="transitionFirstLeg(s.row,'arrive')">确认到海外</el-button>
      </template></el-table-column>
    </el-table>
    <pagination v-show="firstLegTotal > 0" :total="firstLegTotal" v-model:page="firstLegPage" v-model:limit="firstLegLimit" @update:limit="firstLegPage = 1" @pagination="loadFirstLegs" />
  <el-dialog :title="firstLegEditId ? '修改头程信息' : '新建头程运输单'" v-model="firstLegOpen" width="650px" append-to-body>
    <el-alert :title="canEditOrders ? '可追加同站点已确认且未加入其他头程的采购单，至少保留一张。移除已装箱的采购单前，请先移出对应商品。' : firstLegEditId ? '可补填运费、承运商和运单号，关联采购单只读。' : '创建后先保存为待发运；实际发货时再确认发运。一个采购单只能加入一个头程。'" type="info" :closable="false" />
    <el-form label-width="100px" style="margin-top:16px">
      <el-form-item label="站点">{{ firstLegForm.siteCode }}</el-form-item>
      <el-form-item label="采购单">
        <el-select v-if="canEditOrders" v-model="firstLegForm.poIds" multiple filterable
                   :multiple-limit="100" :disabled="firstLegSaving" style="width:100%" placeholder="搜索并选择采购单">
          <el-option v-for="po in orderChoices" :key="po.id" :label="po.order_no" :value="po.id" />
        </el-select>
        <div v-else>{{ firstLegOrderLabels.join('、') }}</div>
        <span v-if="canEditOrders" class="order-hint">已选 {{ firstLegForm.poIds.length }} 单，点击输入框追加，点 × 移除关联</span>
      </el-form-item>
      <el-form-item label="承运商"><el-input v-model="firstLegForm.carrier" maxlength="128" /></el-form-item>
      <el-form-item label="运单号"><el-input v-model="firstLegForm.trackingNo" maxlength="128" /></el-form-item>
      <el-form-item label="运费"><el-input-number v-model="firstLegForm.freightAmount" :min="0" :precision="2" /><el-select v-model="firstLegForm.currency" style="width:110px;margin-left:10px"><el-option v-for="c in ['CNY','AED','SAR','USD']" :key="c" :label="c" :value="c" /></el-select></el-form-item>
      <el-form-item label="备注"><el-input v-model="firstLegForm.remark" type="textarea" maxlength="512" /></el-form-item>
    </el-form>
    <template #footer><el-button @click="firstLegOpen=false">取消</el-button><el-button type="primary" :loading="firstLegSaving" @click="saveFirstLeg">保存</el-button></template>
  </el-dialog>
  <el-dialog title="头程关联的采购单" v-model="firstLegDetailOpen" width="600px" append-to-body>
    <el-table :data="firstLegOrderRows"><el-table-column label="采购单号" prop="order_no"/><el-table-column label="状态" prop="status" width="140"/></el-table>
  </el-dialog>
  </div>
</template>

<script setup name="ShipmentCost">
import { useSiteScope } from "@/composables/useSiteScope"
import { ref, reactive, getCurrentInstance, watch, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { createFirstLeg, listFirstLeg, firstLegOrders, changeFirstLeg, updateFirstLeg } from '@/api/noon/logistics/firstLeg'
import { checkPermi } from '@/utils/permission'
import { availableFirstLegOrders } from '@/api/noon/logistics/firstLeg'
import { getOrder } from '@/api/noon/purchasing/order'

const { proxy } = getCurrentInstance()
const route = useRoute(), router = useRouter()
const firstLegRows = ref([]), firstLegLoading = ref(false), firstLegOpen = ref(false), firstLegSaving = ref(false)
const firstLegPage = ref(1), firstLegLimit = ref(10), firstLegTotal = ref(0)
const showSearch = ref(true)
const filters = reactive({ shipmentNo: '', trackingNo: '', status: '' })
const firstLegEditId = ref(null), firstLegDetailOpen = ref(false), firstLegOrderRows = ref([]), firstLegOrderLabels = ref([])
const canEditOrders = ref(false)
const originalPoIds = ref([])
const orderChoices = ref([])
const firstLegForm = reactive({ siteCode: null, poIds: [], freightAmount: null, currency: 'CNY', carrier: '', trackingNo: '', remark: '' })
const { siteStore, siteFilter } = useSiteScope(() => { firstLegPage.value = 1; loadFirstLegs() })
let loadSequence = 0
async function loadFirstLegs() {
  const current = ++loadSequence
  firstLegLoading.value = true
  try {
    const res = await listFirstLeg({ siteCode: siteFilter.value || undefined, offset: (firstLegPage.value - 1) * firstLegLimit.value, limit: firstLegLimit.value, shipmentNo: filters.shipmentNo.trim() || undefined, trackingNo: filters.trackingNo.trim() || undefined, status: filters.status || undefined })
    if (current === loadSequence) { firstLegRows.value = res.data?.rows || []; firstLegTotal.value = Number(res.data?.total || 0) }
  } finally { if (current === loadSequence) firstLegLoading.value = false }
}
function searchFirstLegs() { firstLegPage.value=1; loadFirstLegs() }
function resetFirstLegs() { Object.assign(filters, { shipmentNo: '', trackingNo: '', status: '' }); searchFirstLegs() }
let openingFirstLeg = false
async function openFirstLegFromRoute() {
  if (route.path !== '/noon-logistics/shipment-cost' || !route.query.firstLegPoIds || openingFirstLeg) return
  const ids = String(route.query.firstLegPoIds).split(',').map(Number)
  const site = String(route.query.firstLegSite || '')
  if (!['AE','SA'].includes(site) || !ids.length || ids.length > 100 || ids.some(x => !Number.isSafeInteger(x) || x <= 0)) { proxy.$modal.msgWarning('采购单参数无效'); return }
  openingFirstLeg = true
  try {
    const result = await Promise.all(ids.map(id => getOrder(id)))
    const orders = result.map(r => r.data)
    if (orders.some(o => !o || o.siteCode !== site)) throw new Error('采购单站点不一致或无法读取')
    canEditOrders.value = false
    firstLegEditId.value = null
    Object.assign(firstLegForm, { siteCode: site, poIds: ids, freightAmount: null, currency: 'CNY', carrier: '', trackingNo: '', remark: '' })
    firstLegOrderLabels.value = orders.map(o => o.orderNo)
    siteStore.setSite(site)
    firstLegOpen.value = true
    const query = { ...route.query }; delete query.firstLegPoIds; delete query.firstLegSite
    await router.replace({ path: route.path, query })
  } catch (e) { proxy.$modal.msgError(e.message || '无法读取采购单') }
  finally { openingFirstLeg = false }
}
async function saveFirstLeg() {
  if (canEditOrders.value && !firstLegForm.poIds.length) {
    proxy.$modal.msgWarning('请至少保留一张采购单')
    return
  }
  firstLegSaving.value = true
  try {
    if (firstLegEditId.value) {
      const { freightAmount, currency, carrier, trackingNo, remark } = firstLegForm
      const data = { freightAmount, currency, carrier, trackingNo, remark }
      if (canEditOrders.value) {
        data.poIds = [...firstLegForm.poIds]
        data.originalPoIds = [...originalPoIds.value]
      }
      await updateFirstLeg(firstLegEditId.value, data)
      proxy.$modal.msgSuccess('头程信息已更新')
    } else { await createFirstLeg({ ...firstLegForm }); proxy.$modal.msgSuccess('头程单已创建，请在实际发运后确认发运') }
    firstLegOpen.value = false; loadFirstLegs()
  }
  finally { firstLegSaving.value = false }
}
async function editFirstLeg(row) {
  const editable = row.status === 'DRAFT' && checkPermi(['noon:purchasing:order:list'])
  const [res, available] = await Promise.all([
    firstLegOrders(row.id),
    editable ? availableFirstLegOrders(row.id) : null
  ])
  canEditOrders.value = editable
  originalPoIds.value = (res.data || []).map(po => po.id)
  orderChoices.value = [...(res.data || []), ...(available?.data || [])]
  firstLegEditId.value = row.id
  firstLegOrderLabels.value = (res.data || []).map(o => o.order_no)
  Object.assign(firstLegForm, { siteCode: row.site_code, poIds: [...originalPoIds.value], freightAmount: row.freight_amount == null ? null : Number(row.freight_amount), currency: row.currency, carrier: row.carrier || '', trackingNo: row.tracking_no || '', remark: row.remark || '' })
  firstLegOpen.value = true
}
async function showFirstLegOrders(row) { const res = await firstLegOrders(row.id); firstLegOrderRows.value = res.data || []; firstLegDetailOpen.value = true }
async function transitionFirstLeg(row, action) {
  await proxy.$modal.confirm(action === 'ship' ? '确认这批货已实际发运？' : action === 'cancel' ? '取消后采购单可重新加入其他头程，确认取消？' : '确认这批货已运到海外？')
  await changeFirstLeg(row.id, action); proxy.$modal.msgSuccess('状态已更新'); loadFirstLegs()
}
watch(() => [route.path, route.query.firstLegPoIds, route.query.firstLegSite], openFirstLegFromRoute)
onMounted(openFirstLegFromRoute)
loadFirstLegs()
</script>

<style scoped>
.order-hint { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.8; }
</style>
