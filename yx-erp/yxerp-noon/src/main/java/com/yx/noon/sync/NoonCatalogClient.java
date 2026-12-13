package com.yx.noon.sync;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

/** Seller Lab 的只读商品目录；每次查询均经过共享限速器。 */
@Component
public class NoonCatalogClient
{
    private static final String BASE = "https://noon-catalog.noon.partners/_vs/mp/";
    private static final String STORES = BASE + "mp-noon-merchant-api/noon-store/list";
    private static final String OFFERS = BASE + "mp-noon-catalog-api-rocket/offer/list/noon";
    private final NoonApiClient api;
    private final NoonSellerLabClient sellerLab;
    private final ObjectMapper json = new ObjectMapper();

    public NoonCatalogClient(NoonApiClient api, NoonSellerLabClient sellerLab)
    {
        this.api = api;
        this.sellerLab = sellerLab;
    }

    public List<NoonOfferInfo> listCatalog(String site)
    {
        return listCatalog(site, (count, total) -> {});
    }

    public List<NoonOfferInfo> listCatalog(String site, java.util.function.BiConsumer<Integer, Integer> progress)
    {
        NoonSellerLabClient.requireSite(site);
        api.ensureLoggedIn();
        JsonNode stores = sellerLab.get(STORES, site).path("noon_stores");
        if (!stores.isArray()) throw new IllegalStateException("Noon 店铺列表格式异常，未同步");
        List<String> codes = new ArrayList<>();
        for (JsonNode store : stores)
            if (site.equalsIgnoreCase(store.path("country_code").asText())
                    && "ACTIVE".equalsIgnoreCase(store.path("status_code").asText())
                    && !store.path("noon_store_code").asText().isBlank())
                codes.add(store.path("noon_store_code").asText());
        if (codes.size() != 1) throw new IllegalStateException("站点对应的 Noon 店铺不是唯一的，请先确认店铺绑定");
        List<NoonOfferInfo> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Integer expected = null;
        final int pageSize = 20;
        for (int page = 1; page <= 10000; page++)
        {
            ObjectNode request = json.createObjectNode();
            request.put("page", page); request.put("per_page", pageSize); request.set("filters", json.createObjectNode());
            request.put("noon_store_code", codes.get(0)); request.put("sort", ""); request.put("direction", "");
            JsonNode data = sellerLab.post(OFFERS, site, request.toString()).path("data");
            JsonNode hits = data.path("hits"), totalNode = data.path("total");
            if (!hits.isArray() || !totalNode.isIntegralNumber() || !totalNode.canConvertToInt() || totalNode.intValue() < 0)
                throw new IllegalStateException("Noon 商品目录返回格式异常，未同步");
            int total = totalNode.intValue();
            if (expected == null) expected = total;
            else if (expected != total) throw new IllegalStateException("商品目录同步时总数变化，请重试");
            if (hits.isEmpty() && result.size() < total) throw new IllegalStateException("商品目录分页不完整，请重试");
            for (JsonNode item : hits)
            {
                NoonOfferInfo offer = parse(item);
                if (!seen.add(offer.partnerSku())) throw new IllegalStateException("商品目录分页出现重复编码，请重试");
                result.add(offer);
            }
            progress.accept(result.size(), total);
            if (result.size() == total) return result;
            if (result.size() > total) throw new IllegalStateException("商品目录分页数量异常，请重试");
        }
        throw new IllegalStateException("商品目录页数超出限制，未同步");
    }

    static NoonOfferInfo parse(JsonNode item)
    {
        String partner = text(item, "partner_sku");
        if (partner == null) throw new IllegalStateException("商品目录缺少 Partner SKU，未同步");
        JsonNode content = item.path("content"), barcodes = item.path("partner_barcodes");
        String barcode = barcodes.isArray() && !barcodes.isEmpty() ? barcodes.get(0).asText(null) : null;
        String image = text(content, "image");
        if (image != null && (image.startsWith("pzsku/")
                || image.matches("v[0-9]+/[A-Za-z0-9_-]+\\.(?i:jpg|jpeg|png|webp)")))
            image = "https://f.nooncdn.com/p/" + image;
        else if (image != null && !image.startsWith("https://")) image = null;
        JsonNode live = item.path("live_status");
        Boolean liveStatus = live.isBoolean() ? live.booleanValue() : null;
        JsonNode issues = item.path("offer_issues");
        return new NoonOfferInfo(partner, text(item, "catalog_sku"), barcode, text(content, "title"), text(content, "brand"),
                text(item, "offer_code"), item.path("seller_status").isBoolean() ? item.path("seller_status").booleanValue() : null, liveStatus,
                issues.isArray() ? issues.toString() : null, price(item.path("price")), text(item, "currency"), image);
    }

    private static String price(JsonNode value)
    {
        if (value.isNull() || value.isMissingNode()) return null;
        if (!value.isNumber() && !value.isTextual()) throw new IllegalStateException("Noon 价格格式异常");
        String raw = value.asText().trim();
        if (raw.isEmpty()) return null;
        try { return new java.math.BigDecimal(raw).toPlainString(); }
        catch (NumberFormatException e) { throw new IllegalStateException("Noon 价格格式异常", e); }
    }

    private static String text(JsonNode node, String key)
    {
        JsonNode value = node.path(key);
        return value.isTextual() && !value.asText().isBlank() ? value.asText().trim() : null;
    }
}
