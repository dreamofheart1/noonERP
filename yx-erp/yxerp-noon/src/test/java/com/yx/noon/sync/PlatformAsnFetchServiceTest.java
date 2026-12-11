package com.yx.noon.sync;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PlatformAsnFetchServiceTest {
 @Test void fetchingBoundReadyAsnOnlyReadsDetails() {
  var links=mock(PlatformAsnLinkService.class);
  var detail=Map.<String,Object>of("binding",Map.of("asn_id",7),"receiptReview",Map.of("status","READY"));
  when(links.fetch("AE","N1")).thenReturn(detail);
  assertSame(detail,new PlatformAsnFetchService(links).fetch("AE","N1"));
  verify(links).fetch("AE","N1");verifyNoMoreInteractions(links);
 }
}
