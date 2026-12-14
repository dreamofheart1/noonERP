package com.yx.web.controller.noon;

import com.yx.noon.masterdata.PageResult;
import com.yx.noon.masterdata.SkuQuery;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.security.access.prepost.PreAuthorize;
import com.yx.common.core.domain.AjaxResult;
import com.yx.noon.masterdata.SkuInput;
import com.yx.noon.masterdata.SkuRow;
import com.yx.noon.masterdata.SkuService;

/** M2 SKU主数据管理入口。业务校验与站点授权在 SkuService 内执行。 */
@RestController
@RequestMapping("/noon/masterdata/sku")
public class SkuController
{
    private final SkuService service;
    private final com.yx.noon.masterdata.SpuGroupService groups;
    public SkuController(SkuService service, com.yx.noon.masterdata.SpuGroupService groups) { this.service = service; this.groups = groups; }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/groups")
    public AjaxResult groups(@RequestParam(defaultValue="0") int offset, @RequestParam(defaultValue="20") int limit,
                             @RequestParam(required=false) String keyword, @RequestParam(required=false) String nameEn, @RequestParam(required=false) String brand, @RequestParam(required=false) String status)
    { return AjaxResult.success(groups.groups(offset, Math.min(Math.max(limit,1),200), keyword, nameEn, brand, status)); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/spu-options")
    public AjaxResult spuOptions() { return AjaxResult.success(groups.options()); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/spu-assign")
    public AjaxResult assign(@RequestBody com.yx.noon.masterdata.SpuGroupService.Assign input)
    { groups.assign(input); return AjaxResult.success(); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/spu-unassign")
    public AjaxResult unassign(@RequestBody java.util.List<Long> ids)
    { groups.unassign(ids); return AjaxResult.success(); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/groups-sort")
    public AjaxResult groupSort(@RequestBody com.yx.noon.masterdata.SpuGroupService.SortRequest input)
    { groups.sort(input); return AjaxResult.success(); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/list")
    public AjaxResult list(@RequestParam(required = false) String siteCode,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(required = false) String skuCode,
            @RequestParam(required = false) String nameEn,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) String status)
    {
        SkuQuery q = new SkuQuery(skuCode, nameEn, brand, status);
        PageResult<SkuRow> page = service.list(siteCode, offset, Math.min(Math.max(limit, 1), 200), q);
        return AjaxResult.success(page);
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/{id}")
    public AjaxResult get(@PathVariable long id) { return AjaxResult.success(service.get(id)); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/save")
    public AjaxResult save(@RequestBody SkuInput in) { return AjaxResult.success(service.save(in)); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/{id}/update")
    public AjaxResult update(@PathVariable long id, @RequestBody SkuInput in) { return AjaxResult.success(service.update(id, in)); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:status')")
    @PostMapping("/{id}/status")
    public AjaxResult setStatus(@PathVariable long id, @RequestParam String status)
    {
        service.setStatus(id, status);
        return AjaxResult.success();
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/{id}/delete")
    public AjaxResult delete(@PathVariable long id)
    {
        service.delete(id);
        return AjaxResult.success();
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/sort")
    public AjaxResult updateSort(@RequestBody java.util.List<SkuService.SortEntry> entries)
    {
        service.updateSort(entries);
        return AjaxResult.success();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public AjaxResult invalidInput(IllegalArgumentException e) { return AjaxResult.error(400, e.getMessage()); }

    @ExceptionHandler(AccessDeniedException.class)
    public AjaxResult denied(AccessDeniedException e) { return AjaxResult.error(403, e.getMessage()); }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public AjaxResult badBody(HttpMessageNotReadableException e) { return AjaxResult.error(400, "请求体格式无效"); }
}
