package com.yx.noon.sync;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

import com.yx.common.core.domain.entity.SysUser;
import com.yx.common.core.domain.model.LoginUser;
import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.system.mapper.SysUserSiteMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Seller Lab 落库单测：FBN/Sales 幂等 upsert、状态更新、站点隔离、不以空当零。 */
class NoonSellerLabSyncServiceTest
{
    private AnnotationConfigApplicationContext context;
    private JdbcTemplate jdbc;
    private NoonSellerLabSyncService service;
    private NoonSellerLabClient client;

    @BeforeEach
    void setUp() throws Exception
    {
        context = new AnnotationConfigApplicationContext(TestConfig.class);
        jdbc = new JdbcTemplate(context.getBean(DataSource.class));
        jdbc.execute("create table sys_user (user_id bigint primary key, status char(1), del_flag char(1))");
        jdbc.update("insert into sys_user values (1,'0','0'), (2,'0','0')");
        String siteMigration = java.nio.file.Files.readString(java.nio.file.Path.of("../sql/noon_wp1_site_auth.sql"));
        for (String st : siteMigration.split(";"))
            if (!st.isBlank()) jdbc.execute(st.replaceAll("--.*", "").trim());
        jdbc.update("insert into sys_user_site(user_id,site_code,create_by,create_time) values "
                + "(1,'AE',1,current_timestamp(3)), (1,'SA',1,current_timestamp(3)), (2,'SA',1,current_timestamp(3))");
        jdbc.execute("create table md_partner_sku (id bigint auto_increment primary key, partner_sku varchar(128),"
                + "sku_id bigint, site_code varchar(16), business_model varchar(24), image_url varchar(512))");
        jdbc.execute("create table md_sku (id bigint auto_increment primary key, sku_code varchar(64), image_url varchar(512), name_en varchar(256), name_ar varchar(256))");
        jdbc.execute("create table md_warehouse (id bigint auto_increment primary key, warehouse_code varchar(64),"
                + "site_code varchar(16), warehouse_name varchar(256), is_fbn int default 0, status varchar(16) default 'ACTIVE')");
        jdbc.execute("create table noon_fbn_warehouse_binding(site_code varchar(8) primary key, warehouse_id bigint, created_by varchar(128))");
        jdbc.execute("create table noon_fbn_ledger_binding(site_code varchar(8) primary key, system_warehouse_id bigint, noon_warehouse_id bigint)");
        jdbc.execute("create table inv_stock_ledger (id bigint auto_increment primary key, sku_id bigint, warehouse_id bigint, site_code varchar(16),"
                + "qty_available int default 0, qty_unsellable int default 0, qty_in_transit int default 0)");
        jdbc.execute("create table md_site(id bigint primary key, site_code varchar(8))");
        jdbc.update("insert into md_site values (1,'AE'),(2,'SA')");
        jdbc.execute("create table noon_opening_proposal(site_code varchar(8), snapshot_at timestamp(3))");
        jdbc.execute("create table noon_fbn_sync_run(id bigint auto_increment primary key,site_code varchar(8), captured_at timestamp(3), db_started_at timestamp(3), row_count int, unique(site_code,captured_at))");
        jdbc.execute("create table noon_fbn_inventory_snapshot (id bigint auto_increment primary key, site_code varchar(8),"
                + "partner_sku varchar(128), sku varchar(128), warehouse_code varchar(128), saleable int, non_saleable int,"
                + "qty int, captured_at timestamp(3), source varchar(32), synced_at timestamp(3),"
                + "constraint uk_fbn_snap unique(site_code,partner_sku,warehouse_code,captured_at))");
        jdbc.execute("create table noon_sales_time_basis(site_code varchar(8),item_nr varchar(128),order_raw varchar(96),shipment_raw varchar(96),delivered_raw varchar(96),order_basis varchar(24),shipment_basis varchar(24),delivered_basis varchar(24),synced_at timestamp,primary key(site_code,item_nr))");
        jdbc.execute("create table noon_sales_item (id bigint auto_increment primary key, site_code varchar(8), item_nr varchar(128),"
                + "partner_sku varchar(128), sku varchar(128), status varchar(64), fulfillment_model varchar(64),"
                + "order_ts timestamp(3), shipment_ts timestamp(3), delivered_ts timestamp(3), price_amount decimal(18,4),"
                + "currency_code char(3), awb_nr varchar(128), source varchar(32), synced_at timestamp(3),"
                + "constraint uk_sales_item unique(site_code,item_nr))");
        jdbc.update("insert into md_sku(id,sku_code) values (1,'SKU-1')");
        jdbc.update("update md_sku set image_url='image.png',name_en='Speaker' where id=1");
        jdbc.update("insert into md_partner_sku(partner_sku,sku_id,site_code,business_model) values ('NM1',1,'AE','noon')");
        loginAs(1L);
        service = context.getBean(NoonSellerLabSyncService.class);
        client = context.getBean(NoonSellerLabClient.class);
    }

