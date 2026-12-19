<template>
  <div class="app-container">
    <section class="panel">
      <h3>从 Noon 拉取库存流水</h3>
      <el-form inline>
        <el-form-item label="站点">
          <el-select v-model="site" style="width:110px">
            <el-option v-for="s in sites" :key="s" :value="s" :label="s"/>
          </el-select>
        </el-form-item>
        <el-form-item label="入账日期">
          <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" />
        </el-form-item>
        <el-form-item v-hasPermi="['noon:masterdata:sku:save']">
          <el-button type="primary" :disabled="busy || !range?.length" @click="sync(false)">按日期拉取</el-button>
          <el-button icon="Refresh" :disabled="busy || !coverage.days" @click="sync(true)">增量更新</el-button>
        </el-form-item>
      </el-form>
      <div class="hint">按站点分开保存。重复拉取会替换所选日期的流水。增量更新从首个缺口或最近进度往前回查 7 天。</div>
      <el-alert v-if="progress.message" :title="progress.message" :type="progress.running ? 'info' : progress.message.includes('未完成') ? 'warning' : 'success'" :closable="false" show-icon />
    </section>
    <section class="panel">
      <h3>查询库存流水</h3>
      <el-form inline @submit.prevent="search">
        <el-form-item label="站点">
          <el-select v-model="querySite" style="width:110px">
            <el-option v-for="s in sites" :key="s" :value="s" :label="s"/>
          </el-select>
        </el-form-item>
        <el-form-item label="SKU"><el-input v-model="sku" placeholder="Partner SKU / Noon SKU" clearable @keyup.enter="search"/></el-form-item>
        <template v-if="!comparing">
          <el-form-item label="类型">
            <el-select v-model="type" clearable placeholder="全部类型" style="width:230px">
              <el-option v-for="t in types" :key="t" :value="t" :label="label(t)"/>
            </el-select>
          </el-form-item>
          <el-form-item label="入账日期">
            <el-date-picker v-model="dates" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" />
          </el-form-item>
        </template>
        <el-form-item>
          <el-button type="primary" icon="Search" @click="search">查询</el-button>
          <el-button @click="reset">重置</el-button>
          <el-button :disabled="!querySite" @click="comparing=!comparing">{{ comparing?'返回流水':'核对最新快照' }}</el-button>
        </el-form-item>
      </el-form>
      <div class="hint">{{ querySite }} · {{ period.days ? '已拉取 '+period.firstDay+' 至 '+period.lastDay+'，中间缺 '+period.gaps+' 天' : '暂无流水报表' }}</div>
      <template v-if="comparing">
        <el-alert type="warning" :closable="false" :title="'快照 '+(captured || '—')+' · 按 Partner SKU 汇总已拉取至快照当日的全部流水，假设期初为零。历史缺失、当天时差或编码不一致会影响差异，不能直接认定丢失。'"/>
        <el-checkbox v-model="onlyDiff">只看差异</el-checkbox>
        <el-table v-loading="loading" :data="comparison" border>
          <el-table-column label="Partner SKU" min-width="180"><template #default="{row}">
            <el-button link type="primary" @click="detail(row.partner_sku)">{{ row.partner_sku || '未提供' }}</el-button>
          </template></el-table-column>
          <el-table-column prop="balance" label="流水净额（件）"/>
          <el-table-column prop="snapshot" label="快照可售＋不可售"/>
          <el-table-column prop="difference" label="流水净额 − 快照"/>
          <el-table-column label="记录情况"><template #default="{row}">{{ !row.listed?'快照未列出':!row.recorded?'流水未列出':'两边均有' }}</template></el-table-column>
        </el-table>
      </template>
      <template v-else>
        <div class="summary">共 {{ totals.total }} 条　筛选范围内净变动 <strong>{{ totals.net }}</strong> 件</div>
        <el-table v-loading="loading" :data="rows" border>
          <el-table-column prop="posted_date" label="入账日期" width="118"/>
          <el-table-column prop="partner_sku" label="Partner SKU" min-width="150"/>
          <el-table-column label="流水类型" min-width="180"><template #default="{row}">{{ label(row.transaction_type) }}</template></el-table-column>
          <el-table-column label="变动（件）" width="105" align="right"><template #default="{row}">
            <strong :style="{color:row.quantity<0?'#bf452f':'#087964'}">{{ row.quantity>0?'+':'' }}{{row.quantity}}</strong>
          </template></el-table-column>
          <el-table-column prop="warehouse_code" label="官方仓" width="110"/>
          <el-table-column prop="document_number" label="单据号" min-width="160"/>
          <el-table-column prop="item_nr" label="销售明细号" min-width="185"/>
          <el-table-column prop="reason" label="原因" min-width="155"/>
          <el-table-column prop="sku" label="Noon SKU" min-width="240"/>
          <el-table-column prop="barcode" label="条码" min-width="155"/>
          <el-table-column prop="awb" label="退仓运单" min-width="155"/>
        </el-table>
        <el-pagination v-model:current-page="page" :page-size="50" :total="Number(totals.total)" layout="total, prev, pager, next" @current-change="load"/>
      </template>
    </section>
  </div>
