-- 将既有头程费用菜单改名，保留路由、权限和菜单 ID。
UPDATE sys_menu SET menu_name='头程运输单', remark='头程运输单管理'
WHERE menu_id=3510 AND component='noon/logistics/shipmentCost/index' AND path='shipment-cost';
