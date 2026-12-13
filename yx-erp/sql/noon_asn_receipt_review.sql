-- Noon ASN 收货异常待核队列；MySQL 8.0.35，重复执行只保留已有表。
CREATE TABLE IF NOT EXISTS noon_asn_receipt_review (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  platform_asn_id BIGINT NOT NULL,
  site_code VARCHAR(16) NOT NULL,
  snapshot_hash CHAR(64) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  reason VARCHAR(1000) NOT NULL,
  created_at DATETIME(3) NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  reviewed_at DATETIME(3) NULL,
  reviewed_by BIGINT NULL,
  decision_json JSON NULL,
  UNIQUE KEY uk_asn_receipt_review_platform (platform_asn_id),
  KEY idx_asn_receipt_review_site_status (site_code,status,updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台 ASN 收货待核记录';
