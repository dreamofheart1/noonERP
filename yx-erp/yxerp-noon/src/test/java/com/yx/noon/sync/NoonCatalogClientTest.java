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
