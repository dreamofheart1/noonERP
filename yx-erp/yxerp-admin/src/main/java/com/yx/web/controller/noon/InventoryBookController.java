package com.yx.web.controller.noon;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.sync.InventoryBookCreationService;
import com.yx.noon.sync.InventoryBookService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/noon/inventory/books")
public class InventoryBookController {
    private static final String READ = "@ss.hasPermi('noon:masterdata:warehouse:list')";
    private static final String WRITE = "@ss.hasPermi('noon:masterdata:warehouse:save')";
    private final InventoryBookService service;

    public InventoryBookController(InventoryBookService service) { this.service = service; }

    @PreAuthorize(READ)
    @GetMapping
    public AjaxResult list(@RequestParam String siteCode) {
        return AjaxResult.success(service.list(siteCode));
    }

    @PreAuthorize(WRITE)
    @PostMapping
    public AjaxResult create(@RequestBody InventoryBookCreationService.Request request) throws JsonProcessingException {
        return AjaxResult.success(service.create(request));
    }

    @PreAuthorize(WRITE)
    @PostMapping("/{id}/update")
    public AjaxResult update(@PathVariable long id) throws JsonProcessingException {
        service.update(id);
        return AjaxResult.success();
    }

    @PreAuthorize(WRITE)
    @PostMapping("/{id}/refresh")
    public AjaxResult refresh(@PathVariable long id) throws JsonProcessingException {
        service.refresh(id);
        return AjaxResult.success();
    }

    @PreAuthorize("@ss.hasPermi('noon:inventory:ledger:list')")
    @GetMapping("/{id}")
    public AjaxResult compare(@PathVariable long id, @RequestParam(required=false) Long snapshotId) throws JsonProcessingException {
        return AjaxResult.success(service.compare(id,snapshotId));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:warehouse:status')")
    @DeleteMapping("/{id}")
    public AjaxResult remove(@PathVariable long id) {
        service.remove(id);
        return AjaxResult.success();
    }

    @PreAuthorize(READ + " and @ss.hasPermi('noon:inventory:ledger:list')")
    @PostMapping("/{id}/differences.xlsx")
    public void differences(@PathVariable long id, @RequestParam long snapshotId,
                            @RequestParam(defaultValue = "false") boolean positiveLossOnly,
                            jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
        byte[] report = service.differences(id, snapshotId, positiveLossOnly);
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=Noon-FBN-review.xlsx");
        response.getOutputStream().write(report);
    }

    @PreAuthorize(READ + " and @ss.hasPermi('noon:inventory:ledger:list')")
    @GetMapping("/{id}/losses")
    public AjaxResult losses(@PathVariable long id,@RequestParam long snapshotId) throws JsonProcessingException {
        return AjaxResult.success(service.losses(id,snapshotId));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public AjaxResult invalid(IllegalArgumentException e) { return AjaxResult.error(e.getMessage()); }
}
