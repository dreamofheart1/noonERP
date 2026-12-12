package com.yx.web.controller.noon;

import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.sync.NoonOpeningService;
import com.yx.noon.sync.FbnWarehouseBindingService;
import com.yx.noon.sync.NoonSalesLinkService;
import com.yx.noon.sync.NoonSalesRefreshService;
import com.yx.noon.sync.NoonSellerLabClient;
import com.yx.noon.sync.NoonSellerLabSyncResult;
import com.yx.noon.sync.NoonSellerLabSyncService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.yx.common.core.domain.AjaxResult;

/**
 * Seller Lab 只读查询接入入口（FBN 库存 / Sales；ASN 暂缓）。
 * 平台为非公开内部接口、单进程限速；未同步或失败不等于 0，不覆盖 ERP 账目。
 */
@RestController
@RequestMapping("/noon/sellerlab")
public class NoonSellerLabController
{
    private final NoonSellerLabSyncService service;
    private final NoonSalesLinkService salesLinkService;
    private final NoonSalesRefreshService salesRefreshService;
    private final NoonOpeningService openingService;
    private final SiteAuthGuard guard;
    private final FbnWarehouseBindingService warehouseBinding;

    public NoonSellerLabController(NoonSellerLabSyncService service, SiteAuthGuard guard,
                                   NoonSalesLinkService salesLinkService, NoonOpeningService openingService,
                                   FbnWarehouseBindingService warehouseBinding, NoonSalesRefreshService salesRefreshService)
    {
        this.service = service;
        this.guard = guard;
        this.salesLinkService = salesLinkService;
        this.salesRefreshService = salesRefreshService;
        this.openingService = openingService;
        this.warehouseBinding = warehouseBinding;
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/fbn-inventory/sync")
    public AjaxResult syncFbn(@RequestParam(defaultValue = "AE") String siteCode)
    {
        guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        return AjaxResult.success(service.syncFbnInventory(siteCode));
    }

    private com.yx.noon.sync.NoonSalesSyncTaskService salesSyncTask;
    @org.springframework.beans.factory.annotation.Autowired
    public void setSalesSyncTask(com.yx.noon.sync.NoonSalesSyncTaskService task) { this.salesSyncTask=task; }
    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/sales/start")
    public AjaxResult startSales(@RequestParam String siteCode,@RequestParam String fromDate,@RequestParam String toDate,@RequestParam(defaultValue="5") int maxPages) {
        return AjaxResult.success(salesSyncTask.start(siteCode,fromDate,toDate,maxPages));
    }
    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @GetMapping("/sales/progress")
    public AjaxResult salesProgress(@RequestParam String siteCode) { return AjaxResult.success(salesSyncTask.progress(siteCode)); }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/sales/sync")
    public AjaxResult syncSales(@RequestParam(defaultValue = "AE") String siteCode,
                                @RequestParam String fromDate, @RequestParam String toDate,
                                @RequestParam(defaultValue = "5") int maxPages)
    {
        guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        var result=salesSyncTask.runScheduled(siteCode,fromDate,toDate,maxPages);
        return AjaxResult.success(java.util.Map.of("siteCode",siteCode,"kind","SALES","platformRows",result.platformRows(),"writtenRows",result.writtenRows(),"truncated",result.truncated(),"postedRows",result.postedRows(),"reviewRows",result.reviewRows()));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/asn/sync")
    public AjaxResult syncAsn(@RequestParam(defaultValue = "AE") String siteCode,
                              @RequestParam(defaultValue = "20") int maxPages)
    {
        guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        return AjaxResult.success(service.syncAsn(siteCode, Math.min(Math.max(maxPages, 1), 100)));
    }

    @PreAuthorize("@ss.hasPermi('noon:inventory:asn:list')")
    @GetMapping("/asn/list")
    public AjaxResult listAsn(@RequestParam(defaultValue = "AE") String siteCode,
                              @RequestParam(defaultValue = "0") int offset,
                              @RequestParam(defaultValue = "50") int limit,
                              @RequestParam(required = false) String status)
    {
        return AjaxResult.success(service.listAsn(siteCode, offset, Math.min(Math.max(limit, 1), 200), status));
    }

    @PreAuthorize("@ss.hasPermi('noon:inventory:asn:list')")
    @GetMapping("/asn/statuses")
    public AjaxResult listAsnStatuses(@RequestParam(defaultValue = "AE") String siteCode) { return AjaxResult.success(service.listAsnStatuses(siteCode)); }

    /** 库存简单数量对比：官方快照 vs ERP 四态台账；口径/映射不一致明确标注，不认定丢货。 */
    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/fbn-inventory/compare")
    public AjaxResult compare(@RequestParam(defaultValue = "AE") String siteCode,
                              @RequestParam(required = false) Long runId,
                              @RequestParam(defaultValue = "0") int offset,
                              @RequestParam(defaultValue = "50") int limit)
    {
        return AjaxResult.success(service.compare(siteCode, runId, offset, Math.min(Math.max(limit, 1), 200)));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/fbn-inventory/runs")
    public AjaxResult fbnRuns(@RequestParam(defaultValue="AE") String siteCode, @RequestParam(defaultValue="0") int offset, @RequestParam(defaultValue="20") int limit) {
        return AjaxResult.success(service.fbnRuns(siteCode,offset,Math.min(Math.max(limit,1),200)));
    }
    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/fbn-inventory/run-items")
    public AjaxResult fbnRunItems(@RequestParam String siteCode, @RequestParam long runId, @RequestParam(defaultValue="0") int offset, @RequestParam(defaultValue="20") int limit) {
        return AjaxResult.success(service.fbnRunItems(siteCode,runId,offset,Math.min(Math.max(limit,1),200)));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/fbn-inventory/system-only")
    public AjaxResult systemOnlyInventory(@RequestParam(defaultValue = "AE") String siteCode, @RequestParam(required = false) Long runId)
    {
        return AjaxResult.success(service.systemOnlyInventory(siteCode,runId));
    }

    @PreAuthorize("@ss.hasPermi('noon:sales:order:list')")
    @GetMapping("/sales/list")
    public AjaxResult listSales(@RequestParam(defaultValue = "AE") String siteCode,
                                @RequestParam(defaultValue = "0") int offset,
                                @RequestParam(defaultValue = "50") int limit,
                                @RequestParam(required = false) String fromDate,
                                @RequestParam(required = false) String toDate,
                                @RequestParam(required = false) String partnerSku,
                                @RequestParam(required = false) String status)
    {
        return AjaxResult.success(service.listSales(siteCode, offset, Math.min(Math.max(limit, 1), 200), fromDate, toDate, partnerSku, status));
    }

    @PreAuthorize("@ss.hasPermi('noon:sales:order:list')")
    @GetMapping("/sales/statuses")
    public AjaxResult salesStatuses(@RequestParam String siteCode) {
        return AjaxResult.success(service.listSalesStatuses(siteCode));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:warehouse:list')")
    @GetMapping("/fbn-warehouse/candidates")
    public AjaxResult fbnWarehouseCandidates(@RequestParam String siteCode)
    {
        return AjaxResult.success(warehouseBinding.candidates(siteCode));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:warehouse:save')")
    @PostMapping("/fbn-warehouse/bind")
    public AjaxResult bindFbnWarehouse(@RequestParam String siteCode, @RequestParam long warehouseId)
    {
        String operator = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getName();
        warehouseBinding.bind(siteCode, warehouseId, operator);
        return AjaxResult.success();
    }

    // ===== 期初建议/确认：generate 只读；confirm 才建账，需显式确认人和真实成本 =====
    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/opening/proposal")
    public AjaxResult openingProposal(@RequestParam(defaultValue = "AE") String siteCode,
                                      @RequestParam String proposalNo,
                                      @RequestParam(required = false) String asOfDate,
                                      @RequestParam(required = false) String partnerSku)
    {
        guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        return AjaxResult.success(openingService.generate(siteCode, proposalNo, asOfDate, partnerSku));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/opening/unfinished-orders")
    public AjaxResult unfinishedOpeningOrders(@RequestParam(defaultValue = "AE") String siteCode,
                                              @RequestParam String asOfDate)
    {
        return AjaxResult.success(openingService.unfinishedOrders(siteCode, asOfDate));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/opening/confirm-line")
    public AjaxResult confirmOpeningLine(@RequestParam String siteCode, @RequestParam String proposalNo,
                                         @RequestParam String partnerSku,
                                         @RequestParam(required = false) Integer expectedCurrentSaleable,
                                         @RequestParam(required = false) Integer expectedCurrentNonSaleable,
                                         @RequestParam int targetSaleable, @RequestParam int targetNonSaleable,
                                         @RequestParam(required = false) java.math.BigDecimal unitCostCny)
    {
        String operator = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getName();
        return AjaxResult.success(openingService.confirmLine(siteCode, proposalNo, partnerSku, operator,
                expectedCurrentSaleable, expectedCurrentNonSaleable, targetSaleable, targetNonSaleable, unitCostCny));
    }

    public record OpeningBatchInput(String siteCode, String proposalNo, java.util.List<com.yx.noon.sync.OpeningConfirmItem> items) {}
    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/opening/confirm-lines")
    public AjaxResult confirmOpeningLines(@org.springframework.web.bind.annotation.RequestBody OpeningBatchInput input) {
        String operator=org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getName();
        return AjaxResult.success(openingService.confirmLines(input.siteCode(),input.proposalNo(),operator,input.items()));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/opening/confirm")
    public AjaxResult openingConfirm(@RequestParam(defaultValue = "AE") String siteCode,
                                     @RequestParam String proposalNo,
                                     @RequestParam java.math.BigDecimal unitCost)
    {
        guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        throw new IllegalArgumentException("旧版批量确认已停用，请在期初清单逐商品核对数量和真实成本");
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/sales-link/refresh")
    public AjaxResult refreshSalesLink(@RequestParam(defaultValue = "AE") String siteCode)
    {
        guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        return AjaxResult.success(salesRefreshService.refresh(siteCode));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:save')")
    @PostMapping("/return-evidence")
    public AjaxResult registerReturn(@RequestParam(defaultValue = "AE") String siteCode,
                                     @RequestParam(required = false) String itemNr,
                                     @RequestParam String sourceReturnNo,
                                     @RequestParam(defaultValue = "false") boolean verifiedRestockSaleable,
                                     @RequestParam(required = false) String evidenceNote)
    {
        guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        return AjaxResult.success(salesLinkService.registerReturn(siteCode, itemNr, sourceReturnNo,
                verifiedRestockSaleable, evidenceNote));
    }

    @PreAuthorize("@ss.hasPermi('noon:masterdata:sku:list')")
    @GetMapping("/return-evidence/list")
    public AjaxResult listReturnEvidence(@RequestParam(defaultValue = "AE") String siteCode)
    {
        guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        return AjaxResult.success(jdbcReturnEvidence(siteCode));
    }

    private Object jdbcReturnEvidence(String siteCode)
    {
        return service.listReturnEvidence(siteCode);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public AjaxResult invalid(IllegalArgumentException e) { return AjaxResult.error(400, e.getMessage()); }

    @ExceptionHandler(AccessDeniedException.class)
    public AjaxResult denied(AccessDeniedException e) { return AjaxResult.error(403, e.getMessage()); }
}
