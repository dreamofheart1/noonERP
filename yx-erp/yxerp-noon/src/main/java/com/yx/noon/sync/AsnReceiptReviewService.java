package com.yx.noon.sync;

import com.yx.framework.security.site.SiteAuthGuard;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Site-scoped queue of platform receipt evidence that cannot be posted automatically. */
@Service
public class AsnReceiptReviewService {
 private final JdbcTemplate jdbc; private final SiteAuthGuard guard; private final PlatformAsnLinkService links;
 public AsnReceiptReviewService(JdbcTemplate jdbc,SiteAuthGuard guard,PlatformAsnLinkService links){this.jdbc=jdbc;this.guard=guard;this.links=links;}
 @Transactional(rollbackFor=Exception.class)
 public boolean assess(String site,String nr){
  guard.requireSite(NoonSellerLabClient.requireSite(site));
  if(nr==null || !nr.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException("平台 ASN 编号无效");
  List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,status,items_json FROM noon_asn_platform WHERE site_code=? AND platform_asn_nr=? FOR UPDATE",site,nr);
  if(rows.size()!=1) throw new IllegalArgumentException("平台 ASN 不存在");
  var row=rows.get(0); if(!"ASN_STATUS_INBOUNDED".equals(row.get("status"))) return false;
  String reason;
  try {
   try {
    var doc=new com.fasterxml.jackson.databind.ObjectMapper().readTree(Objects.toString(row.get("items_json"),"null"));
    if(doc==null || !doc.path("declaredSinglePage").asBoolean(false)) throw new IllegalArgumentException("申报明细分页尚未确认，请重新获取或人工核对");
   } catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException("平台明细格式异常，请重新获取",e);}
   var problems=links.receiptCandidates(site,nr).stream().filter(AsnGrnClassifier.Item::review).map(x->x.partnerSku()+"："+x.note()).toList();
   if(problems.isEmpty()) {
    long platformId=((Number)row.get("id")).longValue();
    String current=sha256(stableEvidence(Objects.toString(row.get("items_json"),"")));
    List<Map<String,Object>> old=jdbc.queryForList("SELECT status,snapshot_hash FROM noon_asn_receipt_review WHERE platform_asn_id=? AND site_code=? FOR UPDATE",platformId,site);
    if(!old.isEmpty() && ("APPROVED".equals(old.get(0).get("status")) || "AUTO_POSTED".equals(old.get(0).get("status"))) && !current.equals(old.get(0).get("snapshot_hash"))) {
     save(site,row,"入库后平台明细发生变化，请核对");
     return true;
    }
    jdbc.update("UPDATE noon_asn_receipt_review SET status='SUPERSEDED',updated_at=CURRENT_TIMESTAMP(3) WHERE platform_asn_id=? AND site_code=? AND status='PENDING' AND snapshot_hash<>?",platformId,site,current);
    return false;
   }
   reason=String.join("；",problems);
  } catch(IllegalArgumentException e){ reason=e.getMessage(); }
  save(site,row,reason);
  return true;
 }
 @Transactional(rollbackFor=Exception.class)
 public void recordFailure(String site,String nr,String reason){
  guard.requireSite(NoonSellerLabClient.requireSite(site));
  if(nr==null || !nr.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException("平台 ASN 编号无效");
  List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,status,items_json FROM noon_asn_platform WHERE site_code=? AND platform_asn_nr=? FOR UPDATE",site,nr);
  if(rows.size()!=1 || !"ASN_STATUS_INBOUNDED".equals(rows.get(0).get("status"))) throw new IllegalArgumentException("平台 ASN 不存在或尚未入仓");
  save(site,rows.get(0),reason);
 }
 private void save(String site,Map<String,Object> row,String reason){
  if(reason==null || reason.isBlank()) reason="平台收货明细需要核对";
  if(reason.length()>1000) reason=reason.substring(0,1000);
  String raw=Objects.toString(row.get("items_json"),"");
  String hash=sha256(stableEvidence(raw));
  jdbc.update("INSERT INTO noon_asn_receipt_review(platform_asn_id,site_code,snapshot_hash,status,reason,created_at,updated_at) VALUES(?,?,?,'PENDING',?,CURRENT_TIMESTAMP(3),CURRENT_TIMESTAMP(3)) ON DUPLICATE KEY UPDATE status=CASE WHEN snapshot_hash=VALUES(snapshot_hash) THEN status ELSE 'PENDING' END,reason=VALUES(reason),updated_at=CURRENT_TIMESTAMP(3),snapshot_hash=VALUES(snapshot_hash)",((Number)row.get("id")).longValue(),site,hash,reason);
 }
 public List<Map<String,Object>> pending(){
  List<String> sites=guard.allowedSiteCodes(); if(sites.isEmpty()) return List.of();
  String marks=String.join(",",Collections.nCopies(sites.size(),"?"));
  return jdbc.queryForList("SELECT r.id,r.site_code,p.platform_asn_nr,r.reason,r.updated_at FROM noon_asn_receipt_review r JOIN noon_asn_platform p ON p.id=r.platform_asn_id AND p.site_code=r.site_code WHERE r.status='PENDING' AND r.site_code IN ("+marks+") ORDER BY r.updated_at DESC,r.id DESC LIMIT 100",sites.toArray());
 }
 static String stableEvidence(String raw){
  try {
   var doc=new com.fasterxml.jackson.databind.ObjectMapper().readTree(raw);
   if(doc!=null && doc.isObject()) ((com.fasterxml.jackson.databind.node.ObjectNode)doc).remove("fetchedAt");
   return doc==null?raw:doc.toString();
  } catch(com.fasterxml.jackson.core.JsonProcessingException e){return raw;}
 }
 static String sha256(String value){
  try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
  catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
 }
}
