-- 停止写入后执行。仅 AE、SA 的 noon 模式共用映射。须先安装 noon_site_offer.sql。
DROP PROCEDURE IF EXISTS migrate_noon_shared_mapping;
DELIMITER $$
CREATE PROCEDURE migrate_noon_shared_mapping()
BEGIN
  DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='noon_site_offer' AND column_name='offer_issues') THEN
    ALTER TABLE noon_site_offer ADD COLUMN offer_issues JSON;
  END IF;
  START TRANSACTION;
  IF EXISTS (SELECT 1 FROM md_partner_sku a JOIN md_partner_sku b
    ON a.partner_sku=b.partner_sku AND a.business_model=b.business_model AND a.id<b.id
    WHERE a.business_model='noon' AND a.site_code IN ('AE','SA','SHARED')
    AND b.site_code IN ('AE','SA','SHARED')
    AND (a.sku_id<>b.sku_id OR a.status<>b.status OR NOT (BINARY a.barcode<=>BINARY b.barcode)
      OR NOT (BINARY a.noon_sku<=>BINARY b.noon_sku) OR NOT (BINARY a.image_url<=>BINARY b.image_url)
      OR BINARY a.partner_sku<>BINARY b.partner_sku OR 'SHARED' IN (a.site_code,b.site_code))) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Conflicting Partner SKU mappings';
  END IF;
  IF EXISTS (SELECT 1 FROM md_partner_sku p LEFT JOIN noon_site_offer o
    USING(site_code,partner_sku,business_model,sku_id)
    WHERE p.site_code IN ('AE','SA') AND p.business_model='noon'
      AND (p.offer_code IS NOT NULL OR p.live_status IS NOT NULL OR p.offer_issues IS NOT NULL)
      AND (o.id IS NULL OR NOT (p.offer_code<=>o.offer_code) OR NOT (p.live_status<=>o.live_status)
        OR (o.offer_issues IS NOT NULL AND NOT (o.offer_issues<=>p.offer_issues)))) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Synchronize and check site offers first';
  END IF;
  UPDATE noon_site_offer o JOIN md_partner_sku p USING(site_code,partner_sku,business_model,sku_id)
    SET o.offer_issues=p.offer_issues WHERE p.site_code IN ('AE','SA') AND p.business_model='noon'
    AND p.offer_issues IS NOT NULL;
  DELETE b FROM md_partner_sku a JOIN md_partner_sku b
    ON a.partner_sku=b.partner_sku AND a.business_model=b.business_model
    WHERE a.site_code='AE' AND b.site_code='SA' AND a.business_model='noon';
  UPDATE md_partner_sku SET site_code='SHARED',offer_code=NULL,live_status=NULL,offer_issues=NULL
    WHERE business_model='noon' AND site_code IN ('AE','SA');
  COMMIT;
END$$
DELIMITER ;
CALL migrate_noon_shared_mapping();
DROP PROCEDURE migrate_noon_shared_mapping;
