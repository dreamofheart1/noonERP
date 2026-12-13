-- 用户手填的 Noon ASN 号：与系统 ASN 号区分；同站不可重复占用。
CREATE TABLE IF NOT EXISTS noon_asn_manual_number (
  asn_id BIGINT NOT NULL PRIMARY KEY,
  site_code VARCHAR(16) NOT NULL,
  platform_asn_nr VARCHAR(128) NOT NULL,
  UNIQUE KEY uk_manual_asn_site_nr (site_code, platform_asn_nr),
  CONSTRAINT fk_manual_asn FOREIGN KEY (asn_id) REFERENCES log_asn(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统 ASN 手工填写的平台单号';
