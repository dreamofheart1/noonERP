-- 清理已移除的 SKU 报价旧表。
-- 执行前必须确认目标库、完成备份、检查两表为空以及外键/视图/程序依赖；切勿对未核对的数据执行。
-- 采购单实际价格保存在采购单明细，不依赖这两张报价表。
DROP TABLE IF EXISTS noon_m3_quotation_lock, md_sku_supplier;
