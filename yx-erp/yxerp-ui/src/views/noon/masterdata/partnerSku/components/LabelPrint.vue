<template>
  <el-dialog v-model="visible" title="打印商品标签" width="560px" append-to-body destroy-on-close>
    <div class="controls">
      <span>Partner SKU：{{ row?.partnerSku }}</span>
      <span>打印数量：<el-input-number v-model="copies" :min="1" :max="500" :precision="0" size="small" /></span>
    </div>
    <el-alert v-if="error" :title="error" type="warning" :closable="false" show-icon />
    <div v-else class="preview-wrap"><div class="label-preview" ref="preview">
      <svg ref="barcodeSvg" class="barcode"></svg>
      <div class="barcode-text">{{ row?.partnerSku }}</div>
      <div class="noon-sku" ref="noonSkuLine"><span class="noon-sku-label">NOONSKU:</span><span class="noon-sku-value" ref="noonSkuValue">{{ row?.noonSku }}</span></div>
      <div>Brand: Generic</div>
      <div>Model Name:</div>
      <div>Model Number:</div>
      <div class="made-in">MADE IN CHINA</div>
    </div></div>
    <div class="hint">标签默认 60 × 40 毫米，打印时请选择对应纸张，并设为实际大小。</div>
    <template #footer><el-button @click="visible = false">取消</el-button><el-button type="primary" :disabled="!!error" @click="printLabels">打印</el-button></template>
  </el-dialog>
</template>
<script setup>
import JsBarcode from 'jsbarcode'
import { nextTick, ref } from 'vue'
const visible = ref(false)
const row = ref(null)
const copies = ref(1)
const error = ref('')
const barcodeSvg = ref(null)
const noonSkuLine = ref(null)
const noonSkuValue = ref(null)
const preview = ref(null)
async function open(item) {
  row.value = item
  copies.value = 1
  error.value = !item.partnerSku ? '没有 Partner SKU，无法生成条码。' : !item.noonSku ? '没有 Noon SKU，请先补充后再打印。' : ''
  visible.value = true
  await nextTick()
  if (error.value) return
  try {
    JsBarcode(barcodeSvg.value, item.partnerSku, { format: 'CODE128', displayValue: false, margin: 0, height: 55, width: 2 })
    barcodeSvg.value.setAttribute('preserveAspectRatio', 'none')
    const line = noonSkuLine.value
    const context = document.createElement('canvas').getContext('2d')
    const value = noonSkuValue.value
    const originalSize = parseFloat(getComputedStyle(value).fontSize)
    context.font = `bold ${originalSize}px Arial`
    const textWidth = context.measureText(value.textContent).width
    const availableWidth = line.clientWidth - line.querySelector('.noon-sku-label').getBoundingClientRect().width - 5
    const fittedSize = Math.min(originalSize, originalSize * availableWidth / textWidth)
    if (!Number.isFinite(fittedSize) || fittedSize < 6.8) {
      error.value = 'Noon SKU 过长，无法在标签上完整清晰地显示，请检查商品编码。'
      return
    }
    value.style.fontSize = `${fittedSize}px`
  } catch {
    error.value = 'Partner SKU 含有不支持生成 Code 128 条码的字符。'
  }
}
function printLabels() {
  if (error.value || !preview.value) return
  const frame = document.createElement('iframe')
  frame.style.cssText = 'position:fixed;width:0;height:0;border:0;right:0;bottom:0'
  document.body.appendChild(frame)
  const doc = frame.contentDocument
  doc.open()
  doc.write('<!doctype html><html><head><title>商品标签</title></head><body></body></html>')
  doc.close()
  const style = doc.createElement('style')
  style.textContent = `@page { size: 60mm 40mm; margin: 0; } * { box-sizing: border-box; } html, body { margin: 0; padding: 0; font-family: Arial, sans-serif; } .label-preview { width: 60mm; height: 40mm; padding: 2.8mm 4mm; overflow: hidden; font-size: 3mm; line-height: 1.16; display: flex; flex-direction: column; justify-content: space-between; break-after: page; page-break-after: always; } .label-preview:last-child { break-after: auto; page-break-after: auto; } .barcode { width: 100%; height: 7.2mm; } .barcode-text { text-align: center; font-size: 3mm; } .noon-sku { display: flex; align-items: baseline; gap: 1mm; white-space: nowrap; } .noon-sku-label { font-size: 2.2mm; flex: none; } .noon-sku-value { font-size: 3mm; font-weight: bold; } .made-in { font-size: 4mm; text-align: center; }`
  doc.head.appendChild(style)
  for (let i = 0; i < copies.value; i++) doc.body.appendChild(preview.value.cloneNode(true))
  frame.contentWindow.onafterprint = () => frame.remove()
  frame.contentWindow.focus()
  frame.contentWindow.print()
}
defineExpose({ open })
</script>
<style scoped>
.controls { display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 16px; flex-wrap: wrap; }
.preview-wrap { display: flex; justify-content: center; padding: 18px; background: #f4f5f7; }
.label-preview { box-sizing: border-box; width: 60mm; height: 40mm; padding: 2.8mm 4mm; overflow: hidden; background: white; color: black; font-family: Arial, sans-serif; font-size: 3mm; line-height: 1.16; display: flex; flex-direction: column; justify-content: space-between; }
.barcode { width: 100%; height: 7.2mm; }
.barcode-text { text-align: center; font-size: 3mm; }
.noon-sku { display: flex; align-items: baseline; gap: 1mm; white-space: nowrap; } .noon-sku-label { font-size: 2.2mm; flex: none; } .noon-sku-value { font-size: 3mm; font-weight: bold; }
.made-in { font-size: 4mm; text-align: center; }
.hint { color: #909399; font-size: 12px; margin-top: 12px; }
</style>
