<template>
  <div class="app-container">
    <el-alert type="info" :closable="false" show-icon title="每个站点每天显示最新一次成功拉取的库存快照，历史快照不会修改系统库存。" />
    <div v-if="!selected" class="conditions"><div class="conditions-title">从 Noon 拉取</div>
      <el-form :inline="true"><el-form-item label="站点"><el-select v-model="syncSite" style="width:100px" :disabled="syncing"><el-option label="AE" value="AE" /><el-option label="SA" value="SA" /></el-select></el-form-item>
        <el-form-item><el-button type="primary" icon="RefreshRight" :loading="syncing" @click="sync" v-hasPermi="['noon:masterdata:sku:save']">从 Noon 拉取</el-button></el-form-item>
      </el-form>
    </div>
    <div class="conditions"><div class="conditions-title">{{ selected ? '快照详情' : '查询库存快照' }}</div>
    <el-form :inline="true">
      <el-form-item label="站点"><el-select v-model="site" style="width:100px" :disabled="!!selected"><el-option label="AE" value="AE" /><el-option label="SA" value="SA" /></el-select></el-form-item>
      <el-form-item v-if="!selected"><el-button icon="Refresh" @click="loadRuns">查询</el-button></el-form-item>
      <el-form-item v-else><el-button icon="ArrowLeft" @click="back">返回快照列表</el-button></el-form-item>
    </el-form>
    </div>
    <template v-if="!selected">
      <el-table v-loading="loading" :data="runs" border>
        <el-table-column label="站点" prop="site_code" width="100" />
        <el-table-column label="拉取时间" prop="captured_at" min-width="180" />
        <el-table-column label="商品记录数" prop="row_count" align="center" />
        <el-table-column label="操作" width="120" align="center"><template #default="{row}"><el-button link type="primary" @click="openRun(row)">查看详情</el-button></template></el-table-column>
      </el-table>
      <pagination v-show="total>0" :total="total" v-model:page="page" v-model:limit="limit" @update:limit="page=1" @pagination="loadRuns" />
    </template>
    <template v-else>
      <el-alert type="info" :closable="false" :title="`${site} 站点快照 · 拉取时间：${selected.captured_at}`" style="margin-bottom:12px" />
      <el-table v-loading="loading" :data="items" border>
        <el-table-column label="图片" width="90" align="center"><template #default="{row}"><el-image v-if="row.image_url" :src="row.image_url" :preview-src-list="[row.image_url]" preview-teleported fit="contain" style="width:60px;height:60px"><template #error>暂无图片</template></el-image><span v-else>暂无图片</span></template></el-table-column>
        <el-table-column label="Partner SKU" prop="partner_sku" show-overflow-tooltip />
        <el-table-column label="Noon SKU" prop="sku" show-overflow-tooltip />
        <el-table-column label="官方仓" prop="warehouse_code" show-overflow-tooltip />
        <el-table-column label="可售" prop="saleable" align="center" />
        <el-table-column label="不可售" prop="non_saleable" align="center" />
        <el-table-column label="数量合计" prop="qty" align="center" />
      </el-table>
      <h3>系统有库存记录、所选快照未匹配到的商品（待核对）</h3>
      <el-alert type="info" :closable="false" title="按当前 Noon 实收仓的库存与所选日期快照匹配；系统库存是当前数量，不代表历史库存。未匹配不代表平台库存为零。" />
      <el-alert v-if="systemOnlyTruncated" type="warning" :closable="false" title="记录超过 200 条，仅显示前 200 条。" />
      <el-table :data="systemOnly" border>
        <el-table-column label="系统 SKU" prop="sku_code" /><el-table-column label="Partner SKU" prop="partner_sku" /><el-table-column label="当前可用" prop="qty_available" /><el-table-column label="当前不可售" prop="qty_unsellable" />
      </el-table>
      <pagination v-show="detailTotal>0" :total="detailTotal" v-model:page="detailPage" v-model:limit="detailLimit" @update:limit="detailPage=1" @pagination="loadItems" />
    </template>
  </div>
</template>
<script setup name="NoonFbnCompare">
import useSiteStore from '@/store/modules/site'
import { listFbnRuns, listFbnRunItems, listFbnSystemOnly, syncFbnInventory } from '@/api/noon/sellerlab'
const { proxy } = getCurrentInstance()
const siteStore = useSiteStore()
const initialSite = ['AE', 'SA'].includes(siteStore.siteCode) ? siteStore.siteCode : 'AE'
const site=ref(initialSite), syncSite=ref(initialSite), runs=ref([]), items=ref([]), selected=ref(null), loading=ref(false), syncing=ref(false)
const systemOnly=ref([]), systemOnlyTruncated=ref(false)
const page=ref(1), limit=ref(20), total=ref(0), detailPage=ref(1), detailLimit=ref(20), detailTotal=ref(0)
let version=0
async function loadRuns(){const current=++version;const currentSite=site.value;loading.value=true;try{const res=await listFbnRuns({siteCode:currentSite,offset:(page.value-1)*limit.value,limit:limit.value});if(current!==version)return;runs.value=res.data?.rows||[];total.value=Number(res.data?.total||0)}finally{if(current===version)loading.value=false}}
async function loadItems(){const current=++version;const runId=selected.value?.id;if(!runId)return;loading.value=true;try{const res=await listFbnRunItems({siteCode:site.value,runId,offset:(detailPage.value-1)*detailLimit.value,limit:detailLimit.value});if(current!==version)return;items.value=res.data?.rows||[];detailTotal.value=Number(res.data?.total||0)}finally{if(current===version)loading.value=false}}
function openRun(row){selected.value=row;detailPage.value=1;items.value=[];systemOnly.value=[];loadItems();const runId=row.id;const currentSite=site.value;listFbnSystemOnly(currentSite,runId).then(res=>{if(selected.value?.id!==runId || site.value!==currentSite)return;const rows=res.data||[];systemOnlyTruncated.value=rows.length>200;systemOnly.value=rows.slice(0,200)}).catch(()=>{if(selected.value?.id===runId)systemOnly.value=[]})}
function back(){selected.value=null;items.value=[];loadRuns()}
function sync(){proxy.$modal.confirm('从 Noon 拉取当前库存快照？同一天列表显示最新一次。').then(async()=>{const currentSite=syncSite.value;syncing.value=true;try{const res=await syncFbnInventory(currentSite);proxy.$modal.msgSuccess(`拉取完成，${res.data?.platformRows||0} 条`);if(site.value===currentSite && !selected.value)await loadRuns()}finally{syncing.value=false}}).catch(()=>{})}
watch(() => siteStore.siteCode, value => {
  if (!['AE', 'SA'].includes(value)) return
  syncSite.value = value
  site.value = value
})
watch(site,()=>{selected.value=null;page.value=1;runs.value=[];loadRuns()})
loadRuns()
</script>
<style scoped>
.conditions { margin-top: 12px; padding: 12px 14px 0; border: 1px solid #e4e7ed; border-radius: 4px; }
.conditions-title { font-weight: 600; margin-bottom: 12px; }
</style>
