-- 每站分别绑定系统入库仓与 Noon 实收仓；原有绑定不自动迁移。
-- 执行后须人工核对并配置两个不同的已有仓库，不创建或更改库存。
CREATE TABLE IF NOT EXISTS noon_fbn_ledger_binding (
  site_code VARCHAR(16) NOT NULL,
  system_warehouse_id BIGINT NOT NULL,
  noon_warehouse_id BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (site_code),
  UNIQUE KEY uk_fbn_system_warehouse (system_warehouse_id),
  UNIQUE KEY uk_fbn_noon_warehouse (noon_warehouse_id),
  CONSTRAINT chk_fbn_distinct_warehouses CHECK (system_warehouse_id <> noon_warehouse_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台 FBN 库存与系统仓库账本关联';

-- 平台实收入账与系统 ASN 收货使用独立的幂等键和库存流水。
CREATE TABLE IF NOT EXISTS noon_fbn_receipt_posting (
  platform_asn_id BIGINT NOT NULL,
  system_asn_id BIGINT NOT NULL,
  site_code VARCHAR(16) NOT NULL,
  warehouse_id BIGINT NOT NULL,
  snapshot_hash CHAR(64) NOT NULL,
  result_json JSON NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (platform_asn_id),
  KEY idx_noon_receipt_site (site_code, warehouse_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台 ASN 实收入账记录';
