-- 旧库 SKU 报价菜单清理；仅删除菜单与角色菜单关联，不删除报价、采购或库存数据。
DELETE FROM sys_role_menu WHERE menu_id IN (3120,3121,3122);
DELETE FROM sys_menu WHERE menu_id IN (3120,3121,3122);
