package com.yx.web.controller.noon;
import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.sync.PlatformAsnBindInput;
import com.yx.noon.sync.PlatformAsnLinkService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/noon/sellerlab/asn-link")
public class PlatformAsnLinkController {
 private final PlatformAsnLinkService service;
 public PlatformAsnLinkController(PlatformAsnLinkService service){this.service=service;}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:list')")
 @GetMapping("/detail") public AjaxResult detail(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(service.detail(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @PostMapping("/fetch") public AjaxResult fetch(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(service.fetch(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @GetMapping("/candidates") public AjaxResult candidates(@RequestParam long firstLegId){return AjaxResult.success(service.candidates(firstLegId));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @GetMapping("/site-candidates") public AjaxResult siteCandidates(@RequestParam String siteCode,@RequestParam String platformAsnNr){return AjaxResult.success(service.candidatesForSite(siteCode,platformAsnNr));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @GetMapping("/preview") public AjaxResult preview(@RequestParam String siteCode,@RequestParam String platformAsnNr,@RequestParam long firstLegId){return AjaxResult.success(service.preview(siteCode,platformAsnNr,firstLegId));}
 @PreAuthorize("@ss.hasPermi('noon:inventory:asn:create')")
 @PostMapping("/bind") public AjaxResult bind(@RequestBody PlatformAsnBindInput in){return AjaxResult.success(service.bind(in));}
 @ExceptionHandler(IllegalArgumentException.class) public AjaxResult bad(IllegalArgumentException e){return AjaxResult.error(400,e.getMessage());}
}
