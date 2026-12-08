package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.sales.OrderImportInput;
import com.yx.noon.sales.SalesFlowService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A Noon item is represented by an internal one-unit document; its item_nr remains the external identity. */
@Service
public class NoonSalesAutoOrderService {
 private final JdbcTemplate jdbc; private final SiteAuthGuard guard; private final SalesFlowService sales;
 public NoonSalesAutoOrderService(JdbcTemplate jdbc,SiteAuthGuard guard,SalesFlowService sales){this.jdbc=jdbc;this.guard=guard;this.sales=sales;}
 @Transactional(rollbackFor=Exception.class)
 public void create(String site,String itemNr){
  guard.requireSite(NoonSellerLabClient.requireSite(site));
  if(itemNr==null || itemNr.isBlank() || itemNr.length()>128) throw new IllegalArgumentException("销售明细编号无效");
  var rows=jdbc.queryForList("SELECT i.status,i.partner_sku,i.order_ts,i.delivered_ts,i.fulfillment_model,i.price_amount,i.currency_code,b.order_basis,b.delivered_basis,l.sal_order_item_id FROM noon_sales_item i JOIN noon_sales_link l ON l.site_code=i.site_code AND l.item_nr=i.item_nr LEFT JOIN noon_sales_time_basis b ON b.site_code=i.site_code AND b.item_nr=i.item_nr WHERE i.site_code=? AND i.item_nr=? FOR UPDATE",site,itemNr);
  if(rows.size()!=1) throw new IllegalArgumentException("销售明细不存在");var row=rows.get(0);
  if(row.get("sal_order_item_id")!=null) return;
  if(!"delivered".equalsIgnoreCase(Objects.toString(row.get("status"),""))) throw new IllegalArgumentException("订单尚未送达");
  String model=Objects.toString(row.get("fulfillment_model"),"");if(!"Fulfilled by Noon (FBN)".equalsIgnoreCase(model) && !"FBN".equalsIgnoreCase(model)) throw new IllegalArgumentException("非 FBN 订单，暂不扣仓库库存");
  if(!Set.of("EXPLICIT","SAMPLE_UTC").contains(Objects.toString(row.get("order_basis"),"")) || !Set.of("EXPLICIT","SAMPLE_UTC").contains(Objects.toString(row.get("delivered_basis"),""))) throw new IllegalArgumentException("销售时间口径待核对");
  String partner=Objects.toString(row.get("partner_sku"),"");
  var starts=jdbc.queryForList("SELECT MAX(snapshot_at) FROM noon_opening_proposal WHERE site_code=? AND partner_sku=? AND status='CONFIRMED'",java.sql.Timestamp.class,site,partner);
  java.sql.Timestamp cutoff=starts.isEmpty()?null:starts.get(0);
  if(cutoff==null) throw new IllegalArgumentException("该商品尚未确认期初");
  java.sql.Timestamp ordered=timestamp(row.get("order_ts")),delivered=timestamp(row.get("delivered_ts"));
  if(ordered==null || delivered==null || !ordered.after(cutoff) || !delivered.after(cutoff)) throw new IllegalArgumentException("期初之前或跨期订单需要核对");
  var skus=jdbc.queryForList("SELECT DISTINCT sku_id FROM md_partner_sku WHERE site_code=? AND partner_sku=? AND business_model='noon' AND status='ACTIVE'",Long.class,site,partner);
  var stores=jdbc.queryForList("SELECT DISTINCT store_id FROM md_site WHERE site_code=? AND status='ACTIVE'",Long.class,site);
  if(skus.size()!=1 || stores.size()!=1) throw new IllegalArgumentException("商品或店铺映射不唯一，需核对");
  if(!(row.get("price_amount") instanceof BigDecimal amount) || amount.signum()<0) throw new IllegalArgumentException("销售金额缺失，需核对");
  String currency=Objects.toString(row.get("currency_code"),"");if(!currency.matches("[A-Z]{3}")) throw new IllegalArgumentException("销售币种缺失，需核对");
  String hash=digest(site+"\\0"+itemNr);
  var result=sales.importOrder(new OrderImportInput("NSIMPORT_"+hash,site,"NOONITEM-"+hash,stores.get(0),skus.get(0),partner,amount,1,currency,"NOON_SALES_ITEM"));
  if(result.orderId()==null || result.orderItemId()==null) throw new IllegalStateException("销售明细未取得订单记录");
  int changed=jdbc.update("UPDATE noon_sales_link SET sal_order_id=?,sal_order_item_id=?,status='READY_FOR_FIFO',synced_at=CURRENT_TIMESTAMP(3) WHERE site_code=? AND item_nr=? AND sal_order_item_id IS NULL",result.orderId(),result.orderItemId(),site,itemNr);
  if(changed!=1) throw new IllegalStateException("销售关联已变化，请重试");
 }
 private static java.sql.Timestamp timestamp(Object value){
  if(value instanceof java.sql.Timestamp t) return t;
  if(value instanceof java.time.LocalDateTime t) return java.sql.Timestamp.valueOf(t);
  return null;
 }
 private static String digest(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))).substring(0,40);}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
