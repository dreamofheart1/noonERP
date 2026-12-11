package com.yx.noon.sync;

import com.yx.noon.asn.AsnDetail;
import com.yx.noon.asn.AsnItemRow;
import com.yx.noon.asn.AsnResult;
import com.yx.noon.asn.AsnService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 将平台 ASN 实收单独写入 Noon 实收仓；调用者负责校验站点权限及平台明细。 */
@Service
public class NoonWarehousePostingService {
 private final JdbcTemplate jdbc;
 private final AsnService asn;
 private final ObjectMapper mapper = new ObjectMapper();
 public NoonWarehousePostingService(JdbcTemplate jdbc, AsnService asn) { this.jdbc=jdbc; this.asn=asn; }

 public AsnResult previous(long platformId,long asnId,String site) {
  var rows=jdbc.queryForList("SELECT system_asn_id,site_code,result_json FROM noon_fbn_receipt_posting WHERE platform_asn_id=?",platformId);
  if(rows.isEmpty()) return null;
  var row=rows.get(0);
  if(((Number)row.get("system_asn_id")).longValue()!=asnId || !site.equals(row.get("site_code"))) throw new IllegalStateException("平台 ASN 已绑定其他单据");
  try { var stored=mapper.readValue(Objects.toString(row.get("result_json")),AsnResult.class); return new AsnResult(stored.asnId(),stored.asnNo(),true,stored.action(),stored.childBatchIds()); }
  catch(JsonProcessingException e){throw new IllegalStateException("入库记录无法读取",e);}
 }
 @Transactional(rollbackFor=Exception.class)
 public AsnResult post(long platformId, long asnId, String site, String hash, List<AsnReceiptMatcher.Match> matches) {
  jdbc.queryForList("SELECT id FROM noon_asn_platform WHERE id=? FOR UPDATE",platformId);
  var existing=jdbc.queryForList("SELECT system_asn_id,site_code,result_json FROM noon_fbn_receipt_posting WHERE platform_asn_id=? FOR UPDATE",platformId);
  if(!existing.isEmpty()) {
   var row=existing.get(0);
   if(((Number)row.get("system_asn_id")).longValue()!=asnId || !site.equals(row.get("site_code"))) throw new IllegalStateException("平台 ASN 已绑定其他单据");
   try { var stored=mapper.readValue(Objects.toString(row.get("result_json")),AsnResult.class); return new AsnResult(stored.asnId(),stored.asnNo(),true,stored.action(),stored.childBatchIds()); }
   catch(JsonProcessingException e){throw new IllegalStateException("入库记录无法读取",e);}
  }
  var bindings=jdbc.queryForList("SELECT b.system_warehouse_id,b.noon_warehouse_id FROM noon_fbn_ledger_binding b JOIN md_warehouse w ON w.id=b.noon_warehouse_id AND w.site_code=b.site_code AND w.status='ACTIVE' WHERE b.site_code=? FOR UPDATE",site);
  if(bindings.size()!=1) throw new IllegalArgumentException("请先设置本站两个仓库");
  long warehouse=((Number)bindings.get(0).get("noon_warehouse_id")).longValue();
  AsnDetail detail=asn.get(asnId);
  if(!site.equals(detail.head().siteCode())) throw new IllegalArgumentException("ASN 站点与仓库不一致");
  Map<Long,AsnItemRow> items=new HashMap<>(); for(var item:detail.items()) items.put(item.id(),item);
  List<Long> batchIds=new ArrayList<>();
  for(var m:matches){
   var item=items.get(m.asnItemId());
   if(item==null || item.childBatchId()==null || m.received()<0 || m.received()>m.shipped()) throw new IllegalArgumentException("平台入库明细有误");
   if(m.received()==0) continue;
   var source=jdbc.queryForList("SELECT sku_id,pur_order_item_id,unit_cost,currency,fx_rate FROM inv_batch WHERE id=? FOR UPDATE",item.childBatchId());
   if(source.size()!=1 || ((Number)source.get(0).get("sku_id")).longValue()!=item.skuId()) throw new IllegalArgumentException("采购批次无法匹配");
   var src=source.get(0);String batchNo="NGRN-"+platformId+"-"+item.id();
   jdbc.update("INSERT INTO inv_batch(batch_no,sku_id,pur_order_item_id,warehouse_id,site_code,received_at,qty_in,qty_remaining,unit_cost,currency,fx_rate,source_type,status) VALUES(?,?,?,?,?,CURRENT_TIMESTAMP(3),?,?,?,?,?,'ADJUSTMENT','OPEN')",batchNo,item.skuId(),src.get("pur_order_item_id"),warehouse,site,m.received(),m.received(),src.get("unit_cost"),src.get("currency"),src.get("fx_rate"));
   Long batchId=jdbc.queryForObject("SELECT id FROM inv_batch WHERE batch_no=?",Long.class,batchNo);batchIds.add(batchId);
   jdbc.update("INSERT INTO inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_in_transit,qty_reserved,qty_unsellable) VALUES(?,?,?, ?,0,0,0) ON DUPLICATE KEY UPDATE qty_available=qty_available+VALUES(qty_available)",item.skuId(),warehouse,site,m.received());
   jdbc.update("INSERT INTO inv_stock_move(move_no,sku_id,warehouse_id,batch_id,change_type,qty_delta,ref_doc_type,ref_doc_no,created_at) VALUES(?,?,?,?,?,?, 'NOON_ASN',?,CURRENT_TIMESTAMP(3))",batchNo,item.skuId(),warehouse,batchId,"ASN_IN",m.received(),detail.head().asnNo());
  }
  AsnResult result=new AsnResult(asnId,detail.head().asnNo(),false,"RECEIVE",batchIds);
  try {jdbc.update("INSERT INTO noon_fbn_receipt_posting(platform_asn_id,system_asn_id,site_code,warehouse_id,snapshot_hash,result_json) VALUES(?,?,?,?,?,?)",platformId,asnId,site,warehouse,hash,mapper.writeValueAsString(result));}
  catch(JsonProcessingException e){throw new IllegalStateException(e);}
  return result;
 }
}
