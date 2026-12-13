-- 多个 Noon 实收账本的独立配置与事件处理记录。
-- 仅新增结构，不改变现有仓库、绑定或库存；旧账本迁移由后续流程处理。
CREATE TABLE IF NOT EXISTS noon_inventory_book (
  book_id BIGINT NOT NULL AUTO_INCREMENT,
  site_code VARCHAR(16) NOT NULL,
  warehouse_id BIGINT NOT NULL,
  opening_mode VARCHAR(16) NOT NULL,
  opening_snapshot_id BIGINT DEFAULT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'INITIALIZING',
  opening_at VARCHAR(40) DEFAULT NULL COMMENT '冻结期初时间 ISO-8601 UTC',
  opening_quantities JSON DEFAULT NULL,
  quantities JSON DEFAULT NULL,
  issues JSON DEFAULT NULL,
  calculated_at DATETIME(3) DEFAULT NULL COMMENT '北京时间',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (book_id),
  UNIQUE KEY uk_inventory_book_warehouse (warehouse_id),
  KEY idx_inventory_book_site_status (site_code, status),
  CONSTRAINT fk_inventory_book_warehouse FOREIGN KEY (warehouse_id) REFERENCES md_warehouse(id),
  CONSTRAINT chk_inventory_book_opening CHECK ((opening_mode = 'ZERO' AND opening_snapshot_id IS NULL) OR (opening_mode = 'SNAPSHOT' AND opening_snapshot_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Noon 实收仓初始化及计算配置';

-- 一个来源事件在一个账本最多处理一次，不同账本各自独立处理。
CREATE TABLE IF NOT EXISTS noon_inventory_book_event (
  book_id BIGINT NOT NULL,
  source_type VARCHAR(32) NOT NULL,
  source_id VARCHAR(256) COLLATE utf8mb4_0900_bin NOT NULL,
  partner_sku VARCHAR(256) COLLATE utf8mb4_0900_bin NOT NULL,
  qty_change INT NOT NULL,
  occurred_at VARCHAR(40) NOT NULL COMMENT 'ISO-8601 UTC',
  applied_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (book_id, source_type, source_id),
  CONSTRAINT fk_inventory_book_event_book FOREIGN KEY (book_id) REFERENCES noon_inventory_book(book_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Noon 实收仓已计算的库存增减明细';
