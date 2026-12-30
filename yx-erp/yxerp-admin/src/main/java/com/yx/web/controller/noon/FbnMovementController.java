package com.yx.web.controller.noon;

import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.sync.FbnMovementService;
import java.time.LocalDate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/noon/fbn-movements")
@PreAuthorize("@ss.hasPermi('noon:inventory:ledger:list')")
public class FbnMovementController {
    private final FbnMovementService service;
    public FbnMovementController(FbnMovementService service) { this.service = service; }

    @GetMapping("/status")
    public AjaxResult status(@RequestParam String siteCode) { return AjaxResult.success(service.status(siteCode)); }

    @PostMapping("/sync")
    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save') and @ss.hasPermi('noon:inventory:ledger:list')")
    public AjaxResult sync(@RequestParam String siteCode,@RequestParam(required=false) LocalDate from,
                           @RequestParam(required=false) LocalDate to) {
        service.start(siteCode,from,to);
        return AjaxResult.success();
    }

    @GetMapping
    public AjaxResult list(@RequestParam String siteCode,@RequestParam(defaultValue="") String sku,
                           @RequestParam(defaultValue="") String type,@RequestParam(required=false) LocalDate from,
                           @RequestParam(required=false) LocalDate to,@RequestParam(defaultValue="0") int offset) {
        return AjaxResult.success(service.list(siteCode,sku,type,from,to,offset));
    }

    @GetMapping("/asn")
    public AjaxResult asn(@RequestParam String siteCode, @RequestParam String platformAsnNr) {
        return AjaxResult.success(service.inboundForAsn(siteCode, platformAsnNr));
    }

    @GetMapping("/compare")
    public AjaxResult compare(@RequestParam String siteCode) { return AjaxResult.success(service.compare(siteCode)); }

    @ExceptionHandler(IllegalArgumentException.class)
    public AjaxResult invalid(IllegalArgumentException e) { return AjaxResult.error(e.getMessage()); }
}
