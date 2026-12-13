-- 新增站点 Offer 菜单；复用 Partner SKU 查看权限及角色授权。
INSERT INTO sys_menu (menu_id,menu_name,parent_id,order_num,path,component,query,route_name,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time,update_by,update_time,remark)
SELECT 3050,'商品 Offer',3000,6,'site-offer','noon/masterdata/siteOffer/index','','NoonSiteOffer',1,0,'C','0','0','noon:masterdata:partnerSku:list','list','admin',NOW(),'',NULL,'商品站点 Offer'
WHERE EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3000 AND path='noon-masterdata') AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3050 OR component='noon/masterdata/siteOffer/index');
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT r.role_id,3050 FROM sys_role_menu r JOIN sys_menu m ON m.menu_id=3050 AND m.component='noon/masterdata/siteOffer/index'
WHERE r.menu_id=3014 AND NOT EXISTS (SELECT 1 FROM sys_role_menu x WHERE x.role_id=r.role_id AND x.menu_id=3050);
