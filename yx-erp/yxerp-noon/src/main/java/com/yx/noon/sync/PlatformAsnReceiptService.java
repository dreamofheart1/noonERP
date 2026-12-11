package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.asn.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Posts verified GRN evidence through the existing ASN inventory transaction. */
@Service
public class PlatformAsnReceiptService {
 private final JdbcTemplate jdbc; private final SiteAuthGuard guard;
 private final PlatformAsnLinkService links; private final AsnService asn; private final NoonWarehousePostingService posting;
 @org.springframework.beans.factory.annotation.Autowired
 public PlatformAsnReceiptService(JdbcTemplate jdbc,SiteAuthGuard guard,PlatformAsnLinkService links,AsnService asn,NoonWarehousePostingService posting){this.jdbc=jdbc;this.guard=guard;this.links=links;this.asn=asn;this.posting=posting;}
 public PlatformAsnReceiptService(JdbcTemplate jdbc,SiteAuthGuard guard,PlatformAsnLinkService links,AsnService asn){this(jdbc,guard,links,asn,new NoonWarehousePostingService(jdbc,asn));}
 @Transactional(rollbackFor=Exception.class)
 public AsnResult receive(String site,String nr){
  guard.requireSite(NoonSellerLabClient.requireSite(site));
  if(nr==null || !nr.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException("平台 ASN 编号无效");
  List<Map<String,Object>> rows=jdbc.queryForList("SELECT p.id,p.items_json,b.asn_id FROM noon_asn_platform p JOIN noon_platform_asn_binding b ON b.platform_asn_id=p.id WHERE p.site_code=? AND p.platform_asn_nr=? FOR UPDATE",site,nr);
  if(rows.size()!=1) throw new IllegalArgumentException("请先将平台 ASN 关联到系统 ASN");
  long platformId=((Number)rows.get(0).get("id")).longValue(),asnId=((Number)rows.get(0).get("asn_id")).longValue();
  String requestId="NOONGRN_"+platformId;
  String raw=Objects.toString(rows.get(0).get("items_json"),"null");
  String snapshotHash=AsnReceiptReviewService.sha256(AsnReceiptReviewService.stableEvidence(raw));
  List<Map<String,Object>> prior=jdbc.queryForList("SELECT status,snapshot_hash FROM noon_asn_receipt_review WHERE platform_asn_id=? AND site_code=? FOR UPDATE",platformId,site);
  if(!prior.isEmpty() && "PENDING".equals(prior.get(0).get("status"))) throw new IllegalArgumentException("该 ASN 存在待核事项，请先处理");
  AsnResult previous=posting.previous(platformId,asnId,site);
  if(previous!=null){
   if(!Long.valueOf(asnId).equals(previous.asnId()) || !"RECEIVE".equals(previous.action())) throw new IllegalStateException("原收货记录与关联单据不一致，请核对");
   if(prior.size()!=1 || !snapshotHash.equals(prior.get(0).get("snapshot_hash"))) throw new IllegalArgumentException("入库后平台明细发生变化，请核对");
   return previous;
  }
  if(!prior.isEmpty() && ("AUTO_POSTED".equals(prior.get(0).get("status")) || "APPROVED".equals(prior.get(0).get("status")))) throw new IllegalArgumentException("该单据曾按旧流程入库，请先核对，避免重复入账");
  try {
   var doc=new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
   if(doc==null || !doc.path("declaredSinglePage").asBoolean(false)) throw new IllegalArgumentException("申报明细分页尚未确认，请核对后处理");
  } catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException("平台明细格式异常，请重新获取",e);}
  List<AsnReceiptMatcher.Match> matches=links.receiptMatchesIndependent(site,nr,null);
  AsnResult result=posting.post(platformId,asnId,site,snapshotHash,matches);
  jdbc.update("INSERT INTO noon_asn_receipt_review(platform_asn_id,site_code,snapshot_hash,status,reason,created_at,updated_at) VALUES(?,?,?,'AUTO_POSTED','正常收货已入库',CURRENT_TIMESTAMP(3),CURRENT_TIMESTAMP(3)) ON DUPLICATE KEY UPDATE snapshot_hash=VALUES(snapshot_hash),status='AUTO_POSTED',reason=VALUES(reason),updated_at=CURRENT_TIMESTAMP(3)",platformId,site,snapshotHash);
  return result;
 }
 /** Explicit review; records the choices atomically with the inventory receipt. */
 @Transactional(rollbackFor=Exception.class)
 public AsnResult receiveReviewed(String site,String nr,Map<String,String> decisions){
  guard.requireSite(NoonSellerLabClient.requireSite(site));
  Long actor=guard.requireCurrentUserId();
  if(nr==null || !nr.matches("[A-Za-z0-9_-]{1,128}") || decisions==null || decisions.isEmpty()) throw new IllegalArgumentException("请选择需要审核的商品和入库数量依据");
  List<Map<String,Object>> rows=jdbc.queryForList("SELECT p.id,p.items_json,b.asn_id FROM noon_asn_platform p JOIN noon_platform_asn_binding b ON b.platform_asn_id=p.id WHERE p.site_code=? AND p.platform_asn_nr=? FOR UPDATE",site,nr);
  if(rows.size()!=1) throw new IllegalArgumentException("请先关联系统 ASN");
  var row=rows.get(0);long platformId=((Number)row.get("id")).longValue(),asnId=((Number)row.get("asn_id")).longValue();
  List<Map<String,Object>> review=jdbc.queryForList("SELECT id,status,snapshot_hash FROM noon_asn_receipt_review WHERE platform_asn_id=? AND site_code=? FOR UPDATE",platformId,site);
  if(review.size()!=1 || !"PENDING".equals(review.get(0).get("status"))) throw new IllegalArgumentException("该 ASN 没有待处理的审核");
  String raw=Objects.toString(row.get("items_json"),"");
  String actualHash=AsnReceiptReviewService.sha256(AsnReceiptReviewService.stableEvidence(raw));
  if(!actualHash.equals(review.get(0).get("snapshot_hash"))) throw new IllegalArgumentException("平台明细已变化，请重新获取并核对");
  try {
   var doc=new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
   if(doc==null || !doc.path("declaredSinglePage").asBoolean(false)) throw new IllegalArgumentException("申报分页未确认，不能审核入库");
  } catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException("平台明细格式异常",e);}
  var candidates=links.receiptCandidates(site,nr);
  Set<String> required=new HashSet<>();
  for(var item:candidates) if(item.review()) {
   if(!"正常与拒收数量超过申报，需核对".equals(item.note())) throw new IllegalArgumentException("收货证据不完整，不能审核入库");
   required.add(item.partnerSku());
  }
  if(required.isEmpty() || !required.equals(decisions.keySet())) throw new IllegalArgumentException("请逐项选择异常商品的入库依据");
  String requestId="NOONGRN_"+platformId;
  if(posting.previous(platformId,asnId,site)!=null) throw new IllegalArgumentException("该 ASN 已入库，请勿重复审核");
  var matches=links.receiptMatchesIndependent(site,nr,decisions);
  AsnResult result=posting.post(platformId,asnId,site,actualHash,matches);
  try {
   String decisionJson=new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(decisions);
   int changed=jdbc.update("UPDATE noon_asn_receipt_review SET status='APPROVED',decision_json=?,reviewed_by=?,reviewed_at=CURRENT_TIMESTAMP(3),updated_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='PENDING'",decisionJson,actor,((Number)review.get(0).get("id")).longValue());
   if(changed!=1) throw new IllegalStateException("审核状态已变化，请重试");
  } catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalStateException(e);}
  return result;
 }

}
