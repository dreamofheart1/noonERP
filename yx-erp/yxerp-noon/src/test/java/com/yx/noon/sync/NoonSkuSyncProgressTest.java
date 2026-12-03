package com.yx.noon.sync;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.function.BiConsumer;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NoonSkuSyncProgressTest
{
    @Test void reportsReadAndSavingAndCompletion()
    {
        NoonCatalogClient client=mock(NoonCatalogClient.class);
        NoonSkuSyncWriter writer=mock(NoonSkuSyncWriter.class);
        NoonSkuSyncService service=new NoonSkuSyncService(client,writer);
        NoonOfferInfo offer=new NoonOfferInfo("P1","N1",null,null,null,null,true,true,null,null,null,null);
        when(client.listCatalog(eq("AE"),any())).thenAnswer(call -> {
            assertEquals("CONNECTING",service.progress().phase());
            BiConsumer<Integer,Integer> callback=call.getArgument(1);
            callback.accept(1,1); assertEquals(1,service.progress().read());
            assertEquals("READING",service.progress().phase()); return List.of(offer);
        });
        when(writer.persist(eq("AE"),anyList())).thenAnswer(call -> {
            assertEquals("SAVING",service.progress().phase());
            return new NoonSkuSyncWriter.Counters();
        });
        service.sync("AE");
        assertEquals("DONE",service.progress().phase()); assertFalse(service.progress().running());
    }
    @Test void reportsFailure()
    {
        NoonCatalogClient client=mock(NoonCatalogClient.class);
        NoonSkuSyncService service=new NoonSkuSyncService(client,mock(NoonSkuSyncWriter.class));
        when(client.listCatalog(eq("AE"),any())).thenThrow(new IllegalStateException("offline"));
        assertThrows(IllegalStateException.class,()->service.sync("AE"));
        assertEquals("FAILED",service.progress().phase()); assertFalse(service.progress().running());
    }
}
