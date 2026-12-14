package com.yx.noon.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.asn.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 平台 ASN 快照与 ERP 草稿关联。读取平台和建立关联均不触发发运、入库或库存过账。 */
@Service
public class PlatformAsnLinkService {
 private final NoonSellerLabClient client; private final JdbcTemplate jdbc; private final SiteAuthGuard guard;
 private final AsnService asn; private final ObjectMapper json=new ObjectMapper();
 public PlatformAsnLinkService(NoonSellerLabClient client,JdbcTemplate jdbc,SiteAuthGuard guard,AsnService asn){this.client=client;this.jdbc=jdbc;this.guard=guard;this.asn=asn;}
 private Map<String,Object> snapshot(String site,String nr,boolean lock){
  guard.requireSite(NoonSellerLabClient.requireSite(site));
  if(nr==null || !nr.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException("平台 ASN 编号无效");
  List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,site_code,platform_asn_nr,status,items_json,platform_updated_at FROM noon_asn_platform WHERE site_code=? AND platform_asn_nr=?"+(lock?" FOR UPDATE":""),site,nr);
  if(rows.isEmpty()) throw new IllegalArgumentException("平台 ASN 不存在，请先同步列表"); return rows.get(0);
 }
 /** 平台网络读取先完成，只有完整成功后才更新本地快照；不会改变 ERP 单据。 */
 public Map<String,Object> fetch(String site,String nr){
  Map<String,Object> row=snapshot(site,nr,false);String state=Objects.toString(row.get("status"),"");
  NoonSellerLabClient.AsnDeclaredRead read=client.readAsnDeclaredWithEvidence(site,nr);
  JsonNode declared=read.items();JsonNode received=null;
  if("ASN_STATUS_INBOUNDED".equals(state)) received=client.readAsnReceivedItems(site,nr);
  ObjectNode doc=json.createObjectNode();doc.set("declared",declared);
  if(received==null)doc.putNull("received");else doc.set("received",received);
  doc.put("declaredSinglePage",read.singlePage());
  doc.put("fetchedAt",java.time.OffsetDateTime.now().toString());
  doc.put("platformUpdatedAt",Objects.toString(row.get("platform_updated_at"),""));
  jdbc.update("UPDATE noon_asn_platform SET items_json=? WHERE id=?",doc.toString(),((Number)row.get("id")).longValue());
  return detail(site,nr);
 }
 public Map<String,Object> detail(String site,String nr){
  Map<String,Object> row=snapshot(site,nr,false);long id=((Number)row.get("id")).longValue();
  JsonNode payload=null;
  try{if(row.get("items_json")!=null) payload=json.readTree(row.get("items_json").toString());}
  catch(Exception e){throw new IllegalStateException("平台 ASN 快照格式异常，请重新获取明细",e);}
  List<Map<String,Object>> bindings=jdbc.queryForList("SELECT b.first_leg_id,b.asn_id,f.shipment_no,a.asn_no FROM noon_platform_asn_binding b JOIN log_first_leg f ON f.id=b.first_leg_id JOIN log_asn a ON a.id=b.asn_id WHERE b.platform_asn_id=?",id);
  Map<String,Object> result=new LinkedHashMap<>();result.put("platformAsnNr",nr);result.put("siteCode",site);result.put("status",row.get("status"));result.put("details",payload==null?null:json.convertValue(payload,Object.class));result.put("binding",bindings.isEmpty()?null:bindings.get(0));result.put("receiptAutoEnabled",false);
  if("ASN_STATUS_INBOUNDED".equals(Objects.toString(row.get("status"),"")) && payload!=null){
   try {
    String version=Objects.toString(row.get("platform_updated_at"),"");
    if(version.isBlank() || !version.equals(payload.path("platformUpdatedAt").asText(""))) throw new IllegalArgumentException("平台快照可能已更新，请重新获取明细");
    if(!payload.path("declaredSinglePage").asBoolean(false)) throw new IllegalArgumentException("申报明细分页尚未确认，请重新获取或人工核对");
    List<AsnGrnClassifier.Item> items=AsnGrnClassifier.classify(payload.get("declared"),payload.get("received"));
    List<String> warnings=items.stream().filter(AsnGrnClassifier.Item::review).map(x->x.partnerSku()+"："+x.note()).toList();
    result.put("receiptReview",warnings.isEmpty()?Map.of("status","READY","message","收货数量初步核对通过，尚未入库"):Map.of("status","REVIEW","message",String.join("；",warnings)));
   } catch(IllegalArgumentException e){ result.put("receiptReview",Map.of("status","REVIEW","message",e.getMessage())); }
  }
  if(result.containsKey("receiptReview")) {
   List<Map<String,Object>> reviewStatus=jdbc.queryForList("SELECT status,snapshot_hash,reason FROM noon_asn_receipt_review WHERE platform_asn_id=?",id);
   String currentHash=AsnReceiptReviewService.sha256(AsnReceiptReviewService.stableEvidence(Objects.toString(row.get("items_json"),"")));
   if(reviewStatus.size()==1 && currentHash.equals(reviewStatus.get(0).get("snapshot_hash"))) {
    if("APPROVED".equals(reviewStatus.get(0).get("status")) || "AUTO_POSTED".equals(reviewStatus.get(0).get("status"))) result.put("receiptReview",Map.of("status","APPROVED","message","已按确认数量入库，平台原始明细仍保留"));
    else if("PENDING".equals(reviewStatus.get(0).get("status"))) result.put("receiptReview",Map.of("status","REVIEW","message",Objects.toString(reviewStatus.get(0).get("reason"),"请核对")));
   } else if(reviewStatus.size()==1 && ("APPROVED".equals(reviewStatus.get(0).get("status")) || "AUTO_POSTED".equals(reviewStatus.get(0).get("status")))) {
    result.put("receiptReview",Map.of("status","REVIEW","message","入库后平台明细发生变化，请核对"));
   }
  }
  return result;
 }
 /** 展示 GRN 分类候选，不创建库存或写业务记录。 */
 public List<AsnGrnClassifier.Item> receiptCandidates(String site,String nr){
  Map<String,Object> row=snapshot(site,nr,false);
  if(!"ASN_STATUS_INBOUNDED".equals(Objects.toString(row.get("status"),"")))
   throw new IllegalArgumentException("平台 ASN 尚未完成入仓，暂不可计算可售入库");
  JsonNode doc;
  try { doc=json.readTree(Objects.toString(row.get("items_json"),"null")); }
  catch(Exception e){ throw new IllegalArgumentException("平台明细格式异常，请重新获取",e); }
  String version=Objects.toString(row.get("platform_updated_at"),"");
  if(doc==null || version.isBlank() || !version.equals(doc.path("platformUpdatedAt").asText("")))
   throw new IllegalArgumentException("平台快照可能已更新，请重新获取明细");
  return AsnGrnClassifier.classify(doc.get("declared"),doc.get("received"));
 }
 /** 入账前只读核对绑定和商品明细；不更改任何库存。 */
 public List<AsnReceiptMatcher.Match> receiptMatches(String site,String nr){return receiptMatchesReviewed(site,nr,null);}
 public List<AsnReceiptMatcher.Match> receiptMatchesReviewed(String site,String nr,Map<String,String> decisions){ return receiptMatchesInternal(site,nr,decisions,false); }
 public List<AsnReceiptMatcher.Match> receiptMatchesIndependent(String site,String nr,Map<String,String> decisions){ return receiptMatchesInternal(site,nr,decisions,true); }
 private List<AsnReceiptMatcher.Match> receiptMatchesInternal(String site,String nr,Map<String,String> decisions,boolean independent){
  Map<String,Object> row=snapshot(site,nr,false);
  List<AsnGrnClassifier.Item> candidates=receiptCandidates(site,nr);
  List<Long> ids=jdbc.queryForList("SELECT asn_id FROM noon_platform_asn_binding WHERE platform_asn_id=?",Long.class,((Number)row.get("id")).longValue());
  if(ids.size()!=1) throw new IllegalArgumentException("请先将平台 ASN 关联到系统 ASN");
  AsnDetail detail=asn.get(ids.get(0));
  if(!site.equals(detail.head().siteCode()) || !("SEALED".equals(detail.head().status()) || (independent && "RECEIVED".equals(detail.head().status()))))
   throw new IllegalArgumentException("系统 ASN 尚未发运、已收货或站点不一致，需核对");
  Declared mapping=declared(row,site);
  for(AsnItemRow line:detail.items()) {
   String mapped=mapping.partners().get(line.skuId());
   if(mapped==null || !mapped.equals(line.partnerSku()))
    throw new IllegalArgumentException("系统商品与本站平台映射不一致，需核对");
   List<java.sql.Timestamp> starts=jdbc.queryForList("SELECT MAX(snapshot_at) FROM noon_opening_proposal WHERE site_code=? AND partner_sku=? AND status='CONFIRMED'",java.sql.Timestamp.class,site,mapped);
   java.sql.Timestamp cutoff=starts.isEmpty()?null:starts.get(0);
   if(cutoff!=null && (detail.head().sealedAt()==null || !detail.head().sealedAt().isAfter(cutoff.toLocalDateTime())))
    throw new IllegalArgumentException("该 ASN 在期初时已发运，可能已计入期初，请先核对");
  }
  return independent ? AsnReceiptMatcher.matchIndependent(candidates,detail.items(),decisions) : AsnReceiptMatcher.matchReviewed(candidates,detail.items(),decisions);
 }
 /** 查某头程已关联的系统 ASN，供用户选择已有单据。 */
 public List<Map<String,Object>> candidates(long firstLegId){
  asn.availableItemsForFirstLeg(firstLegId); // 复用真实站点授权和已到海外校验
  return jdbc.queryForList("SELECT a.id,a.asn_no,a.status FROM log_first_leg_asn p JOIN log_asn a ON a.id=p.asn_id LEFT JOIN noon_platform_asn_binding b ON b.asn_id=a.id WHERE p.first_leg_id=? AND b.asn_id IS NULL AND a.status<>'CANCELLED' ORDER BY a.id DESC",firstLegId);
 }
 /** 同站点未绑定的系统单；带出已有头程，缺失或未到海外的单仅供提示。 */
 public List<Map<String,Object>> candidatesForSite(String site,String platformNr){
  snapshot(site,platformNr,false);
  return jdbc.queryForList("SELECT a.id,a.asn_no,a.status,a.created_at,l.first_leg_id,f.shipment_no,f.status AS first_leg_status,m.platform_asn_nr AS manual_nr, "
   + "(SELECT COALESCE(SUM(i.qty_shipped),0) FROM log_asn_item i WHERE i.asn_id=a.id) AS qty "
   + "FROM log_asn a LEFT JOIN log_first_leg_asn l ON l.asn_id=a.id LEFT JOIN log_first_leg f ON f.id=l.first_leg_id "
   + "LEFT JOIN noon_platform_asn_binding b ON b.asn_id=a.id LEFT JOIN noon_asn_manual_number m ON m.asn_id=a.id "
   + "WHERE a.site_code=? AND a.status<>'CANCELLED' AND b.asn_id IS NULL AND (m.platform_asn_nr IS NULL OR m.platform_asn_nr=?) ORDER BY a.id DESC",site,platformNr);
 }
 private record Declared(Map<Long,Integer> quantities,Map<Long,String> partners) {}
 private Declared declared(Map<String,Object> row,String site){
  JsonNode doc;
  try { doc=json.readTree(Objects.toString(row.get("items_json"),"null")); }
  catch(Exception e){throw new IllegalArgumentException("平台明细格式异常，请重新获取",e);}
  JsonNode items=doc==null?null:doc.path("declared");
  if(items==null || !items.isArray() || items.isEmpty()) throw new IllegalArgumentException("请先获取完整平台商品明细");
  String fetchedVersion=doc.path("platformUpdatedAt").asText("");
  String currentVersion=Objects.toString(row.get("platform_updated_at"),"");
  if(!fetchedVersion.isEmpty() && !currentVersion.isEmpty() && !fetchedVersion.equals(currentVersion)) throw new IllegalArgumentException("平台 ASN 已更新，请重新获取明细后再关联");
  Map<Long,Integer> quantities=new TreeMap<>();Map<Long,String> partners=new HashMap<>();
  for(JsonNode line:items){
   String partner=line.path("partner_sku").asText("").trim();JsonNode q=line.path("qty");
   int qty;
   try { if (q.isIntegralNumber() && q.canConvertToInt()) qty=q.intValue(); else if(q.isTextual() && q.asText().matches("[0-9]{1,10}")) qty=Integer.parseInt(q.asText()); else throw new NumberFormatException(); }
   catch(NumberFormatException e){throw new IllegalArgumentException("平台商品缺少有效 Partner SKU 或申报数量，需先核对");}
   if(partner.isEmpty() || qty<=0) throw new IllegalArgumentException("平台商品缺少有效 Partner SKU 或申报数量，需先核对");
   List<Long> mappings=jdbc.queryForList("SELECT DISTINCT sku_id FROM md_partner_sku WHERE ? IN (site_code, CASE WHEN site_code='SHARED' THEN 'AE' END, CASE WHEN site_code='SHARED' THEN 'SA' END) AND partner_sku=? AND business_model='noon'",Long.class,site,partner);
   if(mappings.size()!=1) throw new IllegalArgumentException("平台商品 "+partner+" 缺少唯一的本站点 SKU 映射，请先处理");
   long sku=mappings.get(0);String old=partners.putIfAbsent(sku,partner);
   if(old!=null && !old.equals(partner)) throw new IllegalArgumentException("多个平台商品映射同一系统 SKU，无法自动分配，请先核对");
   Integer partnerCount=jdbc.queryForObject("SELECT COUNT(DISTINCT partner_sku) FROM md_partner_sku WHERE ? IN (site_code, CASE WHEN site_code='SHARED' THEN 'AE' END, CASE WHEN site_code='SHARED' THEN 'SA' END) AND sku_id=? AND business_model='noon'",Integer.class,site,sku);
   if(partnerCount==null || partnerCount!=1) throw new IllegalArgumentException("系统 SKU 对应多个平台商品，无法安全自动关联，请先核对映射");
   try{quantities.merge(sku,qty,Math::addExact);}catch(ArithmeticException e){throw new IllegalArgumentException("平台数量过大",e);}
  }
  return new Declared(quantities,partners);
 }
 private List<AsnCreateLine> allocate(Declared declared,List<AsnAvailableItem> available){
  List<AsnCreateLine> lines=new ArrayList<>();
  for(var entry:declared.quantities().entrySet()){
   int left=entry.getValue();
   for(AsnAvailableItem item:available){if(item.skuId()!=entry.getKey() || left<=0)continue;int take=(int)Math.min(left,item.avail());if(take>0){lines.add(new AsnCreateLine(item.skuId(),null,take,declared.partners().get(item.skuId()),item.purOrderItemId()));left-=take;}}
   if(left>0)throw new IllegalArgumentException("头程中的对应商品可安排数量不足，或尚未登记采购收货");
  }
  return lines;
 }
 private List<AsnAvailableItem> availableForSite(String site,long firstLegId){
  List<AsnAvailableItem> available=asn.availableItemsForFirstLeg(firstLegId);
  List<String> sites=jdbc.queryForList("SELECT site_code FROM log_first_leg WHERE id=?",String.class,firstLegId);
  if(sites.size()!=1 || !site.equals(sites.get(0))) throw new IllegalArgumentException("头程与平台 ASN 站点不一致");
  return available;
 }
 public List<Map<String,Object>> preview(String site,String nr,long firstLegId){
  Declared declared=declared(snapshot(site,nr,false),site);
  List<AsnAvailableItem> available=availableForSite(site,firstLegId);
  List<AsnCreateLine> lines=allocate(declared,available);
  List<Map<String,Object>> result=new ArrayList<>();
  for(AsnCreateLine line:lines){
   AsnAvailableItem source=available.stream().filter(x->x.purOrderItemId()==line.purOrderItemId()).findFirst().orElseThrow();
   result.add(Map.of("orderNo",source.orderNo(),"partnerSku",line.partnerSku(),"skuId",line.skuId(),"qty",line.qtyShipped(),"available",source.avail()));
  }
  return result;
 }
 @Transactional(rollbackFor=Exception.class)
 public Map<String,Object> bind(PlatformAsnBindInput in){
  if(in==null || in.firstLegId()==null || in.firstLegId()<=0) throw new IllegalArgumentException("请选择头程单");
  Map<String,Object> row=snapshot(in.siteCode(),in.platformAsnNr(),true);long platformId=((Number)row.get("id")).longValue();
  List<Long> manualOwners=jdbc.queryForList("SELECT asn_id FROM noon_asn_manual_number WHERE site_code=? AND platform_asn_nr=? FOR UPDATE",Long.class,in.siteCode(),in.platformAsnNr());
  if(!manualOwners.isEmpty() && (in.existingAsnId()==null || !manualOwners.get(0).equals(in.existingAsnId()))) throw new IllegalArgumentException("此 Noon ASN 入仓号已填在其他系统单，请选择对应系统 ASN 关联");
  if(in.existingAsnId()!=null) {
   List<String> manual=jdbc.queryForList("SELECT platform_asn_nr FROM noon_asn_manual_number WHERE asn_id=? FOR UPDATE",String.class,in.existingAsnId());
   if(!manual.isEmpty() && !manual.get(0).equals(in.platformAsnNr())) throw new IllegalArgumentException("系统 ASN 填写的平台编号不一致");
  }
  String state=Objects.toString(row.get("status"),"");
  if(state.contains("CANCELED") || state.contains("CANCELLED") || state.contains("EXPIRED")) throw new IllegalArgumentException("平台 ASN 已取消或过期，不能绑定发运单");
  List<Map<String,Object>> previous=jdbc.queryForList("SELECT first_leg_id,asn_id FROM noon_platform_asn_binding WHERE platform_asn_id=?",platformId);
  if(!previous.isEmpty()) {
   Map<String,Object> bound=previous.get(0);long leg=((Number)bound.get("first_leg_id")).longValue(),existing=((Number)bound.get("asn_id")).longValue();
   if(leg!=in.firstLegId() || (in.existingAsnId()!=null && existing!=in.existingAsnId())) throw new IllegalArgumentException("该平台 ASN 已绑定其他单据");
   return Map.of("asnId",existing,"replayed",true);
  }
  Declared declared=declared(row,in.siteCode());
  List<AsnAvailableItem> available=availableForSite(in.siteCode(),in.firstLegId());
  Long asnId=in.existingAsnId();
  if(asnId!=null){
   List<String> asnStates=jdbc.queryForList("SELECT status FROM log_asn WHERE id=? AND site_code=? FOR UPDATE",String.class,asnId,in.siteCode());
   if(asnStates.size()!=1 || "CANCELLED".equals(asnStates.get(0))) throw new IllegalArgumentException("系统 ASN 不存在、已取消或站点不一致");
   List<Long> membership=jdbc.queryForList("SELECT first_leg_id FROM log_first_leg_asn WHERE asn_id=?",Long.class,asnId);
   if(membership.size()!=1 || !membership.get(0).equals(in.firstLegId())) throw new IllegalArgumentException("系统 ASN 不属于所选头程");
   List<Map<String,Object>> lines=jdbc.queryForList("SELECT sku_id,SUM(qty_shipped) qty FROM log_asn_item WHERE asn_id=? GROUP BY sku_id",asnId);
   Map<Long,Integer> erpQty=new TreeMap<>();for(Map<String,Object> l:lines)erpQty.put(((Number)l.get("sku_id")).longValue(),((Number)l.get("qty")).intValue());
   if(!declared.quantities().equals(erpQty)) throw new IllegalArgumentException("平台与系统 ASN 的商品或申报数量不一致，请先核对");
  }else{
   List<AsnCreateLine> lines=allocate(declared,available);
   AsnResult created=asn.create(new AsnCreateInput(in.siteCode(),in.warehouseCode(),in.requestId(),null,lines,"DIRECT_PURCHASE",in.firstLegId()));asnId=created.asnId();
  }
  jdbc.update("INSERT INTO noon_platform_asn_binding(platform_asn_id,first_leg_id,asn_id,created_by) VALUES(?,?,?,?)",platformId,in.firstLegId(),asnId,guard.requireCurrentUserId());
  return Map.of("asnId",asnId,"replayed",false);
 }
}
