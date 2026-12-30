<template>
  <el-card v-if="head.status !== 'CANCELLED'" style="margin-top:16px">
    <template #header>
      <div style="display:flex;align-items:center;justify-content:space-between">
        <span>装箱明细 · {{ boxes.length }} 箱</span>
        <el-button type="primary" plain icon="Download" :loading="exporting" :disabled="saving" @click="exportExcel">下载装箱单 Excel</el-button>
      </div>
    </template>
    <el-table :data="summary" border size="small">
      <el-table-column label="采购单" prop="order_no"/>
      <el-table-column label="SKU" prop="sku_code"/>
      <el-table-column label="采购行" prop="item_id"/>
      <el-table-column label="采购数量" prop="qty_ordered"/>
      <el-table-column label="已装" prop="packed"/>
      <el-table-column label="剩余"><template #default="{row}"><el-text :type="row.left<0?'danger':row.left?'warning':'success'">{{row.left}}</el-text></template></el-table-column>
    </el-table>
    <fieldset :disabled="saving">
      <div v-if="editable" class="line">
        <el-select v-model="chosen" placeholder="选择采购明细" style="width:320px">
          <el-option v-for="r in summary" :key="r.item_id" :value="r.item_id" :label="label(r)" :disabled="r.left<=0"/>
        </el-select>
        每箱 <el-input-number v-model="size" :min="1" :precision="0" size="small"/> 件
        <el-button :disabled="!selected || selected.left<=0 || !size" @click="split">剩余数量快捷分箱</el-button>
        <el-button @click="addBox()">新增箱子</el-button>
      </div>
      <section v-for="(b,i) in boxes" :key="i">
        <div class="line">
          箱号 <el-input v-model="b.number" :disabled="!editable" maxlength="64" style="width:110px"/>
          <label v-for="(title,key) in fields" :key="key">{{title}}
            <el-input-number v-model="b[key]" :disabled="!editable" :controls="false" :min="0" placeholder="选填" style="width:90px"/>
          </label>
          <el-button v-if="editable" type="danger" link @click="boxes.splice(i,1)">移除箱子</el-button>
        </div>
        <div class="line" v-for="(l,j) in b.lines" :key="j">
          <el-select v-model="l.itemId" filterable :disabled="!editable" placeholder="选择商品" style="width:min(440px, 100%)">
            <el-option v-for="r in summary" :key="r.item_id" :value="r.item_id" :label="label(r)"/>
          </el-select>
          <el-input-number v-model="l.qty" :disabled="!editable" :min="1" :precision="0"/> 件
          <el-button v-if="editable && b.lines.length>1" link @click="b.lines.splice(j,1)">移除商品</el-button>
        </div>
        <el-button v-if="editable" link type="primary" @click="b.lines.push({qty:1})">＋ 本箱添加商品</el-button>
      </section>
      <el-button v-if="editable" type="primary" :loading="saving" @click="save">保存装箱明细</el-button>
    </fieldset>
  </el-card>
</template>
<script setup>
import {ref,computed} from 'vue'
import { download } from '@/utils/request'
import { ElMessage } from 'element-plus'
import {checkPermi} from '@/utils/permission'
import {savePacking} from '@/api/noon/logistics/firstLeg'
const props=defineProps({head:Object})
const editable=props.head.status==='DRAFT' && checkPermi(['noon:inventory:shipment:create'])
const fields={weight:'重量 kg',length:'长 cm',width:'宽 cm',height:'高 cm'}
const boxes=ref(JSON.parse(JSON.stringify(props.head.boxes||[])))
const savedBoxes=ref(JSON.stringify(boxes.value))
const exporting=ref(false)
async function exportExcel(){
  if(savedBoxes.value!==JSON.stringify(boxes.value)) return ElMessage.warning('请先保存装箱明细后再下载')
  if(!boxes.value.length) return ElMessage.warning('请先录入并保存装箱明细')
  const no=props.head.shipment_no.replace(/[^a-zA-Z0-9_-]/g,'-')
  exporting.value=true
  try {
    await download(`/noon/inventory/first-leg/${props.head.id}/packing.xls`, {}, `装箱单-${no}.xls`, {timeout:90000,headers:{'Content-Type':'application/x-www-form-urlencoded',repeatSubmit:false}})
  } finally { exporting.value=false }
}
const revision=ref(props.head.revision), chosen=ref(), size=ref(10), saving=ref(false)
const label=r=>r.sku_code+' · '+r.order_no+' · 行 '+r.item_id
const summary=computed(()=>{
  const totals=new Map()
  for(const b of boxes.value) for(const l of b.lines) totals.set(l.itemId,(totals.get(l.itemId)||0)+(l.qty||0))
  return props.head.items.map(r=>{
    const packed=totals.get(r.item_id)||0
    return {...r,packed,left:r.qty_ordered-packed}
  })
})
const selected=computed(()=>summary.value.find(r=>r.item_id===chosen.value))
function addBox(itemId,qty=1){
  let n=boxes.value.length+1
  while(boxes.value.some(b=>b.number.trim()===String(n).padStart(2,'0'))) n++
  boxes.value.push({number:String(n).padStart(2,'0'),lines:[{itemId,qty}]})
}
function split(){
  const left=selected.value.left
  if(Math.ceil(left/size.value)>500) return ElMessage.warning('一次最多生成500箱，请调整每箱件数')
  for(let n=left;n>0;n-=size.value) addBox(chosen.value,Math.min(n,size.value))
}
async function save(){
  if(summary.value.some(r=>r.left<0)) return ElMessage.warning('装箱数量超过采购数量')
  if(boxes.value.some(b=>!b.number.trim()||b.lines.some(l=>!l.itemId||!l.qty))) return ElMessage.warning('请填写箱号、商品和数量')
  saving.value=true
  try{
    const snapshot=JSON.stringify(boxes.value)
    const res=await savePacking(props.head.id,{revision:revision.value,boxes:boxes.value})
    savedBoxes.value=snapshot
    revision.value=res.data
    ElMessage.success('装箱明细已保存')
  }finally{saving.value=false}
}
</script>
<style scoped>
fieldset{border:0;padding:0;min-width:0}
.line{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin:12px 0}
section{padding:4px 16px 12px;border:1px solid var(--el-border-color);border-radius:6px;margin:12px 0}
</style>
