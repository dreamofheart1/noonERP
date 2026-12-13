import request from '@/utils/request'

const BASE = '/noon/masterdata/warehouse'

// 查询仓库列表（授权站点内）
export function listWarehouse(query) {
  return request({ url: BASE + '/list', method: 'get', params: query })
}

// 查询仓库详细
export function getWarehouse(id) {
  return request({ url: BASE + '/' + id, method: 'get' })
}

// 新增仓库（仅超管）
export function addWarehouse(data) {
  return request({ url: BASE + '/save', method: 'post', data })
}

// 修改仓库（仅超管）
export function updateWarehouse(id, data) {
  return request({ url: BASE + '/' + id + '/update', method: 'post', data })
}

// 启用/停用仓库（仅超管）
export function changeWarehouseStatus(id, status) {
  return request({ url: BASE + '/' + id + '/status', method: 'post', params: { status } })
}

// 删除未使用的普通仓库
export function deleteWarehouse(id) { return request({ url: BASE + '/' + id + '/delete', method: 'post', timeout: 60000 }) }

const books = '/noon/inventory/books'
export const bookApi = {
  list: siteCode => request({ url: books, params: { siteCode } }),
  create: data => request({ url: books, method: 'post', data, timeout: 180000 }),
  compare: (id, snapshotId) => request({ url: books + '/' + id, params: { snapshotId }, timeout: 60000 }),
  update: id => request({ url: books + '/' + id + '/update', method: 'post', timeout: 180000 }),
  refresh: id => request({ url: books + '/' + id + '/refresh', method: 'post', timeout: 180000 }),
  remove: id => request({ url: books + '/' + id, method: 'delete', timeout: 120000 })
}
