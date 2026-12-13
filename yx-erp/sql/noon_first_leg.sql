-- 头程运输单；一张采购单最多关联一个头程。仅新增，不回填旧业务数据。
CREATE TABLE IF NOT EXISTS log_first_leg (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  shipment_no VARCHAR(64) NOT NULL UNIQUE,
  site_code VARCHAR(16) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
  freight_amount DECIMAL(18,4) NULL,
  currency VARCHAR(3) NOT NULL DEFAULT 'CNY',
  carrier VARCHAR(128) NULL,
  tracking_no VARCHAR(128) NULL,
  remark VARCHAR(512) NULL,
  created_by BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  shipped_at DATETIME(3) NULL,
  arrived_at DATETIME(3) NULL,
  KEY idx_first_leg_site (site_code, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='头程运输单';
CREATE TABLE IF NOT EXISTS log_first_leg_po (
  first_leg_id BIGINT NOT NULL,
  po_id BIGINT NOT NULL,
  PRIMARY KEY (first_leg_id, po_id),
  UNIQUE KEY uk_first_leg_po (po_id),
  CONSTRAINT fk_first_leg_po_head FOREIGN KEY (first_leg_id) REFERENCES log_first_leg(id),
  CONSTRAINT fk_first_leg_po_order FOREIGN KEY (po_id) REFERENCES pur_order(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='头程运输单与采购单关联';
