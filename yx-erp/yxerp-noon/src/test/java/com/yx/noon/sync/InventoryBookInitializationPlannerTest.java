package com.yx.noon.sync;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
class InventoryBookInitializationPlannerTest {
 @Test void combinesSelectedSnapshotWithSubsequentEventsAndReportsIssues() {
  var openings=mock(InventoryBookOpeningLoader.class); var asns=mock(InventoryBookAsnSource.class); var sales=mock(InventoryBookSalesSource.class);
  var start=Instant.parse("2026-01-01T00:00:00Z");var end=start.plusSeconds(100);
  when(openings.load("AE",7)).thenReturn(new InventoryBookOpeningLoader.Opening(start,Map.of("S",10)));
  var before=new InventoryBookReplay.Event("SALE","1","S",-1,start);var after=new InventoryBookReplay.Event("ASN","1","S",3,start.plusSeconds(1));
  when(asns.load("AE")).thenReturn(new InventoryBookAsnSource.Receipts(List.of(after,after),List.of()));
  when(sales.load("AE")).thenReturn(new InventoryBookSalesSource.Sales(List.of(before),List.of(new InventoryBookSalesSource.Issue("2","待核"))));
  var plan=new InventoryBookInitializationPlanner(openings,asns,sales,mock(org.springframework.jdbc.core.JdbcTemplate.class)).plan("AE","SNAPSHOT",7L,end);
  assertEquals(List.of(after),plan.events());
  assertEquals(13,plan.quantities().get("S"));assertEquals(1,plan.issues().size());
 }
 @Test void flagsNegativeStock() {
  var asns=mock(InventoryBookAsnSource.class);var sales=mock(InventoryBookSalesSource.class);
  var time=Instant.parse("2026-01-01T00:00:00Z");
  when(asns.load("AE",true)).thenReturn(new InventoryBookAsnSource.Receipts(List.of(),List.of()));
  when(sales.load("AE")).thenReturn(new InventoryBookSalesSource.Sales(List.of(new InventoryBookReplay.Event("SALE","1","S",-1,time)),List.of()));
  var plan=new InventoryBookInitializationPlanner(mock(InventoryBookOpeningLoader.class),asns,sales,mock(org.springframework.jdbc.core.JdbcTemplate.class)).plan("AE","ZERO",null,time);
  assertEquals(-1,plan.quantities().get("S"));assertEquals(1,plan.issues().size());
 }
}
