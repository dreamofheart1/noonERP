-- 头程与系统 ASN 的关联：一张 ASN 只属于一张头程；一张头程可对应多张 ASN。
CREATE TABLE IF NOT EXISTS log_first_leg_asn (
  asn_id BIGINT NOT NULL PRIMARY KEY,
  first_leg_id BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_first_leg_asn_head (first_leg_id),
  CONSTRAINT fk_first_leg_asn_asn FOREIGN KEY (asn_id) REFERENCES log_asn(id),
  CONSTRAINT fk_first_leg_asn_head FOREIGN KEY (first_leg_id) REFERENCES log_first_leg(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='头程运输单与系统 ASN 关联';

-- 一个平台 ASN 最多关联一个头程和一个 ERP ASN；同站点校验由服务端执行。
CREATE TABLE IF NOT EXISTS noon_platform_asn_binding (
  platform_asn_id BIGINT NOT NULL PRIMARY KEY,
  first_leg_id BIGINT NOT NULL,
  asn_id BIGINT NOT NULL,
  created_by BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_platform_asn_erp (asn_id),
  KEY idx_platform_asn_head (first_leg_id),
  CONSTRAINT fk_platform_asn_snapshot FOREIGN KEY (platform_asn_id) REFERENCES noon_asn_platform(id),
  CONSTRAINT fk_platform_asn_first_leg FOREIGN KEY (first_leg_id) REFERENCES log_first_leg(id),
  CONSTRAINT fk_platform_asn_erp FOREIGN KEY (asn_id) REFERENCES log_asn(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='平台 ASN 与系统 ASN 及头程关联';