</template>

<script setup>
import useSiteStore from '@/store/modules/site'
import request from '@/utils/request'
const store=useSiteStore()
const sites=computed(()=>store.siteOptions.map(o=>o.value).filter(s=>['AE','SA'].includes(s)))
const initial=()=>sites.value.includes(store.siteCode)?store.siteCode:sites.value[0]
const site=ref(initial()),querySite=ref(initial()),range=ref([]),dates=ref([])
const base='/noon/fbn-movements'
const get=(path,params)=>request({url:base+path,method:'get',params}).then(r=>r.data)
const states=reactive({})
const coverage=computed(()=>states[site.value]?.coverage||{})
const progress=computed(()=>states[site.value]?.progress||{})
const period=computed(()=>states[querySite.value]?.coverage||{})
const starting=ref(false),busy=computed(()=>!site.value||starting.value||progress.value.running)
const page=ref(1),sku=ref(''),type=ref(''),types=ref([]),rows=ref([]),totals=ref({total:0,net:0})
const loading=ref(false),comparing=ref(false),onlyDiff=ref(false),captured=ref('')
const names={'Inbound Received':'收货入仓','Customer Shipment':'客户发货','Return Reinbound':'退货回仓','Lost and Found':'丢失与找回','Warehouse Transfer':'仓间调拨',Dispose:'弃置',Relabel:'重新贴标'}
const label=t=>names[t]?names[t]+' · '+t:t
const comparison=computed(()=>rows.value.filter(r=>(!onlyDiff.value||Number(r.difference)!==0)&&
  (r.partner_sku||'').toLowerCase().includes(sku.value.trim().toLowerCase())))
let version=0
async function load(){
  const n=++version,siteCode=querySite.value
  rows.value=[]
  captured.value=''
  if(!siteCode)return
  loading.value=true
  try{
    const result=comparing.value?await get('/compare',{siteCode}):await get('',{siteCode,sku:sku.value,type:type.value,
      from:dates.value?.[0],to:dates.value?.[1],offset:(page.value-1)*50})
    if(n!==version)return
    rows.value=result.rows
    if(comparing.value)captured.value=result.capturedAt
    else {totals.value=result.totals;types.value=result.types}
  }finally{if(n===version)loading.value=false}
}
function search(){page.value=1;load()}
function reset(){sku.value='';dates.value=[];type.value='';onlyDiff.value=false;search()}
function detail(code){sku.value=code;type.value='';dates.value=[];comparing.value=false}
let timer,round=0
async function poll(){
  clearTimeout(timer)
  const n=++round
  const selected=new Set([site.value,querySite.value,...Object.keys(states).filter(s=>states[s].progress.running)])
  try{
    await Promise.all([...selected].filter(Boolean).map(async siteCode=>{
      const result=await get('/status',{siteCode})
      if(n!==round)return
      const done=states[siteCode]?.progress.running&&!result.progress.running
      states[siteCode]=result
      if(done&&siteCode===querySite.value)search()
    }))
  }finally{
    if(n===round&&Object.values(states).some(s=>s.progress.running))timer=setTimeout(poll,5000)
  }
}
async function sync(incremental){
  const siteCode=site.value
  starting.value=true
  try{
    const params=incremental?{siteCode}:{siteCode,from:range.value[0],to:range.value[1]}
    await request({url:base+'/sync',method:'post',params})
    await poll()
  }finally{starting.value=false}
}
watch([()=>store.siteCode,sites],()=>{site.value=querySite.value=initial()})
watch([site,querySite],poll,{immediate:true})
watch(querySite,reset,{immediate:true})
watch(comparing,search)
onBeforeUnmount(()=>{round++;clearTimeout(timer)})
</script>

<style scoped>
.panel {padding:16px 20px;margin-bottom:16px;border:1px solid var(--el-border-color-light);border-radius:8px}
h3 {margin:0 0 18px;font-size:16px}
.hint {color:var(--el-text-color-secondary);font-size:13px;margin-bottom:8px}
.summary,.el-pagination {margin:14px 0}
</style>
