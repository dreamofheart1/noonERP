package com.yx.noon.sync;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yx.framework.security.site.SiteAuthGuard;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AsnInventoryConfirmation {
    public record Line(String partnerSku, String sku, int declared, int received, int confirmed) {}
    public record Request(String siteCode, String platformAsnNr, String evidence, List<Line> lines, Boolean bulk) {}
    public record Detail(String evidence, boolean confirmed, List<Line> lines) {}
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    private final ObjectMapper json = new ObjectMapper();

    public AsnInventoryConfirmation(JdbcTemplate jdbc, SiteAuthGuard guard) {
        this.jdbc = jdbc;
        this.guard = guard;
    }

    @Transactional
    public Detail detail(String site, String nr) throws JsonProcessingException {
        return read(find(site, nr, false));
    }

    @Transactional(rollbackFor = Exception.class)
    public void confirm(Request request) throws JsonProcessingException {
        if (request == null || request.lines() == null) throw new IllegalArgumentException("确认内容不能为空");
        var row = find(request.siteCode(), request.platformAsnNr(), true);
        Detail detail = read(row);
        if (detail.confirmed()) throw new IllegalArgumentException("该 ASN 已确认");
        if (!detail.evidence().equals(request.evidence()) || detail.lines().size() != request.lines().size())
            throw new IllegalArgumentException("平台明细已变化，请重新打开确认");
        boolean bulk = Boolean.TRUE.equals(request.bulk());
        if (bulk && (row.get("expected_qty") == null
                || !row.get("expected_qty").equals(row.get("qty_received"))))
            throw new IllegalArgumentException("整单预期数量和已收数量不一致，请单独确认");
        var confirmed = new ArrayList<Line>();
        for (int i = 0; i < detail.lines().size(); i++) {
            Line expected = detail.lines().get(i), submitted = request.lines().get(i);
            if (submitted == null || !expected.partnerSku().equals(submitted.partnerSku())
                    || !expected.sku().equals(submitted.sku()) || submitted.confirmed() < 0
                    || submitted.confirmed() > expected.received()
                    || (bulk && (expected.declared() != expected.received()
                        || submitted.confirmed() != expected.received())))
                throw new IllegalArgumentException("确认数量须介于零和平台正常实收之间");
            confirmed.add(new Line(expected.partnerSku(), expected.sku(), expected.declared(), expected.received(), submitted.confirmed()));
        }
        jdbc.update("INSERT INTO noon_asn_inventory_confirmation(platform_asn_id,receipt_snapshot,confirmed_rows,confirmed_by) VALUES (?,?,?,?)",
                row.get("id"), row.get("items_json").toString(), json.writeValueAsString(confirmed), guard.requireCurrentUserId());
    }

    private Map<String,Object> find(String site, String nr, boolean lock) {
        guard.requireSite(NoonSellerLabClient.requireSite(site));
        var rows = jdbc.queryForList("""
                SELECT p.id,p.status,p.expected_qty,p.qty_received,p.items_json,c.confirmed_rows FROM noon_asn_platform p
                LEFT JOIN noon_asn_inventory_confirmation c ON c.platform_asn_id=p.id
                WHERE p.site_code=? AND p.platform_asn_nr=?
                """ + (lock ? " FOR UPDATE" : ""), site, nr);
        if (rows.size() != 1) throw new IllegalArgumentException("平台 ASN 不存在");
        return rows.get(0);
    }

    private Detail read(Map<String,Object> row) throws JsonProcessingException {
        if (row.get("confirmed_rows") != null)
            return new Detail(null, true, json.readValue(row.get("confirmed_rows").toString(), new TypeReference<>() {}));
        if (!"ASN_STATUS_INBOUNDED".equals(row.get("status"))) throw new IllegalArgumentException("仅已入仓 ASN 可以确认");
        String raw = Objects.toString(row.get("items_json"), "{}");
        var doc = json.readTree(raw);
        if (!doc.path("declaredSinglePage").asBoolean()) throw new IllegalArgumentException("请先获取完整申报和实收明细");
        var lines = AsnGrnClassifier.classifyForInventoryBook(doc.get("declared"), doc.get("received")).stream()
                .map(item -> new Line(item.partnerSku(), item.sku(), item.declared(), item.received(), item.received())).toList();
        return new Detail(AsnReceiptReviewService.sha256(raw), false, lines);
    }
}
