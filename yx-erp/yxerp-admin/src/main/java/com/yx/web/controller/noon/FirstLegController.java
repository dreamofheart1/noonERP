package com.yx.web.controller.noon;

import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.shipment.FirstLegInput;
import com.yx.noon.shipment.FirstLegService;
import com.yx.noon.shipment.FirstLegUpdateInput;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/noon/inventory/first-leg")
public class FirstLegController {
    private final FirstLegService service;
    public FirstLegController(FirstLegService service) { this.service=service; }
    @PreAuthorize("@ss.hasPermi('noon:inventory:shipment:create')")
    @PostMapping("/create") public AjaxResult create(@RequestBody FirstLegInput in){return AjaxResult.success(service.create(in));}
    @PreAuthorize("@ss.hasPermi('noon:inventory:shipment:list')")
    @GetMapping("/list") public AjaxResult list(@RequestParam(required=false) String siteCode,@RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="10") int limit,@RequestParam(required=false) String shipmentNo,@RequestParam(required=false) String trackingNo,@RequestParam(required=false) String status){return AjaxResult.success(service.list(siteCode,offset,limit,shipmentNo,trackingNo,status));}
    @PreAuthorize("@ss.hasPermi('noon:inventory:shipment:list')")
    @GetMapping("/{id}/orders") public AjaxResult orders(@PathVariable long id){return AjaxResult.success(service.orders(id));}
    @PreAuthorize("@ss.hasPermi('noon:inventory:shipment:list') and @ss.hasPermi('noon:purchasing:order:list')")
    @GetMapping("/{id}/detail") public AjaxResult detail(@PathVariable long id){return AjaxResult.success(service.detail(id));}
    @PreAuthorize("@ss.hasPermi('noon:inventory:shipment:create')")
    @PostMapping("/{id}/update") public AjaxResult update(@PathVariable long id,@RequestBody FirstLegUpdateInput in){service.update(id,in);return AjaxResult.success();}
    @PreAuthorize("@ss.hasPermi('noon:inventory:shipment:create')")
    @PostMapping("/{id}/{action}") public AjaxResult transition(@PathVariable long id,@PathVariable String action){service.transition(id,action);return AjaxResult.success();}
    @ExceptionHandler(IllegalArgumentException.class) public AjaxResult invalid(IllegalArgumentException e){return AjaxResult.error(400,e.getMessage());}
}
