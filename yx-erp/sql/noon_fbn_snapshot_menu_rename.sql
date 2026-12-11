-- 菜单名称调整，不改变路由和库存数据。
UPDATE sys_menu SET menu_name='FBN库存快照'
WHERE component='noon/sellerlab/fbnCompare/index' AND menu_name='FBN库存对比';
