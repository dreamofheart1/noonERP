<template>
  <div class="app-container">
    <el-form :inline="true" @submit.prevent="search">
      <el-form-item label="站点"><el-select v-model="site" clearable placeholder="全部授权站点" style="width:150px"><el-option v-for="item in siteOptions" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
      <el-form-item label="Partner SKU"><el-input v-model="sku" clearable placeholder="输入商品编码" @keyup.enter="search" /></el-form-item>
      <el-form-item><el-button type="primary" icon="Search" @click="search">查询</el-button></el-form-item>
    </el-form>
    <el-row class="mb8"><NoonSyncButton @completed="load" /></el-row>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column label="图片" width="85"><template #default="{row}"><el-image v-if="row.image_url" :src="row.image_url" fit="contain" style="width:50px;height:50px" /><span v-else>—</span></template></el-table-column>
      <el-table-column label="Partner SKU" prop="partner_sku" min-width="155" show-overflow-tooltip />
      <el-table-column label="商品名称" prop="name_en" min-width="180" show-overflow-tooltip />
      <el-table-column label="站点" prop="site_code" width="80" />
      <el-table-column label="Offer 编号" prop="offer_code" min-width="150" show-overflow-tooltip />
      <el-table-column label="价格" min-width="110"><template #default="{row}">{{ row.price == null ? '—' : `${row.price} ${row.currency || ''}` }}</template></el-table-column>
      <el-table-column label="销售状态" min-width="100"><template #default="{row}">{{ row.seller_status == null ? '未知' : (row.seller_status ? '启用' : '停用') }}</template></el-table-column>
      <el-table-column label="上架状态" min-width="100"><template #default="{row}">{{ row.live_status == null ? '未知' : (row.live_status ? '可购买' : '不可购买') }}</template></el-table-column>
      <el-table-column label="同步时间" prop="synced_at" min-width="170" />
    </el-table>
    <pagination v-show="total > 0" :total="total" v-model:page="page" v-model:limit="limit" @pagination="load" />
  </div>
</template>
<script setup name="NoonSiteOffer">
import request from '@/utils/request'
import useSiteStore from '@/store/modules/site'
import NoonSyncButton from '../components/NoonSyncButton.vue'
const store = useSiteStore()
const siteOptions = computed(() => store.siteOptions.filter(option => ['AE', 'SA'].includes(option.value)))
const site = ref(['AE', 'SA'].includes(store.siteCode) ? store.siteCode : '')
const sku = ref(''), rows = ref([]), total = ref(0), page = ref(1), limit = ref(20), loading = ref(false)
let version = 0
async function load() {
  const current = ++version
  loading.value = true
  try {
    const res = await request({ url: '/noon/sync/site-offers', params: { siteCode: site.value || undefined, sku: sku.value, offset: (page.value - 1) * limit.value, limit: limit.value } })
    if (version === current) { rows.value = res.data?.rows || []; total.value = Number(res.data?.total || 0) }
  } finally { if (version === current) loading.value = false }
}
function search() { page.value = 1; load() }
watch(() => store.siteCode, value => { site.value = ['AE', 'SA'].includes(value) ? value : ''; search() })
load()
</script>
