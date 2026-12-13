package com.yx.web.controller.noon;

import com.yx.common.core.domain.AjaxResult;
import com.yx.framework.security.site.SiteAuthGuard;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 各站点 Offer，只返回已授权站点的数据。 */
@RestController
@RequestMapping("/noon/sync/site-offers")
public class NoonSiteOfferController {
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    public NoonSiteOfferController(JdbcTemplate jdbc, SiteAuthGuard guard) { this.jdbc = jdbc; this.guard = guard; }
    @PreAuthorize("@ss.hasPermi('noon:masterdata:partnerSku:list')")
    @GetMapping
    public AjaxResult list(@RequestParam(required=false) String siteCode,
                           @RequestParam(required=false) String sku,
                           @RequestParam(defaultValue="0") int offset,
                           @RequestParam(defaultValue="20") int limit) {
        if (offset < 0 || limit < 1 || limit > 200) throw new IllegalArgumentException("分页参数无效");
        List<String> sites = guard.allowedSiteCodes();
        if (siteCode != null && !siteCode.isBlank()) {
            String site = guard.requireSite(siteCode);
            sites = List.of(site);
        }
        if (sites.isEmpty()) return AjaxResult.success(java.util.Map.of("rows", List.of(), "total", 0));
        String marks = String.join(",", Collections.nCopies(sites.size(), "?"));
        StringBuilder where = new StringBuilder(" WHERE o.site_code IN (" + marks + ")");
        List<Object> args = new ArrayList<>(sites);
        if (sku != null && !sku.isBlank()) { where.append(" AND LOWER(o.partner_sku) LIKE ? ESCAPE '!'"); args.add("%" + sku.trim().toLowerCase(java.util.Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"); }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM noon_site_offer o" + where, Long.class, args.toArray());
        args.add(limit); args.add(offset);
        var rows = jdbc.queryForList("SELECT o.id,o.site_code,o.partner_sku,o.business_model,o.offer_code,o.price,o.currency,o.seller_status,o.live_status,o.synced_at,s.image_url,s.name_en "
            + "FROM noon_site_offer o LEFT JOIN md_sku s ON s.id=o.sku_id" + where + " ORDER BY o.partner_sku,o.site_code LIMIT ? OFFSET ?", args.toArray());
        return AjaxResult.success(java.util.Map.of("rows", rows, "total", total == null ? 0 : total));
    }
}
