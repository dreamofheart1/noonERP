/** 合并本仓库存和所选平台快照；未匹配商品仅用于展示，不写入库存。 */
export function buildInventoryRows(stock, snapshot, keyword = '', differencesOnly = false) {
  const byCode = new Map(stock.map(row => [row.skuCode, row]))
  const rows = [...stock]
  for (const item of snapshot.values()) {
    if (!byCode.has(item.skuCode)) {
      rows.push({
        skuCode: item.skuCode,
        imageUrl: item.imageUrl,
        qtyAvailable: 0,
        qtyUnsellable: null,
        snapshotOnly: true,
        unmapped: item.unmapped
      })
    }
  }
  const text = keyword.trim().toLocaleLowerCase()
  return rows.filter(row => {
    if (text && ![row.skuCode, row.nameEn, row.nameAr].some(value => String(value || '').toLocaleLowerCase().includes(text))) return false
    return !differencesOnly || Number(row.qtyAvailable) !== (snapshot.get(row.skuCode)?.qty ?? 0)
  }).sort((a, b) => String(a.skuCode).localeCompare(String(b.skuCode)))
}
