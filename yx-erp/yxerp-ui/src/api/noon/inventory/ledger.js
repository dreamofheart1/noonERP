import request from '@/utils/request'

const BASE = '/noon/inventory/ledger'

// 四态台账只读（按站点授权过滤）
export function listLedger(query) {
  return request({ url: BASE + '/list', method: 'get', params: query })
}

export function listWarehouseStock(warehouseId, query) {
  return request({ url: `${BASE.replace('/ledger','')}/warehouse/${warehouseId}/stock`, method: 'get', params: query })
}

export function listWarehouseOpeningSources(warehouseId) {
  return request({ url: `${BASE.replace('/ledger','')}/warehouse/${warehouseId}/opening-sources`, method: 'get' })
}
