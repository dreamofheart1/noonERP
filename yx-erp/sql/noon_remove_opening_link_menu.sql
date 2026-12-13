-- 只移除旧页面菜单和其授权，不删除期初、销售、退货及库存数据。
DELETE rm FROM sys_role_menu rm JOIN sys_menu m ON m.menu_id=rm.menu_id
 WHERE m.menu_id=3913 AND m.component='noon/sellerlab/opening/index';
DELETE FROM sys_menu WHERE menu_id=3913 AND component='noon/sellerlab/opening/index';
