CREATE TABLE IF NOT EXISTS noon_fbn_movement (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  site_code CHAR(2) NOT NULL,
  posted_date DATE NOT NULL,
  warehouse_code VARCHAR(80) NOT NULL,
  transaction_type VARCHAR(128) NOT NULL,
  partner_sku VARCHAR(255) NOT NULL,
  sku VARCHAR(255) NOT NULL,
  document_number VARCHAR(255) NOT NULL,
  item_nr VARCHAR(255) NOT NULL,
  reason TEXT NOT NULL,
  quantity INT NOT NULL,
  source_row JSON NOT NULL COMMENT '保留原始 CSV 字段',
  KEY ix_site_date(site_code,posted_date),
  KEY ix_site_partner(site_code,partner_sku,posted_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Noon FBN 官方库存流水明细（独立核账）';

CREATE TABLE IF NOT EXISTS noon_fbn_movement_day (
  site_code CHAR(2) NOT NULL,
  posted_date DATE NOT NULL,
  report_code VARCHAR(64) NOT NULL,
  synced_at DATETIME NOT NULL,
  PRIMARY KEY(site_code,posted_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='库存流水已覆盖日期，含无交易日';

INSERT INTO sys_menu(menu_id,menu_name,parent_id,order_num,path,component,menu_type,visible,status,perms,icon,create_by,create_time)
SELECT 3915,'库存流水',3900,5,'fbn-movements','noon/sellerlab/movements/index','C','0','0','noon:inventory:ledger:list','list','admin',NOW()
WHERE NOT EXISTS(SELECT 1 FROM sys_menu WHERE component='noon/sellerlab/movements/index');
