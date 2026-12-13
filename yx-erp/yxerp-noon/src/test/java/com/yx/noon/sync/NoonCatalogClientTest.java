package com.yx.noon.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NoonCatalogClientTest
{
    private final ObjectMapper json = new ObjectMapper();
    @Test void mapsNoonVersionedImagesAndRejectsUnknownPaths() throws Exception
    {
        var nsku = NoonCatalogClient.parse(json.readTree("{\"partner_sku\":\"A\",\"catalog_sku\":\"N51243413A\",\"content\":{\"image\":\"v1633599602/N51243413A_1.jpg\"}}"));
        assertEquals("https://f.nooncdn.com/p/v1633599602/N51243413A_1.jpg", nsku.imageUrl());
        var unknown = NoonCatalogClient.parse(json.readTree("{\"partner_sku\":\"A\",\"content\":{\"image\":\"v1/../../other.jpg\"}}"));
        assertNull(unknown.imageUrl());
    }
    @Test void preservesSitePriceAndUnknownStatus() throws Exception
    {
        var row = NoonCatalogClient.parse(json.readTree("{\"partner_sku\":\"A\",\"price\":25.99,\"currency\":\"SAR\",\"seller_status\":null,\"live_status\":false}"));
        assertEquals("25.99", row.priceAmount());
        assertEquals("SAR", row.currency());
        assertNull(row.isActive());
        assertEquals(Boolean.FALSE, row.liveStatus());
    }
    @Test void readsEveryPageAndMapsItems() throws Exception
    {
        NoonApiClient api = mock(NoonApiClient.class);
        NoonSellerLabClient seller = mock(NoonSellerLabClient.class);
        when(seller.get(anyString(), eq("AE"))).thenReturn(json.readTree("{\"noon_stores\":[{\"country_code\":\"AE\",\"status_code\":\"ACTIVE\",\"noon_store_code\":\"STORE-AE\"}]}"));
        StringBuilder hits = new StringBuilder();
        for (int i=0;i<20;i++) { if (i>0) hits.append(','); hits.append("{\"partner_sku\":\"SKU-").append(i).append("\",\"catalog_sku\":\"N-1\",\"content\":{\"brand\":\"Generic\"},\"live_status\":true}"); }
        when(seller.post(anyString(), eq("AE"), anyString())).thenReturn(
                json.readTree("{\"data\":{\"total\":21,\"hits\":["+hits+"]}}"),
                json.readTree("{\"data\":{\"total\":21,\"hits\":[{\"partner_sku\":\"SKU-20\",\"catalog_sku\":\"N-20\",\"live_status\":null}]}}"));
        List<NoonOfferInfo> result = new NoonCatalogClient(api, seller).listCatalog("AE");
        assertEquals(21,result.size()); assertEquals("N-20",result.get(20).noonSku()); assertNull(result.get(20).liveStatus());
        verify(seller,times(2)).post(anyString(),eq("AE"),anyString());
    }
    @Test void rejectsUnstableOrDuplicatePages() throws Exception
    {
        NoonApiClient api=mock(NoonApiClient.class); NoonSellerLabClient seller=mock(NoonSellerLabClient.class);
        when(seller.get(anyString(),anyString())).thenReturn(json.readTree("{\"noon_stores\":[{\"country_code\":\"AE\",\"status_code\":\"ACTIVE\",\"noon_store_code\":\"A\"}]}"));
        when(seller.post(anyString(),anyString(),anyString())).thenReturn(json.readTree("{\"data\":{\"total\":2,\"hits\":[{\"partner_sku\":\"A\"}]}}"),json.readTree("{\"data\":{\"total\":2,\"hits\":[{\"partner_sku\":\"A\"}]}}"));
        assertThrows(IllegalStateException.class,()->new NoonCatalogClient(api,seller).listCatalog("AE"));
    }
}
