package com.yx.noon.sync;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NoonSessionRetryTest
{
    @Test
    void retriesOnlyOnceWithFreshCookieAndOriginalPayload() throws Exception
    {
        var api = mock(NoonApiClient.class);
        when(api.sessionCookie()).thenReturn("sid=old", "sid=new");
        when(api.projectCode()).thenReturn("PRJ1");
        doCallRealMethod().when(api).require2xxPublic(anyInt(), anyString());
        var client = new NoonSellerLabClient(api, new NoonRequestThrottle(0, 0));
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new CopyOnWriteArrayList<String>();
        server.createContext("/", exchange -> {
            calls.add(exchange.getRequestHeaders().getFirst("Cookie") + ":" +
                    new String(exchange.getRequestBody().readAllBytes()));
            exchange.sendResponseHeaders(calls.size() == 2 ? 200 : 401, 2);
            exchange.getResponseBody().write("{}".getBytes());
            exchange.close();
        });
        server.start();
        try
        {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            assertTrue(client.post(url, "AE", "[1]").isObject());
            assertEquals(java.util.List.of("sid=old:[1]", "sid=new:[1]"), calls);
            verify(api).refreshAfterUnauthorized("sid=old");
            assertThrows(IllegalStateException.class, () -> client.post(url, "SA", "[2]"));
            assertEquals(4, calls.size());
        }
        finally { server.stop(0); }
    }
}
