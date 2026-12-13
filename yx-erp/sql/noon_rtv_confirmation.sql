CREATE TABLE IF NOT EXISTS noon_rtv_confirmation (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  site_code VARCHAR(16) NOT NULL,
  shipment_nr VARCHAR(128) NOT NULL,
  request_nr VARCHAR(128) NOT NULL,
  confirmed_lines JSON NOT NULL,
  occurred_at DATETIME(3) NOT NULL,
  confirmed_by BIGINT NOT NULL,
  confirmed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_rtv_confirmation (site_code, shipment_nr)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Noon 退仓数量确认记录';

ALTER TABLE noon_inventory_book ADD COLUMN include_rtv TINYINT NOT NULL DEFAULT 0;
