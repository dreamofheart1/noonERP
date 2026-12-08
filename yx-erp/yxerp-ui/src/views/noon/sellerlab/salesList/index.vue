<template>
  <div class="app-container">
    <el-alert type="warning" :closable="false" show-icon>
      每条 item_nr 表示一件商品；编号后缀 -1、-2 等表示同一批订单中的顺序。完整编号作为明细标识，同站点按 (站点, item_nr) 去重。
      新同步的下单与送达时间按 AE/SA 样本 UTC 转北京时间，保留原文；旧记录及其他格式需核对，发运时间时区尚未核实。非公开内部接口、单进程约 3 秒限速。
    </el-alert>

    <el-form :inline="true" style="margin-top:12px">
      <el-form-item label="站点">
        <el-select v-model="queryParams.siteCode" style="width:100px">
          <el-option label="AE" value="AE" />
          <el-option label="SA" value="SA" />
        </el-select>
      </el-form-item>
      <el-form-item label="开始日期"><el-date-picker v-model="dateRange[0]" type="date" value-format="YYYY-MM-DD" placeholder="开始" /></el-form-item>
      <el-form-item label="结束日期"><el-date-picker v-model="dateRange[1]" type="date" value-format="YYYY-MM-DD" placeholder="结束" /></el-form-item>
      <el-form-item label="拉取页数"><el-input-number v-model="maxPages" :min="1" :max="100" style="width:110px" /></el-form-item>
      <el-form-item>
        <el-button type="primary" icon="Search" @click="handleQuery">查询</el-button>
        <el-button type="warning" icon="RefreshRight" :loading="syncing" @click="handleSync"
                   v-hasPermi="['noon:masterdata:sku:save']">从Noon拉取</el-button>
      </el-form-item>
    </el-form>

    <el-table v-loading="loading" :data="rows" border>
      <el-table-column label="编号(item_nr)" prop="itemNr" width="200" show-overflow-tooltip />
      <el-table-column label="订单组（按后缀推断）" prop="orderGroupHint" width="180" show-overflow-tooltip />
      <el-table-column label="数量" prop="unitQty" width="70" align="center" />
      <el-table-column label="站点" prop="siteCode" width="70" align="center" />
      <el-table-column label="Partner SKU" prop="partnerSku" show-overflow-tooltip />
      <el-table-column label="状态" prop="status" width="110" align="center" />
      <el-table-column label="履约模式" prop="fulfillmentModel" width="130" show-overflow-tooltip />
      <el-table-column label="下单时间" prop="orderTs" width="170" />
      <el-table-column label="下单时间口径" width="150"><template #default="s">{{ { SAMPLE_UTC:'UTC样本换算', EXPLICIT:'带时区换算', UNKNOWN:'时区待核', INVALID:'时间无效' }[s.row.orderTimeBasis] || '旧记录待核' }}</template></el-table-column>
      <el-table-column label="发运时间（时区待核）" prop="shipmentTs" width="170" />
      <el-table-column label="送达时间" prop="deliveredTs" width="170" />
      <el-table-column label="送达时间口径" width="150"><template #default="s">{{ { SAMPLE_UTC:'UTC样本换算', EXPLICIT:'带时区换算', UNKNOWN:'时区待核', INVALID:'时间无效' }[s.row.deliveredTimeBasis] || '旧记录或未送达' }}</template></el-table-column>
      <el-table-column label="运单号" prop="awbNr" width="150" show-overflow-tooltip />
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="queryParams.pageNum" v-model:limit="queryParams.limit"
                @pagination="getList" />
  </div>
</template>

<script setup name="NoonSalesList">
import { listSalesItems, syncSalesItems } from '@/api/noon/sellerlab'
const { proxy } = getCurrentInstance()
const rows = ref([])
const total = ref(0)
const loading = ref(true)
const syncing = ref(false)
const dateRange = ref([])
const maxPages = ref(5)
const queryParams = ref({ pageNum: 1, limit: 50, siteCode: 'AE' })

function getList() {
  loading.value = true
  const { pageNum, ...rest } = queryParams.value
  // 列表按日期筛选，与"拉取"使用同一区间，避免误以为无条件全量
  const params = { ...rest, offset: (pageNum - 1) * queryParams.value.limit }
  if (dateRange.value && dateRange.value.length === 2) {
    params.fromDate = dateRange.value[0]
    params.toDate = dateRange.value[1]
  }
  listSalesItems(params).then(res => {
    const p = res.data || {}
    rows.value = p.rows || []
    total.value = Number(p.total || 0)
    loading.value = false
  }).catch(() => { loading.value = false })
}
function handleQuery() { queryParams.value.pageNum = 1; getList() }
function handleSync() {
  if (!dateRange.value || dateRange.value.length !== 2) { proxy.$modal.msgWarning('请选择日期区间'); return }
  proxy.$modal.confirm('将按约3秒间隔拉取官方Sales明细；有相应权限时，会处理已确认期初后的送达商品并扣减库存。是否继续？').then(() => {
    syncing.value = true
    syncSalesItems({ siteCode: queryParams.value.siteCode, fromDate: dateRange.value[0], toDate: dateRange.value[1], maxPages: maxPages.value })
      .then(res => {
        syncing.value = false
        const r = res.data || {}
        const tail = r.truncated ? '（已达页数上限，可能只同步了部分，可增大拉取页数后继续）' : ''
        proxy.$modal.msgSuccess(`平台${r.platformRows || 0}条，写入${r.writtenRows || 0}条，已处理${r.postedRows || 0}条，待核${r.reviewRows || 0}条${tail}`)
        handleQuery()
      }).catch(() => { syncing.value = false })
  }).catch(() => {})
}
getList()
</script>
