package com.yx.noon.sync;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yx.framework.security.site.SiteAuthGuard;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NoonRtvConfirmationService {
    public record Line(String partnerSku, int quantity) {}
    public record Request(String siteCode, String shipmentNr, String occurredAt, List<Line> lines) {}
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    private final ObjectMapper json = new ObjectMapper();

    public NoonRtvConfirmationService(JdbcTemplate jdbc, SiteAuthGuard guard) {
        this.jdbc = jdbc;
        this.guard = guard;
    }

    @Transactional(rollbackFor = Exception.class)
    public void confirm(Request request) throws JsonProcessingException {
        String site = guard.requireSite(NoonSellerLabClient.requireSite(request.siteCode()));
        if (request.shipmentNr() == null
                || request.lines() == null || request.lines().isEmpty())
            throw new IllegalArgumentException("请选择有运输明细的退仓单");
        var rows = jdbc.queryForList("SELECT request_nr,request_status,lines_json FROM noon_rtv_shipment WHERE site_code=? AND shipment_nr=? FOR UPDATE", site, request.shipmentNr());
        if (rows.size() != 1) throw new IllegalArgumentException("退仓单不存在");
        if (!"closed".equalsIgnoreCase(Objects.toString(rows.get(0).get("request_status"), "")))
            throw new IllegalArgumentException("只有已关闭的退仓申请可以确认");
        String requestNr = rows.get(0).get("request_nr").toString();
        jdbc.queryForList("SELECT id FROM noon_rtv_shipment WHERE site_code=? AND request_nr=? FOR UPDATE", Long.class, site, requestNr);
        boolean requestLevel = request.shipmentNr().startsWith("REQUEST:");
        var existing = jdbc.queryForList("""
                SELECT id FROM noon_rtv_confirmation WHERE site_code=? AND request_nr=?
                  AND shipment_nr<>? AND (shipment_nr LIKE 'REQUEST:%' OR ?=1)
                """, Long.class, site, requestNr, request.shipmentNr(), requestLevel ? 1 : 0);
        if (!existing.isEmpty()) throw new IllegalArgumentException("该申请已有其他确认记录，请避免重复确认");
        var amounts = new HashMap<String,Integer>();
        for (var line : json.readTree(rows.get(0).get("lines_json").toString())) {
            String sku = line.path("partnerSku").asText("");
            var limit = line.path(requestLevel ? "requested" : "quantity");
            if (sku.isBlank() || !limit.isIntegralNumber() || !limit.canConvertToInt() || limit.asInt() < 0)
                throw new IllegalArgumentException("商品或数量不完整");
            amounts.merge(sku, limit.asInt(), Math::addExact);
        }
        Set<String> seen = new HashSet<>();
        for (var line : request.lines()) {
            if (line == null || !seen.add(line.partnerSku()) || line.quantity() < 0
                    || !amounts.containsKey(line.partnerSku()) || line.quantity() > amounts.get(line.partnerSku()))
                throw new IllegalArgumentException("确认数量须在可确认数量范围内");
        }
        if (!seen.equals(amounts.keySet())) throw new IllegalArgumentException("请确认所有商品");
        LocalDateTime occurred;
        try { occurred = LocalDateTime.parse(request.occurredAt()); }
        catch (Exception e) { throw new IllegalArgumentException("请填写实际出仓时间（北京时间）"); }
        int changed = jdbc.update("UPDATE noon_rtv_confirmation SET confirmed_lines=?,occurred_at=?,confirmed_by=?,confirmed_at=CURRENT_TIMESTAMP WHERE site_code=? AND shipment_nr=?",
                json.writeValueAsString(request.lines()), occurred, guard.requireCurrentUserId(), site, request.shipmentNr());
        if (changed == 0) jdbc.update("INSERT INTO noon_rtv_confirmation(site_code,shipment_nr,request_nr,confirmed_lines,occurred_at,confirmed_by) VALUES(?,?,?,?,?,?)",
                site, request.shipmentNr(), rows.get(0).get("request_nr"), json.writeValueAsString(request.lines()), occurred, guard.requireCurrentUserId());
    }

    public List<InventoryBookReplay.Event> events(String site) throws JsonProcessingException {
        List<InventoryBookReplay.Event> result = new ArrayList<>();
        for (var row : jdbc.queryForList("SELECT shipment_nr,confirmed_lines,occurred_at FROM noon_rtv_confirmation WHERE site_code=?", site)) {
            var lines = json.readValue(row.get("confirmed_lines").toString(), new TypeReference<List<Line>>() {});
            Object rawTime = row.get("occurred_at");
            LocalDateTime local = rawTime instanceof java.sql.Timestamp timestamp
                    ? timestamp.toLocalDateTime() : (LocalDateTime) rawTime;
            Instant time = local.atZone(ZoneId.of("Asia/Shanghai")).toInstant();
            for (var line : lines) if (line.quantity() != 0)
                result.add(new InventoryBookReplay.Event("RTV", row.get("shipment_nr") + ":" + line.partnerSku(), line.partnerSku(), -line.quantity(), time));
        }
        return result;
    }
}
