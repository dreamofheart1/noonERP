<template>
  <div class="app-container">
  <el-alert :title="`当前站点：${siteLabel} · 可用操作取决于采购单状态`" type="info" :closable="false" show-icon style="margin-bottom: 12px" />
    <el-alert title="采购收货只登记数量和采购成本；后续通过头程和 ASN 跟踪送仓。" type="success" :closable="false" show-icon style="margin-bottom: 12px" />
    <el-form :model="queryParams" ref="queryRef" :inline="true" v-show="showSearch" label-width="86px">
      <el-form-item label="采购单号" prop="orderNo">
        <el-input v-model="queryParams.orderNo" placeholder="请输入采购单号" clearable style="width:180px" @keyup.enter="handleQuery" />
      </el-form-item>
      <el-form-item label="供应商ID" prop="supplierId">
        <el-input-number v-model="queryParams.supplierId" :min="1" :precision="0" controls-position="right" style="width:150px" placeholder="供应商ID" />
      </el-form-item>
      <el-form-item label="站点">
        <el-tag type="info" effect="plain">{{ siteLabel }}（顶栏切换）</el-tag>
      </el-form-item>
      <el-form-item label="状态" prop="status">
        <el-select v-model="queryParams.status" placeholder="请选择状态" clearable style="width:160px">
          <el-option label="草稿" value="DRAFT" />
          <el-option label="已确认" value="CONFIRMED" />
          <el-option label="部分收货" value="PARTIAL_RECEIVED" />
          <el-option label="已收货" value="RECEIVED" />
          <el-option label="已关单" value="CLOSED" />
        </el-select>
      </el-form-item>
      <el-form-item label="来源" prop="source">
        <el-select v-model="queryParams.source" placeholder="请选择来源" clearable style="width:170px">
          <el-option label="手工建单" value="MANUAL" />
          <el-option label="补货建议" value="REPLENISH_SUGGESTION" />
          <el-option label="AI建议" value="AI_SUGGESTION" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">搜索</el-button>
        <el-button icon="Refresh" @click="resetQuery">重置</el-button>
      </el-form-item>
    </el-form>
    <el-row :gutter="10" class="mb8">
      <el-col :span="1.5"><el-button type="primary" plain icon="Plus" @click="handleAdd" v-hasPermi="['noon:purchasing:order:add']">新增</el-button></el-col>
      <el-col :span="1.5"><el-button type="success" plain icon="Edit" :disabled="single" @click="handleUpdate" v-hasPermi="['noon:purchasing:order:edit']">修改</el-button></el-col>
      <el-col :span="1.5"><el-button type="warning" plain icon="Truck" :disabled="ids.length === 0" @click="goFirstLeg" v-hasPermi="['noon:inventory:shipment:create']">所选新建头程</el-button></el-col>
      <el-col :span="1.5"><el-button plain @click="goShipmentCost">头程运输单</el-button></el-col>
      <right-toolbar v-model:showSearch="showSearch" @queryTable="getList" />
    </el-row>
    <el-table v-loading="loading" :data="orderList" @selection-change="handleSelectionChange" border>
      <el-table-column type="selection" width="55" align="center" />
      <el-table-column label="采购单号" align="center" prop="orderNo" min-width="280" show-overflow-tooltip />
      <el-table-column label="创建时间" align="center" width="170"><template #default="scope">{{ scope.row.createdAt ? scope.row.createdAt.replace('T', ' ').slice(0, 19) : '—' }}</template></el-table-column>
      <el-table-column label="供应商" align="center" prop="supplierId" width="120">
        <template #default="scope">{{ supplierDisplay(scope.row.supplierId) }}</template>
      </el-table-column>
      <el-table-column label="站点" align="center" prop="siteCode" width="80" />
      <el-table-column label="币种" align="center" prop="currency" width="80" />
      <el-table-column label="实付金额" align="center" width="120"><template #default="scope">{{ scope.row.paidAmount == null ? '未填写' : scope.row.paidAmount }}</template></el-table-column>
      <el-table-column label="采购成本(CNY)" align="center" prop="totalAmount" width="130" />
      <el-table-column label="状态" align="center" prop="status" width="110">
        <template #default="scope">
          <el-tag :type="statusInfo(scope.row.status).type">{{ statusInfo(scope.row.status).label }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="来源" align="center" prop="source" width="130">
        <template #default="scope">{{ sourceLabel(scope.row.source) }}</template>
      </el-table-column>
      <el-table-column label="操作" align="center" class-name="small-padding fixed-width" width="300">
        <template #default="scope">
          <el-button link type="primary" icon="Edit" @click="handleUpdate(scope.row)" v-if="scope.row.status === 'DRAFT'" v-hasPermi="['noon:purchasing:order:edit']">修改</el-button>
          <el-button link type="danger" icon="Delete" @click="handleDelete(scope.row)" v-if="scope.row.status === 'DRAFT'" v-hasPermi="['noon:purchasing:order:edit']">删除</el-button>
          <el-button link type="success" icon="Check" @click="handleConfirm(scope.row)" v-if="scope.row.status === 'DRAFT'" v-hasPermi="['noon:purchasing:order:confirm']">确认</el-button>
          <el-button link type="warning" icon="Box" @click="handleReceive(scope.row)" v-if="scope.row.status === 'CONFIRMED' || scope.row.status === 'PARTIAL_RECEIVED'" v-hasPermi="['noon:purchasing:order:receive']">收货</el-button>
          <el-button link type="info" icon="Lock" @click="handleClose(scope.row)" v-if="scope.row.status === 'RECEIVED'" v-hasPermi="['noon:purchasing:order:close']">关单</el-button>
        </template>
      </el-table-column>
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit" @update:limit="queryParams.pageNum = 1" @pagination="getList" />

    <el-dialog :title="title" v-model="open" width="min(1200px, 96vw)" append-to-body @opened="enableItemDrag" @closed="stopItemDrag">
      <el-form ref="orderRef" :model="form" :rules="rules" label-width="100px">
        <el-row>
          <el-col :span="12">
            <el-form-item label="采购单号" prop="orderNo">
              <el-input :model-value="form.orderNo" disabled :placeholder="form.id ? '系统生成，不可修改' : '保存后由系统自动生成'" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="供应商" prop="supplierId">
              <el-input :model-value="supplierLabel" readonly placeholder="可为空" style="width:calc(100% - 150px)" />
              <el-button style="margin-left:8px" icon="Search" @click="openSupplierDialog">选择供应商</el-button>
              <el-button v-if="form.supplierId" link type="danger" @click="clearSupplier">清空</el-button>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row>
          <el-col :span="12">
            <el-form-item label="实付金额" prop="paidAmount">
              <el-input-number v-model="form.paidAmount" :min="0" :max="999999999999" :precision="2" :step="0.01" controls-position="right" placeholder="选填，按订单币种" style="width:100%" />
            </el-form-item>
          </el-col>
          <el-col :span="12" style="color:#909399;line-height:32px">实际支付的整单金额，可包含运费或优惠；未付款可留空。</el-col>
        </el-row>
        <el-row>
          <el-col :span="8">
            <el-form-item label="站点" prop="siteCode">
              <el-select v-model="form.siteCode" placeholder="请选择授权站点" style="width:100%">
                <el-option v-for="s in siteOptions" :key="s.value" :label="s.label" :value="s.value" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="订单币种" prop="currency">
              <el-select v-model="form.currency" filterable allow-create default-first-option placeholder="币种" style="width:100%" @change="onCurrencyChange">
                <el-option label="CNY" value="CNY" />
                <el-option label="AED" value="AED" />
                <el-option label="SAR" value="SAR" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="来源" prop="source">
              <el-select v-model="form.source" placeholder="请选择来源" style="width:100%">
                <el-option label="手工建单" value="MANUAL" />
                <el-option label="补货建议" value="REPLENISH_SUGGESTION" />
                <el-option label="AI建议" value="AI_SUGGESTION" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <el-form-item label="来源单号" prop="sourceRefNo">
          <el-input v-model="form.sourceRefNo" placeholder="转单来源单号，可留空" />
        </el-form-item>
        <el-form-item label="采购明细" prop="items">
          <div class="item-sort-tools">
            <el-button size="small" icon="SortUp" @click="sortItems(1)">SKU 升序</el-button>
            <el-button size="small" icon="SortDown" @click="sortItems(-1)">SKU 降序</el-button>
            <el-button size="small" text @click="sortItems(0)">恢复原顺序</el-button>
            <span>拖动序号旁的手柄调整顺序，仅本次显示有效</span>
          </div>
          <el-table ref="itemTable" row-key="displayKey" :data="form.items" border size="small">
            <el-table-column label="序号" width="70" align="center">
              <template #default="{ $index }">
                <span class="item-grip" title="拖动调整顺序"><el-icon><Rank /></el-icon></span>{{ $index + 1 }}
              </template>
            </el-table-column>
            <el-table-column label="商品图片" width="82" align="center">
              <template #default="{ row }">
                <el-image v-if="row.imageUrl" :src="row.imageUrl" :preview-src-list="[row.imageUrl]"
                          preview-teleported fit="contain" style="width:52px;height:52px;vertical-align:middle">
                  <template #error>暂无图</template>
                </el-image>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column label="商品（SKU）" width="260" align="center">
              <template #default="scope">
                <el-button link type="primary" icon="Search" @click="openSkuDialog(scope.$index)">
                  {{ scope.row.skuCode ? scope.row.skuCode + (scope.row.skuName ? ' / ' + scope.row.skuName : '') : '选择系统内商品' }}
                </el-button>
                <div v-if="scope.row.skuId" style="color:#909399;font-size:11px">ID {{ scope.row.skuId }}</div>
              </template>
            </el-table-column>
            <el-table-column label="订购数量" width="140" align="center">
              <template #default="scope">
                <el-input-number v-model="scope.row.qtyOrdered" :min="1" :precision="0" controls-position="right" style="width:100%" />
              </template>
            </el-table-column>
            <el-table-column label="单价" width="150" align="center">
              <template #default="scope">
                <el-input v-model="scope.row.unitPrice" inputmode="decimal" placeholder="最多 4 位小数"
                          :aria-label="'第' + (scope.$index + 1) + '行单价'" :validate-event="false"
                          @blur="scope.row.unitPrice = normalizeUnitPrice(scope.row.unitPrice)" />
              </template>
            </el-table-column>
            <el-table-column label="币种" width="110" align="center">
              <template #default="scope">
                <el-select v-model="scope.row.currency" filterable allow-create default-first-option placeholder="币种" style="width:100%">
                  <el-option label="CNY" value="CNY" />
                  <el-option label="AED" value="AED" />
                  <el-option label="SAR" value="SAR" />
                </el-select>
              </template>
            </el-table-column>
            <el-table-column label="汇率" width="110" align="center">
              <template #default="scope">
                <el-input-number v-model="scope.row.fxRate" :min="0" :precision="4" :step="0.01" controls-position="right" style="width:100%" :disabled="scope.row.currency === 'CNY'" />
              </template>
            </el-table-column>
            <el-table-column label="操作" width="90" align="center">
              <template #default="scope">
                <el-button link type="danger" icon="Delete" @click="removeItem(scope.$index)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <el-button type="primary" plain icon="Plus" size="mini" style="margin-top:8px" @click="addItem">添加明细</el-button>
          <div style="color:#909399;font-size:12px;margin-top:6px">商品来自「商品与基础资料 → SKU 管理」；选中后自动带出 SKU 编码与名称。单价与币种由用户手工录入，成本口径 = Σ(单价 × 汇率)，CNY 汇率固定为 1。</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitForm">确 定</el-button>
          <el-button @click="cancel">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog title="选择商品（系统内 SKU）" v-model="skuDialogOpen" width="min(1020px, 96vw)" append-to-body>
      <el-form :inline="true" size="small">
        <el-form-item label="SKU 编码/名称">
          <el-input v-model="skuKeyword" placeholder="输入编码或名称搜索" clearable style="width:240px" @keyup.enter="searchSku" />
        </el-form-item>
        <el-form-item><el-button type="primary" icon="Search" @click="searchSku">搜索</el-button></el-form-item>
      </el-form>
      <el-table :data="skuRows" v-loading="skuLoading" border highlight-current-row size="small" @current-change="row => currentSku = row">
        <el-table-column label="ID" prop="id" width="80" align="center" />
        <el-table-column label="商品图片" width="82" align="center">
          <template #default="{ row }">
            <el-image v-if="row.imageUrl" :src="row.imageUrl" :preview-src-list="[row.imageUrl]"
                      preview-teleported fit="contain" style="width:52px;height:52px;vertical-align:middle">
              <template #error>暂无图</template>
            </el-image>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="SKU 编码" prop="skuCode" width="160" />
        <el-table-column label="名称 EN" prop="nameEn" min-width="220" />
        <el-table-column label="类目" prop="categoryCode" width="130" />
        <el-table-column label="状态" prop="status" width="90" align="center" />
        <el-table-column label="操作" width="80" align="center">
          <template #default="scope">
            <el-button link type="primary" @click="currentSku = scope.row">选择</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :disabled="!currentSku" @click="confirmSku">确定</el-button>
          <el-button @click="skuDialogOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog title="选择供应商" v-model="supplierDialogOpen" width="900px" append-to-body>
      <el-form :inline="true" size="small">
        <el-form-item label="供应商编号/名称">
          <el-input v-model="supplierKeyword" placeholder="输入编号或名称搜索" clearable style="width:240px" @keyup.enter="searchSupplier" />
        </el-form-item>
        <el-form-item><el-button type="primary" icon="Search" @click="searchSupplier">搜索</el-button></el-form-item>
      </el-form>
      <el-table :data="supplierRows" v-loading="supplierLoading" border highlight-current-row size="small" @current-change="row => currentSupplier = row">
        <el-table-column label="ID" prop="id" width="80" align="center" />
        <el-table-column label="供应商编号" prop="supplierNo" width="160" />
        <el-table-column label="名称" prop="supplierName" min-width="240" />
        <el-table-column label="状态" prop="status" width="90" align="center" />
        <el-table-column label="操作" width="80" align="center">
          <template #default="scope">
            <el-button link type="primary" @click="currentSupplier = scope.row">选择</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" :disabled="!currentSupplier" @click="confirmSupplier">确定</el-button>
          <el-button @click="supplierDialogOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>

    <el-dialog :title="receiveTitle" v-model="receiveOpen" width="760px" append-to-body>
      <el-table :data="receiveForm.lines" border size="small">
        <el-table-column label="明细ID" prop="itemId" width="90" align="center" />
        <el-table-column label="SKU ID" prop="skuId" width="120" align="center" />
        <el-table-column label="订购数量" prop="qtyOrdered" width="100" align="center" />
        <el-table-column label="已收数量" prop="qtyReceived" width="100" align="center" />
        <el-table-column label="可收余量" prop="remain" width="100" align="center" />
        <el-table-column label="本次收货" width="170" align="center">
          <template #default="scope">
            <el-input-number v-model="scope.row.qty" :min="0" :max="scope.row.remain" :precision="0" controls-position="right" style="width:100%" />
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <div class="dialog-footer">
          <el-button type="primary" @click="submitReceive">确 定</el-button>
          <el-button @click="receiveOpen = false">取 消</el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="OrderPurchasing">
import Sortable from 'sortablejs'
import { Rank } from '@element-plus/icons-vue'
import { useSiteScope } from "@/composables/useSiteScope"
import { deleteDraftOrder, listOrder, getOrder, addOrder, updateOrder, confirmOrder, closeOrder } from "@/api/noon/purchasing/order"
import { listSupplier } from "@/api/noon/purchasing/supplier"
import { listSku, getSku } from "@/api/noon/masterdata/sku"
import { useRoute, useRouter } from "vue-router"
import { receiveGoods, getReceiptResult } from "@/api/noon/purchasing/receipt"
const { proxy } = getCurrentInstance()
const orderList = ref([])
const open = ref(false)
const loading = ref(true)
const showSearch = ref(true)
const ids = ref([])
const selectedOrders = ref([])
const single = ref(true)
const total = ref(0)
const title = ref("")
const receiveOpen = ref(false)
const receiveTitle = ref("")
const receiveForm = reactive({ orderId: null, lines: [], requestId: null })
const router = useRouter()
const route = useRoute()
const skuCatalog = ref([])
const supplierCatalog = ref([])
const skuDialogOpen = ref(false)
const skuKeyword = ref("")
const skuRows = ref([])
const skuLoading = ref(false)
const currentSku = ref(null)
const pickingSkuIndex = ref(-1)
const supplierDialogOpen = ref(false)
const supplierKeyword = ref("")
const supplierRows = ref([])
const supplierLoading = ref(false)
const currentSupplier = ref(null)
const supplierLabel = computed(() => {
  const f = form.value || {}
  if (f.supplierName) return f.supplierName + (f.supplierNo ? ' · ' + f.supplierNo : '')
  if (f.supplierNo) return f.supplierNo
  return f.supplierId ? '供应商 ID ' + f.supplierId : ''
})

// 一次收货提交动作生成唯一幂等键：重试复用同一个，真实第二次收货用新值（契约 v2 §9.1）
function newRequestId() {
  if (typeof crypto !== "undefined" && crypto.randomUUID) return crypto.randomUUID().replace(/-/g, "")
  return "R" + Date.now().toString(36) + Math.random().toString(36).slice(2, 10)
}

// 未确认收货请求本地暂存（契约 v2.1 §9.6）：提交后/响应不明时保留，成功或确认已入账后清除
function pendingKey(orderId) { return "m3:receipt:pending:" + orderId }
function getPending(orderId) {
  try { return localStorage.getItem(pendingKey(orderId)) } catch (e) { return null }
}
function setPending(orderId, rid) {
  try { localStorage.setItem(pendingKey(orderId), rid) } catch (e) { /* 隐私模式下忽略 */ }
}
function clearPending(orderId) {
  try { localStorage.removeItem(pendingKey(orderId)) } catch (e) { /* 忽略 */ }
}
const statusMap = {
  'DRAFT': { label: '草稿', type: 'info' },
  'CONFIRMED': { label: '已确认', type: 'primary' },
  'PARTIAL_RECEIVED': { label: '部分收货', type: 'warning' },
  'RECEIVED': { label: '已收货', type: 'success' },
  'CLOSED': { label: '已关单', type: 'info' }
}
const sourceMap = {
  'MANUAL': '手工建单',
  'REPLENISH_SUGGESTION': '补货建议',
  'AI_SUGGESTION': 'AI建议'
}
function statusInfo(s) { return statusMap[s] || { label: s || '-', type: 'info' } }
function sourceLabel(s) { return sourceMap[s] || s || '-' }
const itemTable = ref(null)
const compareSku = new Intl.Collator('zh-CN', { numeric: true, sensitivity: 'base' })
let itemSequence = 0
let itemDrag
function originalOrder(a, b) { return a.displayKey - b.displayKey }
function sortItems(direction) {
  form.value.items = [...form.value.items].sort((a, b) => {
    if (!direction) return originalOrder(a, b)
    const left = a.skuCode?.trim(), right = b.skuCode?.trim()
    if (!left || !right) return Number(!left) - Number(!right)
    return direction * compareSku.compare(left, right)
  })
}
function stopItemDrag() {
  itemDrag?.destroy()
  itemDrag = null
}
function enableItemDrag() {
  stopItemDrag()
  const body = itemTable.value?.$el.querySelector('.el-table__body-wrapper tbody')
  if (!body) return
  itemDrag = Sortable.create(body, {
    handle: '.item-grip',
    draggable: '.el-table__row',
    animation: 140,
    onEnd({ item, oldIndex, newIndex }) {
      if (oldIndex == null || newIndex == null || oldIndex === newIndex) return
      // 先还原 Sortable 移动的节点，再由 Vue 按行键更新，保留各行输入框状态。
      body.removeChild(item)
      body.insertBefore(item, body.children[oldIndex] || null)
      const rows = [...form.value.items]
      rows.splice(newIndex, 0, ...rows.splice(oldIndex, 1))
      form.value.items = rows
    }
  })
}
onBeforeUnmount(stopItemDrag)
function newItem() { return { displayKey: ++itemSequence, skuId: null, skuCode: null, skuName: null, qtyOrdered: 1, unitPrice: null, currency: 'CNY', fxRate: 1 } }
const data = reactive({
  form: {},
  queryParams: { pageNum: 1, limit: 10,
    orderNo: null,
    supplierId: null,
    siteCode: null,
    status: null,
    source: null,
  },
  rules: {
    siteCode: [{ required: true, message: '站点不能为空', trigger: 'change' }],
    currency: [{ required: true, message: '币种不能为空', trigger: 'change' }],
    source: [{ required: true, message: '来源不能为空', trigger: 'change' }],
    items: [{ validator: checkItems, trigger: 'change' }],
  }
})
const { queryParams, form, rules } = toRefs(data)
// 编辑时保留小数点和末尾零，失焦或提交才规范化，避免浮点转换丢失精度。
function normalizeUnitPrice(value) {
  return String(value ?? '').trim().replace(/[。．]/g, '.')
    .replace(/^\./, '0.').replace(/^(\d+)\.$/, '$1').replace(/^0+(?=\d)/, '')
}
function validUnitPrice(value) {
  const price = normalizeUnitPrice(value)
  return /^\d{1,14}(\.\d{1,4})?$/.test(price) && /[1-9]/.test(price)
}
function checkItems(rule, value, callback) {
  if (!value || !value.length) {
    callback(new Error('请至少添加一行采购明细'))
  } else if (value.some(it => !it.skuId)) {
    callback(new Error('请为每行采购明细选择系统内商品'))
  } else if (value.some(it => !validUnitPrice(it.unitPrice))) {
    const index = value.findIndex(it => !validUnitPrice(it.unitPrice))
    callback(new Error(`第 ${index + 1} 行单价须大于 0，最多 14 位整数、4 位小数`))
  } else {
    callback()
  }
}
const { siteStore, siteFilter, siteLabel, siteOptions } = useSiteScope(() => {
  queryParams.value.siteCode = siteFilter.value || null
  queryParams.value.pageNum = 1
  getList()
})
queryParams.value.siteCode = siteFilter.value || null
let orderListSequence = 0
function getList() {
  const sequence = ++orderListSequence
  loading.value = true
  const { pageNum, ...rest } = queryParams.value
  const params = { ...rest, offset: (pageNum - 1) * queryParams.value.limit }
  params.siteCode = siteFilter.value || undefined
  listOrder(params).then(res => {
    if (sequence !== orderListSequence) return
    const payload = res.data || {}
    orderList.value = Array.isArray(payload.rows) ? payload.rows : []
    total.value = Number(payload.total || 0)
    loading.value = false
  }).catch(() => { if (sequence === orderListSequence) loading.value = false })
}
function cancel() { open.value = false; reset() }
function reset() {
  // 先清校验/旧值，再写入默认值，避免 resetFields 覆盖「默认站点=当前站点」
  proxy.resetForm("orderRef")
  form.value = {
    id: null,
    orderNo: null,
    supplierId: null,
    supplierNo: null,
    supplierName: null,
    // 新增默认站点取当前站点；ALL 时留空，必须由用户选择（不伪造站点）
    siteCode: siteFilter.value || null,
    currency: 'CNY',
    paidAmount: null,
    source: 'MANUAL',
    sourceRefNo: null,
    items: [newItem()],
  }
}
function addItem() { form.value.items.push(newItem()) }
function removeItem(index) { form.value.items.splice(index, 1) }
function supplierDisplay(id) {
  if (!id) return '未指定'
  const s = supplierCatalog.value.find(x => x.id === id)
  return s ? (s.supplierName || s.supplierNo || ('ID ' + id)) : ('ID ' + id)
}
function loadSkuCatalog() {
  return listSku({ offset: 0, limit: 200, status: 'ACTIVE' }).then(res => {
    skuCatalog.value = (res && res.data && Array.isArray(res.data.rows)) ? res.data.rows : []
  }).catch(() => { skuCatalog.value = [] })
}
function loadSupplierCatalog() {
  return listSupplier({ offset: 0, limit: 200, status: 'ACTIVE' }).then(res => {
    supplierCatalog.value = (res && res.data && Array.isArray(res.data.rows)) ? res.data.rows : []
  }).catch(() => { supplierCatalog.value = [] })
}
function applySkuToItem(index, sku) {
  if (!sku) return
  const item = form.value.items[index]
  if (!item) return
  item.imageUrl = sku.imageUrl || null
  item.skuId = sku.id
  item.skuCode = sku.skuCode
  item.skuName = sku.nameEn || sku.nameAr || ''
}
function openSkuDialog(index) {
  pickingSkuIndex.value = index
  skuKeyword.value = ''
  currentSku.value = null
  skuRows.value = skuCatalog.value.slice(0, 50)
  skuDialogOpen.value = true
}
function searchSku() {
  skuLoading.value = true
  const q = { offset: 0, limit: 200, status: 'ACTIVE' }
  if (skuKeyword.value) { q.skuCode = skuKeyword.value; q.nameEn = skuKeyword.value }
  listSku(q).then(res => {
    skuRows.value = (res && res.data && Array.isArray(res.data.rows)) ? res.data.rows : []
    currentSku.value = null
  }).catch(() => { skuRows.value = [] }).finally(() => { skuLoading.value = false })
}
function confirmSku() {
  if (!currentSku.value) return
  applySkuToItem(pickingSkuIndex.value, currentSku.value)
  skuDialogOpen.value = false
}
function openSupplierDialog() {
  supplierKeyword.value = ''
  currentSupplier.value = null
  supplierRows.value = supplierCatalog.value.slice(0, 50)
  supplierDialogOpen.value = true
}
function searchSupplier() {
  supplierLoading.value = true
  const q = { offset: 0, limit: 200, status: 'ACTIVE' }
  if (supplierKeyword.value) { q.supplierNo = supplierKeyword.value; q.supplierName = supplierKeyword.value }
  listSupplier(q).then(res => {
    supplierRows.value = (res && res.data && Array.isArray(res.data.rows)) ? res.data.rows : []
    currentSupplier.value = null
  }).catch(() => { supplierRows.value = [] }).finally(() => { supplierLoading.value = false })
}
function confirmSupplier() {
  if (!currentSupplier.value) return
  form.value.supplierId = currentSupplier.value.id
  form.value.supplierNo = currentSupplier.value.supplierNo
  form.value.supplierName = currentSupplier.value.supplierName
  supplierDialogOpen.value = false
}
function clearSupplier() {
  form.value.supplierId = null
  form.value.supplierNo = null
  form.value.supplierName = null
}
function goShipmentCost() {
  router.push({ path: '/noon-logistics/shipment-cost', query: siteFilter.value ? { siteCode: siteFilter.value } : {} })
}
function onCurrencyChange(val) {
  form.value.items.forEach(it => {
    it.currency = val
    if (val === 'CNY') it.fxRate = 1
  })
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function resetQuery() { proxy.resetForm("queryRef"); handleQuery() }
function handleSelectionChange(sel) { selectedOrders.value = sel; ids.value = sel.map(i => i.id); single.value = sel.length !== 1 }
function goFirstLeg() {
  const orders = selectedOrders.value
  if (!orders.length) return
  if (new Set(orders.map(o => o.siteCode)).size !== 1) { proxy.$modal.msgWarning("一个头程只能包含同一站点的采购单"); return }
  if (orders.some(o => !["CONFIRMED", "PARTIAL_RECEIVED", "RECEIVED", "CLOSED"].includes(o.status))) { proxy.$modal.msgWarning("请先确认采购单，草稿不能加入头程"); return }
  router.push({ path: "/noon-logistics/shipment-cost", query: { firstLegPoIds: orders.map(o => o.id).join(","), firstLegSite: orders[0].siteCode } })
}
function handleAdd() { reset(); open.value = true; title.value = "添加采购单" }
function handleUpdate(row) {
  const selected = row || orderList.value.find(i => i.id === ids.value[0])
  if (selected && selected.status && selected.status !== 'DRAFT') {
    proxy.$modal.msgWarning("仅草稿状态采购单可修改")
    return
  }
  reset()
  const _id = selected && selected.id
  if (!_id) return
  getOrder(_id).then(async res => {
    const o = res.data || {}
    const catalog = new Map(skuCatalog.value.map(s => [String(s.id), s]))
    const missing = new Set((o.items || []).map(it => String(it.skuId)).filter(id => !catalog.has(id)))
    await Promise.all([...missing].map(id => getSku(id).then(r => catalog.set(id, r.data)).catch(() => {})))
    form.value = {
      id: o.id,
      orderNo: o.orderNo,
      supplierId: o.supplierId,
      supplierNo: o.supplierId ? (supplierCatalog.value.find(s => s.id === o.supplierId)?.supplierNo || null) : null,
      supplierName: o.supplierId ? (supplierCatalog.value.find(s => s.id === o.supplierId)?.supplierName || null) : null,
      siteCode: o.siteCode,
      currency: o.currency || 'CNY',
      paidAmount: o.paidAmount != null ? Number(o.paidAmount) : null,
      source: o.source || 'MANUAL',
      sourceRefNo: o.sourceRefNo,
      items: Array.isArray(o.items) && o.items.length
        ? o.items.map(it => ({
            displayKey: ++itemSequence,
            skuId: it.skuId,
            imageUrl: catalog.get(String(it.skuId))?.imageUrl || null,
            skuCode: catalog.get(String(it.skuId))?.skuCode || null,
            skuName: catalog.get(String(it.skuId))?.nameEn || null,
            qtyOrdered: it.qtyOrdered,
            unitPrice: normalizeUnitPrice(it.unitPrice),
            currency: it.currency || o.currency || 'CNY',
            fxRate: it.fxRate != null ? Number(it.fxRate) : 1
          }))
        : [newItem()]
    }
    open.value = true
    title.value = "修改采购单"
  })
}
function submitForm() {
  proxy.$refs["orderRef"].validate(valid => {
    if (!valid) return
    const payload = {
      orderNo: form.value.id ? form.value.orderNo : null,
      supplierId: form.value.supplierId || null,
      siteCode: form.value.siteCode,
      currency: form.value.currency,
      paidAmount: form.value.paidAmount,
      source: form.value.source,
      sourceRefNo: form.value.sourceRefNo,
      // 排序仅供查看，提交时恢复初始顺序，新行按添加顺序附后。
      items: [...form.value.items].sort(originalOrder).map(it => ({
        skuId: it.skuId,
        qtyOrdered: it.qtyOrdered,
        unitPrice: normalizeUnitPrice(it.unitPrice),
        currency: it.currency || form.value.currency,
        fxRate: it.fxRate
      }))
    }
    const op = form.value.id != null ? updateOrder(form.value.id, payload) : addOrder(payload)
    op.then(() => { proxy.$modal.msgSuccess("操作成功"); open.value = false; getList() })
  })
}
function handleDelete(row) {
  proxy.$modal.confirm(`确定删除草稿采购单 ${row.orderNo} 吗？`).then(() => deleteDraftOrder(row.id)).then(() => {
    proxy.$modal.msgSuccess('采购单已删除'); getList()
  }).catch(() => {})
}
function handleConfirm(row) {
  confirmOrder(row.id).then(() => { proxy.$modal.msgSuccess("已确认"); getList() })
}
function handleClose(row) {
  closeOrder(row.id).then(() => { proxy.$modal.msgSuccess("已关单"); getList() })
}
function fillReceiveForm(row, o) {
  const items = Array.isArray(o.items) ? o.items : []
  receiveForm.orderId = row.id
  receiveForm.lines = items.map(it => {
    const remain = Number(it.qtyOrdered || 0) - Number(it.qtyReceived || 0)
    return { itemId: it.id, skuId: it.skuId, qtyOrdered: it.qtyOrdered, qtyReceived: it.qtyReceived, remain: remain, qty: remain > 0 ? remain : 0 }
  })
  receiveTitle.value = "采购收货 - " + (o.orderNo || row.orderNo)
}
function handleReceive(row) {
  getOrder(row.id).then(res => {
    const o = res.data || {}
    const pending = getPending(row.id)
    if (!pending) {
      // 无未确认请求：生成新键并暂存，打开弹窗
      receiveForm.requestId = newRequestId()
      setPending(row.id, receiveForm.requestId)
      fillReceiveForm(row, o)
      receiveOpen.value = true
      return
    }
    // 有未确认请求：先查结果，避免响应不明时重复入账（契约 v2.1）
    getReceiptResult(pending).then(rr => {
      const result = rr && rr.data
      if (result) {
        // 已入账：展示结果与提示，清掉 pending；用户如需再收须关闭重开生成新键
        clearPending(row.id)
        proxy.$modal.msgWarning("上次收货请求已成功入账（未重复入账）；如需继续收货请关闭本单后重新打开")
        getList()
        return
      }
      // requestId 不存在/已回滚：复用原键安全，继续打开弹窗
      receiveForm.requestId = pending
      fillReceiveForm(row, o)
      receiveOpen.value = true
    }).catch(() => {
      // 查询被拒（如无权限）：提示且不提交
      proxy.$modal.msgWarning("上次收货请求查询失败或无权限，请刷新后重试")
    })
  })
}
function submitReceive() {
  const lines = receiveForm.lines
    .filter(l => l.qty != null && l.qty > 0)
    .map(l => ({ itemId: l.itemId, qty: Number(l.qty) }))
  if (!lines.length) {
    proxy.$modal.msgWarning("请至少填写一行的本次收货数量")
    return
  }
  // 提交前确保 pending 已记录（响应丢失时重开可查询，不重复入账）
  setPending(receiveForm.orderId, receiveForm.requestId)
  receiveGoods({ orderId: receiveForm.orderId, lines, requestId: receiveForm.requestId }).then(res => {
    // 幂等重放：同一 requestId 已入账过，后端返回首次结果并标记 replayed，不重复计数
    if (res && res.data && res.data.replayed === true)
      proxy.$modal.msgWarning("该收货请求已处理，未重复入账（幂等重放）")
    else
      proxy.$modal.msgSuccess("收货成功")
    clearPending(receiveForm.orderId) // 明确成功，清除未确认标记
    receiveOpen.value = false; getList()
  })
  // 提交失败/响应未知时保留 pending，重开弹窗会先查询再决定是否复用
}
let loadingRouteSkus = false
async function initFromRoute() {
  if (route.path !== '/noon-purchasing/order' || loadingRouteSkus) return
  const raw = route.query?.skuIds || route.query?.skuId
  if (!raw) return
  const values = [...new Set(String(raw).split(',').map(Number))]
  if (values.length > 100 || values.some(x => !Number.isSafeInteger(x) || x <= 0)) {
    proxy.$modal.msgWarning('所选商品编号无效或超过 100 个'); return
  }
  loadingRouteSkus = true
  try {
    const rows = await Promise.all(values.map(id => getSku(id).then(r => r.data)))
    if (rows.some(x => !x || x.status !== 'ACTIVE')) { proxy.$modal.msgWarning('所选商品不存在或已停用，请重新选择'); return }
    handleAdd()
    rows.forEach((sku, index) => { if (index) form.value.items.push(newItem()); applySkuToItem(index, sku) })
    const existing = new Set(skuCatalog.value.map(x => x.id))
    skuCatalog.value.push(...rows.filter(x => !existing.has(x.id)))
    const query = { ...route.query }; delete query.skuIds; delete query.skuId
    router.replace({ path: route.path, query })
  } catch { proxy.$modal.msgWarning('加载所选商品失败，请重新选择') }
  finally { loadingRouteSkus = false }
}
watch(() => [route.path, route.query.skuIds, route.query.skuId], initFromRoute)
function findOrderFromRoute() {
  if (route.path !== '/noon-purchasing/order' || !route.query.findOrder) return
  if (route.query.siteCode) siteStore.setSite(String(route.query.siteCode))
  queryParams.value.orderNo = String(route.query.findOrder)
  queryParams.value.pageNum = 1
  getList()
  const query = { ...route.query }; delete query.findOrder; delete query.siteCode
  router.replace({ path: route.path, query })
}
watch(() => [route.path, route.query.findOrder], findOrderFromRoute)
loadSkuCatalog()
loadSupplierCatalog()
onMounted(initFromRoute)
onMounted(findOrderFromRoute)
getList()
</script>

<style scoped>
.item-sort-tools { display: flex; align-items: center; flex-wrap: wrap; width: 100%; margin-bottom: 8px; }
.item-sort-tools span { margin-left: 10px; color: var(--el-text-color-secondary); font-size: 12px; }
.item-grip { display: inline-flex; padding: 6px; vertical-align: middle; cursor: grab; touch-action: none; color: var(--el-text-color-secondary); font-size: 16px; }
.item-grip:hover { color: var(--el-color-primary); }
.item-grip:active { cursor: grabbing; }
</style>
