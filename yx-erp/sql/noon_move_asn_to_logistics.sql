-- 将 ASN 入仓移到头程与物流；保留 ASN 菜单和按钮权限。
-- 目标目录或 ASN 组件不匹配时跳过，避免误改其他菜单。
SET @noon_asn_move_ready := (SELECT COUNT(*) FROM sys_menu p JOIN sys_menu c ON c.menu_id=3610 WHERE p.menu_id=3500 AND p.path='noon-logistics' AND p.menu_type='M' AND c.component='noon/inbound/asn/index' AND c.parent_id IN (3500,3600));
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT old.role_id,3500 FROM sys_role_menu old WHERE @noon_asn_move_ready=1 AND old.menu_id=3610
AND NOT EXISTS (SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=old.role_id AND existing.menu_id=3500);
UPDATE sys_menu SET parent_id=3500,order_num=2 WHERE @noon_asn_move_ready=1 AND menu_id=3610;
SET @noon_old_inbound_empty := (SELECT COUNT(*) FROM sys_menu p WHERE p.menu_id=3600 AND p.path='noon-inbound' AND NOT EXISTS (SELECT 1 FROM (SELECT parent_id FROM sys_menu) children WHERE children.parent_id=3600));
DELETE FROM sys_role_menu WHERE @noon_asn_move_ready=1 AND @noon_old_inbound_empty=1 AND menu_id=3600;
DELETE FROM sys_menu WHERE @noon_asn_move_ready=1 AND @noon_old_inbound_empty=1 AND menu_id=3600 AND path='noon-inbound';
SELECT CASE WHEN @noon_asn_move_ready=0 THEN '菜单不匹配，未调整' WHEN @noon_old_inbound_empty=0 THEN 'ASN 已移动；原目录不为空或不存在，请核对' ELSE 'ASN 已移动，空目录已移除' END AS move_result;
