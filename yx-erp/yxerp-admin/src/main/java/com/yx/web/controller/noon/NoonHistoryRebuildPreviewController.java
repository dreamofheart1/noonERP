package com.yx.web.controller.noon;

import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.sync.NoonHistoryRebuildPreviewService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/noon/sellerlab/history-rebuild")
public class NoonHistoryRebuildPreviewController {
 private final NoonHistoryRebuildPreviewService service;
 public NoonHistoryRebuildPreviewController(NoonHistoryRebuildPreviewService service){this.service=service;}
 @PreAuthorize("@ss.hasPermi('noon:inventory:ledger:list')")
 @GetMapping("/preview") public AjaxResult preview(@RequestParam String siteCode){return AjaxResult.success(service.preview(siteCode));}
}
