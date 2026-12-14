-- 站点 Offer：商品资料共用，售价及状态按站点、Partner SKU 和业务模式记录。
CREATE TABLE IF NOT EXISTS noon_site_offer (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  site_code VARCHAR(16) NOT NULL,
  partner_sku VARCHAR(128) NOT NULL,
  business_model VARCHAR(24) NOT NULL DEFAULT 'noon',
  sku_id BIGINT NOT NULL,
  offer_code VARCHAR(128),
  price DECIMAL(18,4),
  currency VARCHAR(16),
  seller_status TINYINT(1),
  live_status TINYINT(1),
  offer_issues JSON,
  synced_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_site_offer (site_code, partner_sku, business_model),
  KEY idx_site_offer_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Noon 商品各站点 Offer 价格与状态';
