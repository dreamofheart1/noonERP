-- 期初成本待补时保持 NULL，不用零代表未知；数量与销售流水仍可记录。
ALTER TABLE inv_batch MODIFY COLUMN unit_cost DECIMAL(18,4) NULL;
ALTER TABLE inv_batch_consumption MODIFY COLUMN unit_cost DECIMAL(18,4) NULL, MODIFY COLUMN amount DECIMAL(18,4) NULL;
