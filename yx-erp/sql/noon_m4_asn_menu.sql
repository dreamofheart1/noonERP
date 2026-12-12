-- ASN 入仓菜单初始化：放在“头程与物流”(3500) 下。
-- 先执行头程目录初始化；旧库已有菜单请再执行 noon_move_asn_to_logistics.sql。
-- 只补缺失菜单和授权，不重置现有角色及按钮权限。
SET @noon_logistics_ready := (SELECT COUNT(*) FROM sys_menu WHERE menu_id=3500 AND path='noon-logistics' AND menu_type='M');
INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time,remark)
SELECT 3610,'ASN 入仓',3500,2,'asn','noon/inbound/asn/index',1,0,'C','0','0','noon:inventory:asn:list','list','admin',NOW(),'FBN 入仓 ASN 列表'
WHERE @noon_logistics_ready=1 AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3610);
INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time,remark)
SELECT 3611,'新建 ASN',3610,1,'',NULL,1,0,'F','0','0','noon:inventory:asn:create','','admin',NOW(),'ASN 新建'
WHERE EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3610 AND component='noon/inbound/asn/index') AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3611);
INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time,remark)
SELECT 3612,'封单发运',3610,2,'',NULL,1,0,'F','0','0','noon:inventory:asn:seal','','admin',NOW(),'ASN 封单发运'
WHERE EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3610 AND component='noon/inbound/asn/index') AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3612);
INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time,remark)
SELECT 3613,'收货登记',3610,3,'',NULL,1,0,'F','0','0','noon:inventory:asn:receive','','admin',NOW(),'ASN 收货登记'
WHERE EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3610 AND component='noon/inbound/asn/index') AND NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3613);
-- 沿用原 M4 测试角色与管理员菜单授权；已有角色不受影响。
INSERT INTO sys_role_menu(role_id,menu_id) SELECT 100,m.menu_id FROM sys_menu m WHERE @noon_logistics_ready=1 AND m.menu_id IN (3500,3610,3611,3612,3613)
AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=100 AND rm.menu_id=m.menu_id);
INSERT INTO sys_role_menu(role_id,menu_id) SELECT 1,m.menu_id FROM sys_menu m WHERE @noon_logistics_ready=1 AND m.menu_id IN (3500,3610,3611,3612,3613)
AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=1 AND rm.menu_id=m.menu_id);
