package com.yx.web.controller.noon;

import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.sync.NoonRtvService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/noon/sellerlab/rtv")
public class NoonRtvController {
    private final NoonRtvService service;

    public NoonRtvController(NoonRtvService service) {
        this.service = service;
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
}
