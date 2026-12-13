package com.yx.web.controller.noon;

import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.sync.NoonRtvService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/noon/sellerlab/rtv")
public class NoonRtvController {
    private final NoonRtvService service;
    private final com.yx.noon.sync.NoonRtvConfirmationService confirmations;

    public NoonRtvController(NoonRtvService service, com.yx.noon.sync.NoonRtvConfirmationService confirmations) {
        this.service = service;
        this.confirmations = confirmations;
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping
    public AjaxResult list(@RequestParam String siteCode) {
        return AjaxResult.success(service.list(siteCode));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/sync")
    public AjaxResult sync(@RequestParam String siteCode) {
        return AjaxResult.success(service.sync(siteCode));
    }
    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/confirm")
    public AjaxResult confirm(@RequestBody com.yx.noon.sync.NoonRtvConfirmationService.Request request)
            throws com.fasterxml.jackson.core.JsonProcessingException {
        confirmations.confirm(request);
        return AjaxResult.success();
    }
}
