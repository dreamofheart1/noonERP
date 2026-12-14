-- -----------------------------------------------------------------------------
-- M17 期初库存 / 销售送达扣减 / 退货证据 / 差异对账（隔离验证用，不自动执行建账）
-- 所有写入类动作均由"建议→用户确认"驱动；未确认只留建议与证据，不改 ERP 库存账。
-- -----------------------------------------------------------------------------

-- 期初建议：从 Noon 快照生成的建议行；confirmed 后才建 inv_batch/ledger
CREATE TABLE IF NOT EXISTS noon_opening_proposal (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  proposal_no VARCHAR(64) NOT NULL COMMENT '建议批次号',
  site_code VARCHAR(8) NOT NULL,
  partner_sku VARCHAR(128),
  sku_id BIGINT,
  warehouse_id BIGINT COMMENT '可比 FBN 仓（来自 md_warehouse）',
  qty_saleable INT NOT NULL DEFAULT 0,
  qty_non_saleable INT NOT NULL DEFAULT 0,
  snapshot_at DATETIME(3) NOT NULL COMMENT 'Noon 快照时间',
  overlap_note VARCHAR(512) COMMENT '与已有 ERP 库存/测试数据/已销售/在途的重叠或待核说明',
  status VARCHAR(24) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/CONFIRMED/REJECTED',
  cost_status VARCHAR(24) NOT NULL DEFAULT 'UNKNOWN' COMMENT 'UNKNOWN/PROVIDED；成本未知不得建零成本批次',
  unit_cost DECIMAL(18,4),
  confirmed_by VARCHAR(64),
  confirmed_at DATETIME(3),
  source VARCHAR(32) NOT NULL DEFAULT 'NOON_SELLERLAB',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_opening_prop (proposal_no, site_code, partner_sku, warehouse_id, snapshot_at),
  KEY idx_opening_status (status, site_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='期初库存建议（确认前不建账）';
