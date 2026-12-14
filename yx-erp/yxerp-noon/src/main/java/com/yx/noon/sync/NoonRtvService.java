package com.yx.noon.sync;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.yx.framework.security.site.SiteAuthGuard;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 读取 Noon 退仓和销毁记录，供人工查询和对账。 */
@Service
public class NoonRtvService {
    private static final String ROOT = "https://fbn.noon.partners/_svc/sc-fbn/api/v1/";
    private final NoonApiClient api;
    private final NoonSellerLabClient client;
    private final SiteAuthGuard guard;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ObjectMapper json = new ObjectMapper();

    public NoonRtvService(NoonApiClient api, NoonSellerLabClient client, SiteAuthGuard guard,
            JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.api = api;
        this.client = client;
        this.guard = guard;
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    public record Shipment(String requestNr, String shipmentNr, String requestStatus, String requestType,
            String disposition, String shipmentStatus, String shippedAt, String lines) {}

    public List<Map<String,Object>> list(String siteCode) {
        String site = guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        var images = new HashMap<String, String>();
        for (var image : jdbc.queryForList("""
                SELECT p.partner_sku,COALESCE(NULLIF(p.image_url,''),s.image_url) AS image_url
                FROM md_partner_sku p LEFT JOIN md_sku s ON s.id=p.sku_id
                WHERE ? IN (p.site_code, CASE WHEN p.site_code='SHARED' THEN 'AE' END, CASE WHEN p.site_code='SHARED' THEN 'SA' END) AND p.business_model='noon'
                """, site)) {
            if (image.get("image_url") != null) images.put(image.get("partner_sku").toString(), image.get("image_url").toString());
        }
        var rows = jdbc.queryForList("""
                SELECT r.request_nr,r.shipment_nr,r.request_status,r.request_type,r.disposition,
                       r.shipment_status,r.shipped_at,r.lines_json,r.synced_at,
                       c.confirmed_lines,c.occurred_at
                FROM noon_rtv_shipment r LEFT JOIN noon_rtv_confirmation c
                  ON c.site_code=r.site_code AND c.shipment_nr=r.shipment_nr
                WHERE r.site_code=? ORDER BY r.id ASC
                """, site);
        for (var row : rows) {
            try {
                var lines = (ArrayNode) json.readTree(row.get("lines_json").toString());
                for (var line : lines) {
                    var item = (com.fasterxml.jackson.databind.node.ObjectNode) line;
                    if (!item.hasNonNull("imageUrl") || item.path("imageUrl").asText().isBlank())
                        item.put("imageUrl", images.getOrDefault(item.path("partnerSku").asText(), ""));
                }
                row.put("lines_json", lines.toString());
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("退仓商品明细格式异常", e);
            }
        }
        return rows;
    }

    public synchronized int sync(String siteCode) {
        String site = guard.requireSite(NoonSellerLabClient.requireSite(siteCode));
        api.ensureLoggedIn();
        List<Shipment> records = new ArrayList<>();
        int page = 1;
        Integer pages = null;
        Set<String> seen = new HashSet<>();
        do {
            JsonNode body = client.rtvPost(ROOT + "stock_return_request/", site,
                    "{\"pagination\":{\"page\":" + page + ",\"items_per_page\":20}}");
            var data = body.path("data");
            var pagination = body.path("pagination");
            if (!data.isArray() || !pagination.path("page").isInt() || !pagination.path("total_pages").isInt()
                    || pagination.path("page").asInt() != page)
                throw new IllegalStateException("退仓列表分页数据不完整");
            int total = pagination.path("total_pages").asInt();
            if (total < 0 || total > 500 || (pages != null && pages != total))
                throw new IllegalStateException("退仓列表页数异常，请重试");
            pages = total;
            for (var request : data) {
                String requestNr = required(request, "return_request_nr");
                var shipments = request.path("shipments");
                if (!shipments.isArray() && !shipments.isNull()) throw new IllegalStateException("退仓运输单信息缺失");
                if (shipments.isNull() || shipments.isEmpty()) {
                    records.add(new Shipment(requestNr, "REQUEST:" + requestNr, request.path("status_code").asText(""),
                            request.path("request_type").asText(""), disposition(request), "", "",
                            requestLines(site, requestNr)));
                }
                for (var shipment : shipments) {
                    String shipmentNr = required(shipment, "awb_nr");
                    if (!shipmentNr.matches("[A-Za-z0-9_-]{1,128}") || !seen.add(shipmentNr))
                        throw new IllegalStateException("退仓运输单编号无效或重复");
                    JsonNode detail = client.rtvGet(ROOT + "return_shipment/" + shipmentNr, site).path("data");
                    if (!shipmentNr.equals(detail.path("awb_nr").asText())
                            || !requestNr.equals(detail.path("return_request_nr").asText())
                            || !detail.path("lines").isArray())
                        throw new IllegalStateException("退仓运输单明细不完整");
                    ArrayNode lines = json.createArrayNode();
                    for (var line : detail.path("lines")) {
                        var item = lines.addObject();
                        item.put("partnerSku", required(line, "partner_sku"));
                        item.put("sku", line.path("sku").asText(""));
                        item.put("imageUrl", line.path("image_url").asText(""));
                        if (!line.path("qty").canConvertToInt() || line.path("qty").asInt() < 0)
                            throw new IllegalStateException("退仓数量无效");
                        item.put("quantity", line.path("qty").asInt());
                        item.put("condition", line.path("inventory_condition").asText(""));
                    }
                    records.add(new Shipment(requestNr, shipmentNr, request.path("status_code").asText(""),
                            request.path("request_type").asText(""), disposition(request),
                            detail.path("shipment_status").asText(""), detail.path("shipment_at").asText(""),
                            lines.toString()));
                }
            }
            page++;
        } while (page <= Math.max(1, pages));
        transactions.executeWithoutResult(status -> {
            jdbc.update("DELETE FROM noon_rtv_shipment WHERE site_code=?", site);
            for (var row : records) jdbc.update("""
                    INSERT INTO noon_rtv_shipment(site_code,request_nr,shipment_nr,request_status,request_type,
                      disposition,shipment_status,shipped_at,lines_json,synced_at)
                    VALUES(?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP(3))
                    ON DUPLICATE KEY UPDATE request_nr=VALUES(request_nr),request_status=VALUES(request_status),
                      request_type=VALUES(request_type),disposition=VALUES(disposition),shipment_status=VALUES(shipment_status),
                      shipped_at=VALUES(shipped_at),lines_json=VALUES(lines_json),synced_at=VALUES(synced_at)
                    """, site,row.requestNr(),row.shipmentNr(),row.requestStatus(),row.requestType(),row.disposition(),
                    row.shipmentStatus(),row.shippedAt(),row.lines());
        });
        return records.size();
    }

    private String requestLines(String site, String requestNr) {
        if (!requestNr.matches("[A-Za-z0-9_-]{1,128}"))
            throw new IllegalStateException("退仓申请编号无效");
        ArrayNode lines = json.createArrayNode();
        int page = 1;
        Integer pages = null;
        do {
            JsonNode detail = client.rtvGet(ROOT + "stock_return_request/" + requestNr + "?page=" + page, site).path("data");
            JsonNode pagination = detail.path("pagination");
            if (!requestNr.equals(detail.path("return_request_nr").asText()) || !detail.path("lines").isArray()
                    || !pagination.path("page").isIntegralNumber() || pagination.path("page").asInt() != page
                    || !pagination.path("total_pages").isIntegralNumber())
                throw new IllegalStateException("退仓申请明细不完整");
            int total = pagination.path("total_pages").asInt();
            if (total < 0 || total > 500 || (pages != null && pages != total))
                throw new IllegalStateException("退仓申请明细页数异常");
            pages = total;
            for (var line : detail.path("lines")) {
                JsonNode product = line.path("product_details");
                var item = lines.addObject();
                item.put("partnerSku", product.path("partner_sku").asText(""));
                item.put("sku", line.path("sku").asText(""));
                item.put("imageUrl", product.path("image").asText(""));
                item.put("source", "REQUEST");
                for (String field : List.of("qty", "shipped_qty", "cancelled_qty")) {
                    JsonNode quantity = line.path(field);
                    if (!quantity.isIntegralNumber() || !quantity.canConvertToInt() || quantity.asInt() < 0)
                        throw new IllegalStateException("退仓申请数量不完整");
                    item.put(field.equals("qty") ? "requested" : field.equals("shipped_qty") ? "processed" : "cancelled", quantity.asInt());
                }
                item.put("reason", line.path("reason").asText(""));
            }
            page++;
        } while (page <= Math.max(1, pages));
        return lines.toString();
    }

    private String disposition(JsonNode request) {
        try {
            String misc = request.path("request_misc").asText("");
            return misc.isBlank() ? "" : json.readTree(misc).path("request_type").asText("");
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("退仓处理方式格式异常", e);
        }
    }

    private static String required(JsonNode row, String key) {
        String value = row.path(key).asText("").trim();
        if (value.isEmpty()) throw new IllegalStateException("退仓记录缺少 " + key);
        return value;
    }
}
