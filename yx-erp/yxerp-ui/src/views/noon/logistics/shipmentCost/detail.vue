<template>
  <div class="app-container" v-loading="loading">
    <el-button icon="ArrowLeft" @click="router.push('/noon-logistics/shipment-cost')">返回头程列表</el-button>
    <el-card v-if="head" style="margin-top:16px">
      <template #header>头程运输单详情</template>
      <el-descriptions :column="3" border>
        <el-descriptions-item label="头程单号">{{ head.shipment_no }}</el-descriptions-item>
        <el-descriptions-item label="站点">{{ head.site_code }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ status(head.status) }}</el-descriptions-item>
        <el-descriptions-item label="承运商">{{ head.carrier || '未填写' }}</el-descriptions-item>
        <el-descriptions-item label="运单号">{{ head.tracking_no || '未填写' }}</el-descriptions-item>
        <el-descriptions-item label="运费">{{ head.freight_amount == null ? '未填写' : `${head.freight_amount} ${head.currency}` }}</el-descriptions-item>
        <el-descriptions-item label="创建时间">{{ head.created_at || '—' }}</el-descriptions-item>
        <el-descriptions-item label="发运时间">{{ head.shipped_at || '—' }}</el-descriptions-item>
        <el-descriptions-item label="到海外时间">{{ head.arrived_at || '—' }}</el-descriptions-item>
        <el-descriptions-item label="备注" :span="3">{{ head.remark || '—' }}</el-descriptions-item>
      </el-descriptions>
    </el-card>
    <el-card v-if="head" style="margin-top:16px">
      <template #header>关联采购单及商品</template>
      <el-alert title="商品数量为采购单数量；一个采购单整体进入一个头程。" type="info" :closable="false" style="margin-bottom:12px" />
      <el-table :data="head.items" border>
        <el-table-column label="采购单号" min-width="190"><template #default="s"><el-button link type="primary" v-hasPermi="['noon:purchasing:order:list']" @click="openOrder(s.row)">{{ s.row.order_no }}</el-button></template></el-table-column>
        <el-table-column label="商品图片" width="90"><template #default="s"><el-image v-if="s.row.image_url" :src="s.row.image_url" fit="contain" style="width:56px;height:56px" /><span v-else>无图片</span></template></el-table-column>
        <el-table-column label="SKU 编码" prop="sku_code" min-width="140" />
        <el-table-column label="商品名称" prop="name_en" min-width="160" show-overflow-tooltip />
        <el-table-column label="采购数量" prop="qty_ordered" width="100" />
        <el-table-column label="采购已收货" prop="qty_received" width="110" />
        <el-table-column label="单价" width="120"><template #default="s">{{ s.row.unit_price }} {{ s.row.currency }}</template></el-table-column>
      </el-table>
    </el-card>
    <Packing v-if="head" :head="head" />
  </div>
</template>
<script setup name="FirstLegDetail">
import Packing from './Packing.vue'
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getFirstLeg } from '@/api/noon/logistics/firstLeg'
const route=useRoute(), router=useRouter(), head=ref(null), loading=ref(false)
const status=s=>({DRAFT:'待发运',IN_TRANSIT:'运输中',ARRIVED:'已到海外',CANCELLED:'已取消'}[s] || s)
async function load() {
  const id=Number(route.params.id)
  if (!Number.isSafeInteger(id) || id<=0) return
  loading.value=true; head.value=null
  try { const res=await getFirstLeg(id); head.value=res.data }
  finally { loading.value=false }
}
function openOrder(row) { router.push({path:'/noon-purchasing/order',query:{findOrder:row.order_no,siteCode:head.value.site_code}}) }
watch(()=>route.params.id,load,{immediate:true})
</script>
