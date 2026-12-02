-- 每站点一座 ERP 虚拟仓；平台地点按站点汇总。执行前须核对现有仓库，不自动建仓或迁移库存。
CREATE TABLE IF NOT EXISTS noon_fbn_warehouse_binding (
  site_code VARCHAR(8) NOT NULL PRIMARY KEY,
  warehouse_id BIGINT NOT NULL,
  created_by VARCHAR(128) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_fbn_binding_warehouse (warehouse_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站点 FBN 汇总仓到 ERP 虚拟仓的绑定';

-- 每次完整成功同步一批；空结果也保留批次，防止误读旧快照。
CREATE TABLE IF NOT EXISTS noon_fbn_sync_run (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  site_code VARCHAR(8) NOT NULL,
  captured_at DATETIME(3) NOT NULL,
  db_started_at DATETIME(3) NOT NULL COMMENT '同步开始时数据库时钟，用于比较库存台账更新时间',
  row_count INT NOT NULL,
  UNIQUE KEY uk_fbn_run (site_code,captured_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='已完成的 Noon FBN 库存快照批次';

-- 销售时间来源留存：旧数据无此记录时不可假定已规范化。
CREATE TABLE IF NOT EXISTS noon_sales_time_basis (
  site_code VARCHAR(8) NOT NULL,
  item_nr VARCHAR(128) NOT NULL,
  order_raw VARCHAR(96),
  shipment_raw VARCHAR(96),
  delivered_raw VARCHAR(96),
  order_basis VARCHAR(24),
  shipment_basis VARCHAR(24),
  delivered_basis VARCHAR(24),
  synced_at DATETIME(3) NOT NULL,
  PRIMARY KEY(site_code,item_nr)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Sales 平台原始时间与转换口径';
