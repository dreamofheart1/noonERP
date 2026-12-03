-- SKU 显示排序；NULL 表示未设置，按原有 ID 顺序排列。
ALTER TABLE md_sku ADD COLUMN sort_order INT NULL COMMENT '商品展示排序序号，越小越靠前';
