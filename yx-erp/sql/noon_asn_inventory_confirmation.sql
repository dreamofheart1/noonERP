CREATE TABLE IF NOT EXISTS noon_asn_inventory_confirmation (
  platform_asn_id BIGINT NOT NULL PRIMARY KEY,
  receipt_snapshot JSON NOT NULL,
  confirmed_rows JSON NOT NULL,
  confirmed_by BIGINT NOT NULL,
  confirmed_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_asn_inventory_confirmation FOREIGN KEY (platform_asn_id) REFERENCES noon_asn_platform(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台 ASN 实收数量确认记录';
