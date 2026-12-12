package com.yx.web.controller.noon;
import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.sync.PlatformAsnFetchService;
import com.yx.noon.sync.AsnInventoryConfirmation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.yx.noon.sync.PlatformAsnBindInput;
import com.yx.noon.sync.PlatformAsnLinkService;
import com.yx.noon.sync.PlatformAsnReceiptService;
import com.yx.noon.sync.AsnReceiptReviewService;
import com.yx.noon.sync.PlatformAsnReviewInput;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/noon/sellerlab/asn-link")
public class PlatformAsnLinkController {
 private final PlatformAsnLinkService service;
 private final PlatformAsnReceiptService receipt;
 private final AsnReceiptReviewService reviews;
 private final PlatformAsnFetchService fetcher;
 private final AsnInventoryConfirmation confirmations;
 public PlatformAsnLinkController(PlatformAsnLinkService service,PlatformAsnReceiptService receipt,AsnReceiptReviewService reviews,PlatformAsnFetchService fetcher,AsnInventoryConfirmation confirmations){this.service=service;this.receipt=receipt;this.reviews=reviews;this.fetcher=fetcher;this.confirmations=confirmations;}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:list')")
 @GetMapping("/detail") public AjaxResult detail(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(service.detail(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:list')")
 @GetMapping("/receipt-candidates") public AjaxResult receiptCandidates(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(service.receiptCandidates(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:list')")
 @GetMapping("/receipt-matches") public AjaxResult receiptMatches(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(service.receiptMatches(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:receive')")
 @PostMapping("/receive") public AjaxResult receive(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(receipt.receive(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:receive')")
 @PostMapping("/receipt-review/approve") public AjaxResult approve(@RequestBody PlatformAsnReviewInput input){
  if(input==null) throw new IllegalArgumentException("审核请求不能为空");
  return AjaxResult.success(receipt.receiveReviewed(input.siteCode(),input.platformAsnNr(),input.decisions()));
 }
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:list')")
 @GetMapping("/receipt-reviews") public AjaxResult reviews(){return AjaxResult.success(reviews.pending());}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @PostMapping("/fetch") public AjaxResult fetch(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(fetcher.fetch(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @GetMapping("/candidates") public AjaxResult candidates(@RequestParam long firstLegId){return AjaxResult.success(service.candidates(firstLegId));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @GetMapping("/site-candidates") public AjaxResult siteCandidates(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(service.candidatesForSite(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @GetMapping("/preview") public AjaxResult preview(@RequestParam String siteCode,@RequestParam String platformAsnNr,@RequestParam long firstLegId){return AjaxResult.success(service.preview(siteCode,platformAsnNr,firstLegId));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @PostMapping("/bind") public AjaxResult bind(@RequestBody PlatformAsnBindInput in){return AjaxResult.success(service.bind(in));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:list')")
 @GetMapping("/inventory-confirmation")
 public AjaxResult confirmation(@RequestParam String siteCode,@RequestParam String platformAsnNr) throws JsonProcessingException {
  return AjaxResult.success(confirmations.detail(siteCode,platformAsnNr));
 }
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:receive')")
 @PostMapping("/inventory-confirmation")
 public AjaxResult confirm(@RequestBody AsnInventoryConfirmation.Request request) throws JsonProcessingException {
  confirmations.confirm(request);
  return AjaxResult.success();
 }
 @ExceptionHandler(IllegalArgumentException.class) public AjaxResult bad(IllegalArgumentException e){return AjaxResult.error(400,e.getMessage());}
}
