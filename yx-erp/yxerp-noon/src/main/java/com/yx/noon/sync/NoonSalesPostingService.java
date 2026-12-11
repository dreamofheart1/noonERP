package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.sales.DeliverInput;
import com.yx.noon.sales.SalesFlowService;
import com.yx.noon.sales.SalesResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** FIFO building block; no automatic caller until the reconciliation start point is established. */
@Service
public class NoonSalesPostingService {
 private final JdbcTemplate jdbc; private final SiteAuthGuard guard; private final SalesFlowService sales;
 public NoonSalesPostingService(JdbcTemplate jdbc,SiteAuthGuard guard,SalesFlowService sales){this.jdbc=jdbc;this.guard=guard;this.sales=sales;}
 @Transactional(rollbackFor=Exception.class)
 public SalesResult post(String site,String itemNr){
  guard.requireSite(NoonSellerLabClient.requireSite(site));
  if(itemNr==null || itemNr.isBlank() || itemNr.length()>128) throw new IllegalArgumentException("销售明细编号无效");
  var rows=jdbc.queryForList("SELECT i.status,i.partner_sku,i.order_ts,i.delivered_ts,i.fulfillment_model,b.order_basis,b.delivered_basis,l.sal_order_item_id,o.sku_id,o.sal_order_id FROM noon_sales_item i JOIN noon_sales_link l ON l.site_code=i.site_code AND l.item_nr=i.item_nr LEFT JOIN noon_sales_time_basis b ON b.site_code=i.site_code AND b.item_nr=i.item_nr JOIN sal_order_item o ON o.id=l.sal_order_item_id JOIN sal_order h ON h.id=o.sal_order_id AND h.id=l.sal_order_id AND h.site_code=i.site_code WHERE i.site_code=? AND i.item_nr=? FOR UPDATE",site,itemNr);
  if(rows.size()!=1 || !"delivered".equalsIgnoreCase(Objects.toString(rows.get(0).get("status"),""))) throw new IllegalArgumentException("订单未送达或尚未关联系统订单，待核对");
  var row=rows.get(0);long itemId=((Number)row.get("sal_order_item_id")).longValue(),sku=((Number)row.get("sku_id")).longValue();
  String model=Objects.toString(row.get("fulfillment_model"),"");
  if(!"Fulfilled by Noon (FBN)".equalsIgnoreCase(model) && !"FBN".equalsIgnoreCase(model)) throw new IllegalArgumentException("该订单不是已确认的 FBN 销售，待核对");
  String orderBasis=Objects.toString(row.get("order_basis"),""), deliveredBasis=Objects.toString(row.get("delivered_basis"),"");
  if(!Set.of("EXPLICIT","SAMPLE_UTC").contains(orderBasis) || !Set.of("EXPLICIT","SAMPLE_UTC").contains(deliveredBasis)) throw new IllegalArgumentException("订单时间口径未确认，待核对");
  var cutovers=jdbc.queryForList("SELECT MAX(snapshot_at) FROM noon_opening_proposal WHERE site_code=? AND partner_sku=? AND status='CONFIRMED'",java.sql.Timestamp.class,site,row.get("partner_sku"));
  java.sql.Timestamp cutoff=cutovers.isEmpty()?null:cutovers.get(0);
  if(cutoff==null) throw new IllegalArgumentException("该商品尚未确认期初库存，不能计算销售扣减");
  java.sql.Timestamp orderTime=timestamp(row.get("order_ts")),deliveredTime=timestamp(row.get("delivered_ts"));
  if(orderTime==null || deliveredTime==null || !orderTime.after(cutoff) || !deliveredTime.after(cutoff)) throw new IllegalArgumentException("期初之前或跨期订单需要核对，不能重复扣减");
  var mapping=jdbc.queryForList("SELECT DISTINCT sku_id FROM md_partner_sku WHERE site_code=? AND partner_sku=? AND business_model='noon' AND status='ACTIVE'",Long.class,site,row.get("partner_sku"));
  if(mapping.size()!=1 || mapping.get(0)!=sku) throw new IllegalArgumentException("销售商品映射不唯一或与订单不一致，待核对");
  var warehouses=jdbc.queryForList("SELECT noon_warehouse_id FROM noon_fbn_ledger_binding WHERE site_code=?",Long.class,site);
  if(warehouses.size()!=1) throw new IllegalArgumentException("站点虚拟仓未绑定，待核对");
  String requestId="NSALE_"+digest(site+"\\0"+itemNr);
  SalesResult result=sales.deliverOrder(new DeliverInput(requestId,site,itemId,1,warehouses.get(0)));
  jdbc.update("UPDATE noon_sales_link SET status='POSTED',synced_at=CURRENT_TIMESTAMP(3) WHERE site_code=? AND item_nr=?",site,itemNr);
  return result;
 }
 private static java.sql.Timestamp timestamp(Object value){
  if(value instanceof java.sql.Timestamp t) return t;
  if(value instanceof java.time.LocalDateTime t) return java.sql.Timestamp.valueOf(t);
  return null;
 }
 private static String digest(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))).substring(0,40);}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
