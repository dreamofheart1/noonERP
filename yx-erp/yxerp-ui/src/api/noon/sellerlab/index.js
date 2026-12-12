import request from '@/utils/request'

const BASE = '/noon/sellerlab'

export function previewNoonHistory(siteCode) {
  return request({ url: BASE + '/history-rebuild/preview', method: 'get', params: { siteCode }, timeout: 600000 })
}

// 手动同步 FBN 库存快照
export function syncFbnInventory(siteCode) {
  return request({ url: BASE + '/fbn-inventory/sync', method: 'post', params: { siteCode } })
}

// 官方 vs 系统 库存简单对比
export function listFbnCompare(query) {
  return request({ url: BASE + '/fbn-inventory/compare', method: 'get', params: query })
}

// 手动同步 Sales 销售明细
export function syncSalesItems(query) {
  return request({ url: BASE + '/sales/sync', method: 'post', params: query, timeout: 600000 })
}

// Sales 明细列表（item_nr 编号，站点去重）
export function listSalesItems(query) {
  return request({ url: BASE + '/sales/list', method: 'get', params: query })
}

// ASN 平台快照同步与列表（平台编号与 ERP 内部编号分开）
export function syncPlatformAsn(query) {
  return request({ url: BASE + '/asn/sync', method: 'post', params: query, timeout: 600000 })
}

export function listPlatformAsn(query) {
  return request({ url: BASE + '/asn/list', method: 'get', params: query })
}
export function listPlatformAsnStatuses(siteCode) {
  return request({ url: BASE + '/asn/statuses', method: 'get', params: { siteCode } })
}
export function fetchPlatformAsnDetail(params) {
  return request({ url: BASE + '/asn-link/fetch', method: 'post', params, timeout: 600000 })
}
export function receivePlatformAsn(params) {
  return request({ url: BASE + '/asn-link/receive', method: 'post', params })
}
export function getPlatformAsnReceiptCandidates(params) {
  return request({ url: BASE + '/asn-link/receipt-candidates', method: 'get', params })
}
export function approvePlatformAsnReceipt(data) {
  return request({ url: BASE + '/asn-link/receipt-review/approve', method: 'post', data })
}
export function getPlatformAsnDetail(params) {
  return request({ url: BASE + '/asn-link/detail', method: 'get', params })
}
export function listPlatformAsnCandidates(firstLegId) {
  return request({ url: BASE + '/asn-link/candidates', method: 'get', params: { firstLegId } })
}
export function listPlatformAsnSiteCandidates(params) {
  return request({ url: BASE + '/asn-link/site-candidates', method: 'get', params })
}
export function previewPlatformAsnBinding(params) {
  return request({ url: BASE + '/asn-link/preview', method: 'get', params })
}
export function bindPlatformAsn(data) {
  return request({ url: BASE + '/asn-link/bind', method: 'post', data })
}

// 期初建议（只读）与确认建账（需显式成本）
export function genOpeningProposal(query) {
  return request({ url: BASE + '/opening/proposal', method: 'post', params: query, timeout: 60000 })
}
export function confirmOpening(query) {
  return request({ url: BASE + '/opening/confirm', method: 'post', params: query })
}
export function refreshSalesLink(siteCode) {
  return request({ url: BASE + '/sales-link/refresh', method: 'post', params: { siteCode } })
}
export function listReturnEvidence(siteCode) {
  return request({ url: BASE + '/return-evidence/list', method: 'get', params: { siteCode } })
}

// 期初前已下单、截止时未显示送达的候选记录（仅供核对）
export function listOpeningUnfinished(query) {
  return request({ url: BASE + '/opening/unfinished-orders', method: 'get', params: query })
}

export function listFbnWarehouses(siteCode) {
  return request({ url: BASE + '/fbn-warehouse/candidates', method: 'get', params: { siteCode } })
}
export function bindFbnWarehouse(siteCode, warehouseId) {
  return request({ url: BASE + '/fbn-warehouse/bind', method: 'post', params: { siteCode, warehouseId } })
}

export function listFbnSystemOnly(siteCode, runId) {
  return request({ url: BASE + '/fbn-inventory/system-only', method: 'get', params: { siteCode, runId } })
}

export function confirmOpeningLine(query) {
  return request({ url: BASE + '/opening/confirm-line', method: 'post', params: query })
}

export function listFbnRuns(query) { return request({ url: BASE + '/fbn-inventory/runs', method: 'get', params: query }) }
export function listFbnRunItems(query) { return request({ url: BASE + '/fbn-inventory/run-items', method: 'get', params: query }) }

export function confirmOpeningLines(data) { return request({ url: BASE + '/opening/confirm-lines', method: 'post', data, timeout: 120000 }) }

export function startSalesSync(query) { return request({ url: BASE + '/sales/start', method:'post', params:query }) }
export function salesSyncProgress(siteCode) { return request({ url: BASE + '/sales/progress', method:'get', params:{siteCode} }) }

export function getAsnInventoryConfirmation(params) {
  return request({ url: '/noon/sellerlab/asn-link/inventory-confirmation', method: 'get', params })
}

export function confirmAsnInventory(data) {
  return request({ url: '/noon/sellerlab/asn-link/inventory-confirmation', method: 'post', data })
}

export function listSalesStatuses(siteCode) {
  return request({ url: BASE + '/sales/statuses', method: 'get', params: { siteCode } })
}
