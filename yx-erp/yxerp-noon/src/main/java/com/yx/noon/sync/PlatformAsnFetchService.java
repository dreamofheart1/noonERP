package com.yx.noon.sync;
import com.yx.common.utils.SecurityUtils;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Orchestrates snapshot read, exception queue and safe posting without holding a transaction during network I/O. */
@Service
public class PlatformAsnFetchService {
 private final PlatformAsnLinkService links; private final AsnReceiptReviewService reviews; private final PlatformAsnReceiptService receipts;
 public PlatformAsnFetchService(PlatformAsnLinkService links,AsnReceiptReviewService reviews,PlatformAsnReceiptService receipts){this.links=links;this.reviews=reviews;this.receipts=receipts;}
 public Map<String,Object> fetch(String site,String nr){
  var result=links.fetch(site,nr);
  reviews.assess(site,nr);
  Object assessment=result.get("receiptReview");
  if(result.get("binding")!=null && assessment instanceof Map<?,?> state && "READY".equals(state.get("status")) && SecurityUtils.hasPermi("noon:inventory:asn:receive")) {
   try {
    var received=receipts.receive(site,nr);
    result.put("receiptAction",received.replayed()?"ALREADY_RECEIVED":"RECEIVED");
   } catch(IllegalArgumentException e){reviews.recordFailure(site,nr,e.getMessage());result.put("receiptAction","PENDING");result.put("receiptActionMessage",e.getMessage());result.put("receiptReview",Map.of("status","REVIEW","message",e.getMessage()==null?"请核对":e.getMessage()));}
  }
  return result;
 }
}
