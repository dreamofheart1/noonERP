-- SPU 商品分组；保留现有 SKU 的 SPU 编码及排序。
CREATE TABLE IF NOT EXISTS md_spu (
  spu_code VARCHAR(64) NOT NULL PRIMARY KEY,
  name VARCHAR(256) NOT NULL,
  sort_order INT NULL COMMENT '组的混合排序，越小越靠前',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SPU 商品分组';
INSERT IGNORE INTO md_spu(spu_code,name,sort_order)
SELECT TRIM(spu_id), TRIM(spu_id), MIN(sort_order)
FROM md_sku WHERE spu_id IS NOT NULL AND TRIM(spu_id) <> '' GROUP BY TRIM(spu_id);
