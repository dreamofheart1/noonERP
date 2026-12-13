CREATE TABLE IF NOT EXISTS noon_rtv_shipment (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  site_code VARCHAR(16) NOT NULL,
  request_nr VARCHAR(128) NOT NULL,
  shipment_nr VARCHAR(128) NOT NULL,
  request_status VARCHAR(64),
  request_type VARCHAR(128),
  disposition VARCHAR(128),
  shipment_status VARCHAR(64),
  shipped_at VARCHAR(40),
  lines_json JSON NOT NULL,
  synced_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE KEY uk_noon_rtv_shipment (site_code, shipment_nr),
  KEY idx_noon_rtv_request (site_code, request_nr)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Noon 退仓申请及运输记录';

INSERT INTO sys_menu (menu_id,menu_name,parent_id,order_num,path,component,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time,remark)
SELECT 3914,'Noon退仓记录',3900,5,'rtv-returns','noon/sellerlab/rtvReturns/index',1,0,'C','0','0','noon:masterdata:sku:list','list','admin',NOW(),'Noon 退回及销毁记录'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3914);
INSERT INTO sys_role_menu(role_id,menu_id)
SELECT 1,3914 WHERE EXISTS (SELECT 1 FROM sys_menu WHERE menu_id=3914)
AND NOT EXISTS (SELECT 1 FROM sys_role_menu WHERE role_id=1 AND menu_id=3914);
