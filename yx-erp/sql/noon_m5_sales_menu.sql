-- -----------------------------------------------------------------------------
-- M5 销售与退货 · 菜单 3700 段
-- 2026-12-11：用户确认订单退货菜单组不用，整组入口已移除。
--   原菜单 3700（目录）/3710 销售订单/3711 退货单/3712 退货处置及按钮 3719–3723 已移除。
-- 保留项（不得误删）：
--   · 权限字符串 noon:sales:order:list 仍由「Noon官方数据 → Sales销售明细」(3911) 使用，未删除；
--   · 销售/退货/FIFO/库存后台服务与数据表保留，Noon 销售处理仍依赖它们。
-- 清理前将拥有旧销售订单访问权限的角色迁移到 Sales 销售明细及其目录。
-- 若目标菜单不存在或权限不匹配，本次跳过删除，先执行 noon_sellerlab_menu.sql 再重试。
-- -----------------------------------------------------------------------------

SET @noon_sales_menu_ready := (SELECT COUNT(*) FROM sys_menu p JOIN sys_menu c ON c.parent_id=p.menu_id WHERE p.menu_id=3900 AND p.status='0' AND c.menu_id=3911 AND c.status='0' AND c.perms='noon:sales:order:list');
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT old.role_id,3911 FROM sys_role_menu old WHERE @noon_sales_menu_ready=1 AND old.menu_id=3710
AND NOT EXISTS (SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=old.role_id AND existing.menu_id=3911);
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT DISTINCT old.role_id,3900 FROM sys_role_menu old WHERE @noon_sales_menu_ready=1 AND old.menu_id=3710
AND NOT EXISTS (SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=old.role_id AND existing.menu_id=3900);
DELETE FROM sys_role_menu WHERE @noon_sales_menu_ready=1 AND menu_id IN (3700,3710,3711,3712,3719,3720,3721,3722,3723);
DELETE FROM sys_menu WHERE @noon_sales_menu_ready=1 AND menu_id IN (3700,3710,3711,3712,3719,3720,3721,3722,3723);
SELECT CASE WHEN @noon_sales_menu_ready=1 THEN '订单退货旧菜单已清理' ELSE '目标菜单缺失，未清理；请先执行 noon_sellerlab_menu.sql' END AS cleanup_result;
