import request from '@/utils/request'
const base = '/noon/inventory/first-leg'
export const createFirstLeg = data => request({ url: base + '/create', method: 'post', data })
export const listFirstLeg = params => request({ url: base + '/list', method: 'get', params })
export const firstLegOrders = id => request({ url: `${base}/${id}/orders`, method: 'get' })
export const getFirstLeg = id => request({ url: `${base}/${id}/detail`, method: 'get' })
export const changeFirstLeg = (id, action) => request({ url: `${base}/${id}/${action}`, method: 'post' })
export const updateFirstLeg = (id, data) => request({ url: `${base}/${id}/update`, method: 'post', data })