    @AfterEach
    void tearDown()
    {
        SecurityContextHolder.clearContext();
        if (context != null) context.close();
    }

    private static void loginAs(Long userId)
    {
        SysUser u = new SysUser(); u.setUserId(userId); u.setUserName("u" + userId);
        LoginUser lu = new LoginUser(userId, 100L, u, java.util.Set.of("*:*:*"));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(lu, null, List.of()));
    }

    @Test
    void siteWhitelistRejectsUnknownCode()
    {
        assertThrows(IllegalArgumentException.class, () -> client.requireSite("xx"));
        assertThrows(IllegalArgumentException.class, () -> client.requireSite(null));
        assertEquals("AE", client.requireSite("ae"));
        assertEquals("SA", client.requireSite(" SA "));
    }

    @Test
    void salesTimestampRejectsInvalidAndConvertsExplicitUtc()
    {
        service.persistSales("AE", List.of(
                new SalesItemRow("AE", "time-z", "NM1", "Z1", "Delivered", "FBN", "2026-11-20T10:00:00Z", null, null, "1", "AED", null),
                new SalesItemRow("AE", "time-invalid", "NM1", "Z1", "Delivered", "FBN", "bad-time", null, null, "1", "AED", null),
                new SalesItemRow("AE", "time-naive", "NM1", "Z1", "Delivered", "FBN", "2026-11-20T10:00:00", "2026-11-20T11:00:00", "2026-11-20T12:00:00", "1", "AED", null)));
        assertEquals(Timestamp.valueOf("2026-11-20 18:00:00"), jdbc.queryForObject("select order_ts from noon_sales_item where item_nr='time-z'", Timestamp.class));
        assertNull(jdbc.queryForObject("select order_ts from noon_sales_item where item_nr='time-invalid'", Timestamp.class));
        assertEquals(Timestamp.valueOf("2026-11-20 18:00:00"), jdbc.queryForObject("select order_ts from noon_sales_item where item_nr='time-naive'", Timestamp.class));
        assertEquals("SAMPLE_UTC", jdbc.queryForObject("select order_basis from noon_sales_time_basis where item_nr='time-naive'", String.class));
        assertEquals("UNKNOWN", jdbc.queryForObject("select shipment_basis from noon_sales_time_basis where item_nr='time-naive'", String.class));
    }

    @Test
    void salesItemKeepsFullSuffixAndRepresentsOneUnit()
    {
        SalesItemRow row = new SalesItemRow("AE", "ORDER-2", "PSKU", "SKU", "Delivered", "FBN", null, null, null, null, null, null);
        assertEquals("ORDER-2", row.itemNr());
        assertEquals(1, row.getUnitQty());
        assertEquals("ORDER", row.getOrderGroupHint());
        com.fasterxml.jackson.databind.JsonNode json = new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(row);
        assertEquals(1, json.path("unitQty").asInt());
        assertEquals("ORDER-2", json.path("itemNr").asText());
        SalesItemRow standalone = new SalesItemRow("AE", "ORDER", "PSKU", "SKU", "Delivered", "FBN", null, null, null, null, null, null);
        assertNull(standalone.getOrderGroupHint());
    }

    @Test
    void duplicatePlatformRowsDoNotCommitAnIncompleteRun()
    {
        FbnInventoryRow row = new FbnInventoryRow("AE", "NM1", "Z1", "AUH01", 12, 2, 14);
        assertThrows(IllegalStateException.class, () -> service.persistFbn("AE", List.of(row, row)));
        FbnInventoryRow spaced = new FbnInventoryRow("AE", " NM1 ", "Z1", "AUH01", 12, 2, 14);
        assertThrows(IllegalStateException.class, () -> service.persistFbn("AE", List.of(row, spaced)));
        assertEquals(0, jdbc.queryForObject("select count(*) from noon_fbn_sync_run", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from noon_fbn_inventory_snapshot", Integer.class));
    }

    @Test
    void emptyLatestRunDoesNotResurrectPreviousStock()
    {
        service.persistFbn("AE", List.of(new FbnInventoryRow("AE", "NM1", "Z1", "AUH01", 12, 2, 14)));
        try { Thread.sleep(5); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
        service.persistFbn("AE", List.of());
        assertEquals(0, service.compare("AE", 0, 50).rows().size());
        assertEquals(1, jdbc.queryForObject("select count(*) from noon_fbn_sync_run where site_code='AE'", Integer.class));
    }

    @Test
    void fbnUpsertIsIdempotentAndCompareMarksMissingLedger()
    {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        service.persistFbn("AE", List.of(new FbnInventoryRow("AE", "NM1", "Z1", "AUH01", 12, 2, 14)));
        try { Thread.sleep(5); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
        service.persistFbn("AE", List.of(new FbnInventoryRow("AE", "NM1", "Z1", "AUH01", 10, 2, 12)));
        assertEquals(1, jdbc.queryForObject("select count(*) from noon_fbn_inventory_snapshot", Integer.class));
        assertEquals(10, jdbc.queryForObject("select saleable from noon_fbn_inventory_snapshot order by captured_at desc limit 1", Integer.class));

        jdbc.update("insert into md_warehouse(id,warehouse_code,site_code,warehouse_name,is_fbn) values "
                + "(1,'FBN-AE','AE','AE FBN',1), (2,'LOCAL-AE','AE','AE Local',0)");

        jdbc.update("insert into noon_fbn_warehouse_binding values ('AE',1,'test')");
        jdbc.update("insert into md_warehouse(id,warehouse_code,site_code,warehouse_name,is_fbn) values (4,'SYSTEM-AE','AE','System FBN',1)");
        jdbc.update("insert into noon_fbn_ledger_binding values ('AE',4,1)");
        NoonSellerLabCompare cmp = service.compare("AE", 0, 50);
        assertEquals("image.png", cmp.rows().get(0).imageUrl());
        assertEquals("Speaker", cmp.rows().get(0).productName());
        assertEquals(1, cmp.rows().size());
        assertEquals(1, cmp.total());
        assertNull(cmp.rows().get(0).systemAvailable(), "系统无台账记录必须显示未同步，不得当 0");
        assertEquals("系统无 FBN 仓台账记录（未发生入库/直发收货），不可比较，差异不代表丢货", cmp.rows().get(0).note());

        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable,qty_in_transit) values (1,1,'AE',8,1,0)");
        // 本地仓 99 不得计入 FBN 对比（复核2）
        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable,qty_in_transit) values (1,2,'AE',99,0,0)");
        NoonSellerLabCompare cmp2 = service.compare("AE", 0, 50);
        assertEquals(8, cmp2.rows().get(0).systemAvailable());
        assertEquals(2, cmp2.rows().get(0).officialSaleable() - cmp2.rows().get(0).systemAvailable());
        assertEquals("", cmp2.rows().get(0).note());
        jdbc.update("insert into md_sku(id,sku_code) values (2,'UNMAPPED')");
        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable,qty_in_transit) values (2,1,'AE',7,1,0)");
        var missing = service.compare("AE", 1, 1);
        assertEquals(2, missing.total());
        assertEquals("UNMAPPED", missing.rows().get(0).partnerSku());
        assertEquals(0, missing.rows().get(0).officialSaleable());
        assertEquals(7, missing.rows().get(0).systemAvailable());
        org.junit.jupiter.api.Assertions.assertTrue(missing.rows().get(0).note().contains("未匹配"));
        jdbc.update("insert into md_sku(id,sku_code) values (3,'SYSTEM-ONLY')");
        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable,qty_in_transit) values (3,4,'AE',99,0,0)");
        assertEquals(1, service.systemOnlyInventory("AE").size(), "系统入库仓的记录不能混入 Noon 实收仓待核清单");
        jdbc.update("insert into md_warehouse(id,warehouse_code,site_code,warehouse_name,is_fbn) values (3,'FBN-OTHER','AE','Other FBN',1)");
        assertEquals(8, service.compare("AE", 0, 50).rows().get(0).systemAvailable());
        jdbc.update("delete from noon_fbn_warehouse_binding where site_code='AE'");
        assertEquals(8, service.compare("AE", 0, 50).rows().get(0).systemAvailable(), "对账必须使用 Noon 实收仓绑定");
        jdbc.update("delete from noon_fbn_ledger_binding where site_code='AE'");
        assertNull(service.compare("AE", 0, 50).rows().get(0).systemAvailable());
        assertThrows(IllegalArgumentException.class, () -> service.systemOnlyInventory("AE"));
        jdbc.update("insert into noon_fbn_warehouse_binding values ('AE',1,'test')");
        jdbc.update("insert into noon_fbn_ledger_binding values ('AE',4,1)");
        jdbc.update("delete from md_warehouse where id=3");
        jdbc.update("insert into md_partner_sku(partner_sku,sku_id,site_code,business_model) values ('NM2',1,'AE','noon')");
        assertNull(service.compare("AE", 0, 50).rows().get(0).systemAvailable());
    }

    @Test
    void compareUsesSelectedSnapshotAndRejectsOtherSite() {
        jdbc.update("insert into noon_fbn_sync_run(site_code,captured_at,row_count) values ('AE','2026-12-08 12:00:00',1),('AE','2026-12-10 12:00:00',1),('SA','2026-12-09 12:00:00',0)");
        jdbc.update("insert into noon_fbn_inventory_snapshot(site_code,partner_sku,sku,warehouse_code,saleable,non_saleable,qty,captured_at) values ('AE','NM1','N1','W',5,0,5,'2026-12-08 12:00:00'),('AE','NM1','N1','W',9,0,9,'2026-12-10 12:00:00')");
        Long first = jdbc.queryForObject("select id from noon_fbn_sync_run where site_code='AE' order by captured_at limit 1",Long.class);
        Long other = jdbc.queryForObject("select id from noon_fbn_sync_run where site_code='SA'",Long.class);
        assertEquals(5,service.compare("AE",first,0,20).rows().get(0).officialSaleable());
        assertEquals(9,service.compare("AE",0,20).rows().get(0).officialSaleable());
        assertThrows(IllegalArgumentException.class,()->service.compare("AE",other,0,20));
    }

    @Test
    void refusesReplacingSnapshotReferencedByOpening() {
        service.persistFbn("AE", List.of(new FbnInventoryRow("AE", "P1", "N1", "W1", 5, 0, 5)));
        jdbc.update("insert into noon_opening_proposal(site_code,snapshot_at) select site_code,captured_at from noon_fbn_sync_run where site_code='AE'");
        assertThrows(IllegalStateException.class, () -> service.persistFbn("AE", List.of(new FbnInventoryRow("AE", "P1", "N1", "W1", 9, 0, 9))));
        assertEquals(5,jdbc.queryForObject("select saleable from noon_fbn_inventory_snapshot where partner_sku='P1'",Integer.class));
    }

    @Test
    void snapshotMatchingTrimsWhitespaceButKeepsRawCode() {
        jdbc.update("insert into md_sku(id,sku_code,image_url) values(21,'SKU-028','https://example.test/028.jpg')");
        jdbc.update("insert into md_partner_sku(partner_sku,sku_id,site_code,business_model) values('NM000028',21,'AE','noon')");
        jdbc.update("insert into noon_fbn_sync_run(site_code,captured_at,db_started_at,row_count) values ('AE',TIMESTAMP '2026-12-08 10:00:00',CURRENT_TIMESTAMP,1)");
        jdbc.update("insert into noon_fbn_inventory_snapshot(site_code,partner_sku,sku,warehouse_code,saleable,non_saleable,qty,captured_at,source,synced_at) values ('AE',' NM000028','N1','W1',0,1,1,TIMESTAMP '2026-12-08 10:00:00','test',CURRENT_TIMESTAMP)");
        long id=((Number) service.fbnRuns("AE",0,20).rows().get(0).get("ID")).longValue();
        var row=service.fbnRunItems("AE",id,0,20).rows().get(0);
        assertEquals(" NM000028",row.get("PARTNER_SKU"));
        assertEquals("SKU-028",row.get("SKU_CODE"));
        assertEquals("https://example.test/028.jpg",row.get("IMAGE_URL"));
    }

    @Test
    void snapshotHistoryGroupsDaysAndReadsSelectedBatch() {
        jdbc.update("insert into md_sku(id,sku_code,image_url) values(11,'SKU-P1','https://example.test/sku.jpg')");
        jdbc.update("insert into md_partner_sku(partner_sku,sku_id,site_code,business_model,image_url) values('P1',11,'AE','noon','https://example.test/partner.jpg')");
        jdbc.update("insert into noon_fbn_sync_run(site_code,captured_at,db_started_at,row_count) values ('AE',TIMESTAMP '2026-12-08 10:00:00',CURRENT_TIMESTAMP,1),('AE',TIMESTAMP '2026-12-10 10:00:00',CURRENT_TIMESTAMP,1),('AE',TIMESTAMP '2026-12-10 11:00:00',CURRENT_TIMESTAMP,1),('SA',TIMESTAMP '2026-12-10 12:00:00',CURRENT_TIMESTAMP,0)");
        jdbc.update("insert into noon_fbn_inventory_snapshot(site_code,partner_sku,sku,warehouse_code,saleable,non_saleable,qty,captured_at,source,synced_at) values ('AE','P1','N1','W1',3,0,3,TIMESTAMP '2026-12-08 10:00:00','test',CURRENT_TIMESTAMP),('AE','P1','N1','W1',9,0,9,TIMESTAMP '2026-12-10 11:00:00','test',CURRENT_TIMESTAMP)");
        var runs=service.fbnRuns("AE",0,20);
        assertEquals(2,runs.total());
        long latest=((Number)runs.rows().get(0).get("ID")).longValue();
        long previous=((Number)runs.rows().get(1).get("ID")).longValue();
        assertEquals(9,((Number)service.fbnRunItems("AE",latest,0,20).rows().get(0).get("SALEABLE")).intValue());
        assertEquals("https://example.test/partner.jpg",service.fbnRunItems("AE",latest,0,20).rows().get(0).get("IMAGE_URL"));
        jdbc.update("update md_partner_sku set image_url=null where partner_sku='P1'");
        assertEquals("https://example.test/sku.jpg",service.fbnRunItems("AE",latest,0,20).rows().get(0).get("IMAGE_URL"));
        assertEquals(3,((Number)service.fbnRunItems("AE",previous,0,20).rows().get(0).get("SALEABLE")).intValue());
        assertThrows(IllegalArgumentException.class,()->service.fbnRunItems("SA",latest,0,20));
        jdbc.update("insert into md_warehouse(id,warehouse_code,site_code,warehouse_name,is_fbn) values(1,'NOON-AE','AE','Noon',1)");
        jdbc.update("insert into noon_fbn_ledger_binding values('AE',2,1)");
        jdbc.update("insert into md_sku(id,sku_code) values(10,'SKU-P2')");
        jdbc.update("insert into md_partner_sku(partner_sku,sku_id,site_code,business_model) values('P2',10,'AE','noon')");
        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable,qty_in_transit) values(10,1,'AE',2,0,0)");
        jdbc.update("insert into noon_fbn_inventory_snapshot(site_code,partner_sku,sku,warehouse_code,saleable,non_saleable,qty,captured_at,source,synced_at) values ('AE','P2','N2','W1',2,0,2,TIMESTAMP '2026-12-10 11:00:00','test',CURRENT_TIMESTAMP)");
        assertEquals(0,service.systemOnlyInventory("AE",latest).size());
        assertEquals(1,service.systemOnlyInventory("AE",previous).size());
        assertThrows(IllegalArgumentException.class,()->service.systemOnlyInventory("SA",latest));
    }

    @Test
    void asnStatusFiltersAcrossPagesAndRespectsSites()
    {
        jdbc.execute("create table noon_asn_platform(id bigint primary key,site_code varchar(8),platform_asn_nr varchar(128),status varchar(128),dst_warehouse_code varchar(128),expected_qty int,qty_received int,qty_putaway int,platform_updated_at timestamp,items_json clob)");
        jdbc.execute("create table noon_asn_inventory_confirmation(platform_asn_id bigint primary key,confirmed_rows varchar(1000))");
        jdbc.update("insert into noon_asn_inventory_confirmation values (3,?)", "[{\"confirmed\":30},{\"confirmed\":2}]");
        jdbc.update("insert into noon_asn_inventory_confirmation values (2,?)", "[{\"confirmed\":0}]");
        jdbc.execute("create table noon_platform_asn_binding(platform_asn_id bigint,first_leg_id bigint,asn_id bigint)");
        jdbc.execute("create table log_first_leg(id bigint,shipment_no varchar(64))");
        jdbc.execute("create table log_asn(id bigint,asn_no varchar(64))");
        jdbc.update("insert into noon_asn_platform(id,site_code,platform_asn_nr,status) values (1,'AE','A','ASN_STATUS_INBOUNDED'),(2,'AE','B','ASN_STATUS_CANCELED'),(3,'AE','C','ASN_STATUS_INBOUNDED'),(4,'SA','D','ASN_STATUS_EXPIRED')");
        jdbc.update("update noon_asn_platform set platform_updated_at=TIMESTAMP '2026-01-01 00:00:00' where id=1");
        jdbc.update("update noon_asn_platform set platform_updated_at=TIMESTAMP '2026-02-01 00:00:00' where id=3");
        jdbc.update("update noon_asn_platform set items_json=? where id=3", "{\"declared\":[],\"fetchedAt\":\"2026-12-11T00:00:00Z\"}");
        assertEquals(2,service.listAsnStatuses("AE").size());
        assertEquals(2,service.listAsn("AE",0,1,"ASN_STATUS_INBOUNDED").total());
        assertEquals(32L, service.listAsn("AE",0,1,"ASN_STATUS_INBOUNDED").rows().get(0).confirmedQty());
        org.junit.jupiter.api.Assertions.assertNull(service.listAsn("AE",1,1,"ASN_STATUS_INBOUNDED").rows().get(0).confirmedQty());
        assertEquals(0L, service.listAsn("AE",0,1,"ASN_STATUS_CANCELED").rows().get(0).confirmedQty());
        assertEquals("C",service.listAsn("AE",0,1,"ASN_STATUS_INBOUNDED").rows().get(0).platformAsnNr());
        org.junit.jupiter.api.Assertions.assertTrue(service.listAsn("AE",0,1,"ASN_STATUS_INBOUNDED").rows().get(0).detailsFetched());
        org.junit.jupiter.api.Assertions.assertFalse(service.listAsn("AE",1,1,"ASN_STATUS_INBOUNDED").rows().get(0).detailsFetched());
        assertEquals("A",service.listAsn("AE",1,1,"ASN_STATUS_INBOUNDED").rows().get(0).platformAsnNr());
        assertEquals(0,service.listAsn("AE",0,10,"ASN_STATUS_EXPIRED").total());
        jdbc.update("update noon_asn_platform set items_json=? where id=1", "{\"declared\":[{\"partner_sku\":\"NM000028\",\"sku\":\"NOON-A\"}]}");
        jdbc.update("update noon_asn_platform set items_json=? where id=3", "{\"declared\":[],\"received\":[{\"partner_sku\":\"NM000028\",\"sku\":\"NOON-B\"}]}");
        assertEquals(2,service.listAsn("AE",0,1,"ASN_STATUS_INBOUNDED","000028").total());
        assertEquals("C",service.listAsn("AE",0,1,"ASN_STATUS_INBOUNDED","000028").rows().get(0).platformAsnNr());
        assertEquals("A",service.listAsn("AE",1,1,"ASN_STATUS_INBOUNDED","000028").rows().get(0).platformAsnNr());
        assertEquals("C",service.listAsn("AE",0,10,null,"noon-b").rows().get(0).platformAsnNr());
        assertEquals(0,service.listAsn("AE",0,10,"ASN_STATUS_CANCELED","000028").total());
        loginAs(2L); assertThrows(AccessDeniedException.class,()->service.listAsnStatuses("AE"));
    }

    @Test
    void salesSortNewestFirstAndKeepMissingTimesLast() {
        service.persistSales("AE", List.of(
            new SalesItemRow("AE","OLD","P1","N1","delivered","FBN","2026-12-01T10:00:00Z",null,null,"1","AED",null),
            new SalesItemRow("AE","NEW","P1","N1","delivered","FBN","2026-12-10T10:00:00Z",null,null,"1","AED",null),
            new SalesItemRow("AE","UNKNOWN","P1","N1","delivered","FBN",null,null,null,"1","AED",null)));
        var first=service.listSales("AE",0,2); var second=service.listSales("AE",2,2);
        assertEquals(3,first.total());
        assertEquals("NEW",first.rows().get(0).itemNr());
        assertEquals("OLD",first.rows().get(1).itemNr());
        assertEquals("UNKNOWN",second.rows().get(0).itemNr());
    }

    @Test
    void salesUpsertUpdatesStatusAndKeepsSiteIsolation()
    {
        service.persistSales("AE", List.of(new SalesItemRow("AE", "AEI-1", "NM1", "Z1", "shipped",
                "FBN", "2026-11-01T10:00:00Z", null, null, "12.5", "AED", "AWB1")));
        service.persistSales("AE", List.of(new SalesItemRow("AE", "AEI-1", "NM1", "Z1", "delivered",
                "FBN", "2026-11-01T10:00:00Z", "2026-11-02T10:00:00Z", "2026-11-03T10:00:00Z", "12.5", "AED", "AWB1")));
        service.persistSales("SA", List.of(new SalesItemRow("SA", "AEI-1", "NM1", "Z1", "delivered",
                "FBN", null, null, null, "50", "SAR", "AWB2")));
        assertEquals(2, jdbc.queryForObject("select count(*) from noon_sales_item", Integer.class));
        assertEquals("delivered", jdbc.queryForObject("select status from noon_sales_item where site_code='AE'", String.class));
        assertEquals("SAR", jdbc.queryForObject("select currency_code from noon_sales_item where site_code='SA'", String.class));
        assertEquals(1, service.listSales("AE", 0, 50).rows().size());
        assertThrows(AccessDeniedException.class, () -> { loginAs(2L); service.listSales("AE", 0, 50); });
    }

    @Configuration
    static class TestConfig
    {
        @Bean DataSource dataSource()
        {
            JdbcDataSource ds = new JdbcDataSource();
            ds.setURL("jdbc:h2:mem:sellerlab-" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
            return ds;
        }
        @Bean SysUserSiteMapper mapper(DataSource ds) throws Exception
        {
            SqlSessionFactoryBean f = new SqlSessionFactoryBean(); f.setDataSource(ds);
            f.setMapperLocations(new ClassPathResource("mapper/system/SysUserSiteMapper.xml"));
            return new SqlSessionTemplate(f.getObject()).getMapper(SysUserSiteMapper.class);
        }
        @Bean SiteAuthGuard guard(SysUserSiteMapper m) { return new SiteAuthGuard(m); }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean NoonSellerLabClient client() { return org.mockito.Mockito.mock(NoonSellerLabClient.class); }
        @Bean NoonSellerLabSyncService service(NoonSellerLabClient c, JdbcTemplate j, SiteAuthGuard g)
        { return new NoonSellerLabSyncService(c, j, g); }
    }
}
