package com.yx.noon.sync;

import java.math.BigDecimal;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 期初库存隔离单测：generate 只读、confirm 才建账、幂等、零成本拒绝、重叠只标注。 */
class NoonOpeningServiceTest
{
    private AnnotationConfigApplicationContext context;
    private JdbcTemplate jdbc;
    private NoonOpeningService service;

    @BeforeEach
    void setUp() throws Exception
    {
        context = new AnnotationConfigApplicationContext(TestConfig.class);
        jdbc = new JdbcTemplate(context.getBean(DataSource.class));
        jdbc.execute("create table sys_user (user_id bigint primary key, status char(1), del_flag char(1))");
        jdbc.update("insert into sys_user values (1,'0','0')");
        String siteMigration = java.nio.file.Files.readString(java.nio.file.Path.of("../sql/noon_wp1_site_auth.sql"));
        for (String st : siteMigration.split(";")) if (!st.isBlank()) jdbc.execute(st.replaceAll("--.*", "").trim());
        jdbc.update("insert into sys_user_site(user_id,site_code,create_by,create_time) values (1,'AE',1,current_timestamp(3))");

        jdbc.execute("create table md_sku (id bigint auto_increment primary key, sku_code varchar(64))");
        jdbc.execute("create table md_partner_sku (id bigint auto_increment primary key, partner_sku varchar(128), sku_id bigint, site_code varchar(16), business_model varchar(24))");
        jdbc.execute("create table md_warehouse (id bigint auto_increment primary key, warehouse_code varchar(64), site_code varchar(16), warehouse_name varchar(256), is_fbn int default 0, status varchar(16) default 'ACTIVE')");
        jdbc.execute("create table inv_batch (id bigint auto_increment primary key, batch_no varchar(64) not null, sku_id bigint, warehouse_id bigint, site_code varchar(16), received_at timestamp(3), qty_in int, qty_remaining int, unit_cost decimal(18,4), currency char(3), fx_rate decimal(18,8), source_type varchar(24), status varchar(16))");
        jdbc.execute("create table noon_fbn_warehouse_binding(site_code varchar(8) primary key, warehouse_id bigint, created_by varchar(128))");
        jdbc.execute("create table noon_fbn_ledger_binding(site_code varchar(8) primary key, system_warehouse_id bigint, noon_warehouse_id bigint)");
        jdbc.update("insert into noon_fbn_ledger_binding values ('AE',999,1)");
        jdbc.execute("create table inv_stock_ledger (id bigint auto_increment primary key, sku_id bigint, warehouse_id bigint, site_code varchar(16), qty_available int default 0, qty_unsellable int default 0, qty_in_transit int default 0, updated_at timestamp default '2026-11-19 00:00:00')");
        jdbc.execute("create table noon_fbn_sync_run(site_code varchar(8), captured_at timestamp(3), db_started_at timestamp(3), row_count int, unique(site_code,captured_at))");
        jdbc.execute("create table noon_fbn_inventory_snapshot (id bigint auto_increment primary key, site_code varchar(8), partner_sku varchar(128), sku varchar(128), warehouse_code varchar(128), saleable int, non_saleable int, qty int, captured_at timestamp(3), source varchar(32), synced_at timestamp(3))");
        jdbc.execute("create table noon_sales_item (site_code varchar(8), item_nr varchar(128), partner_sku varchar(128), status varchar(64), order_ts timestamp, delivered_ts timestamp, synced_at timestamp)");
        jdbc.execute("create table noon_sales_time_basis(site_code varchar(8),item_nr varchar(128),order_raw varchar(96),shipment_raw varchar(96),delivered_raw varchar(96),order_basis varchar(24),shipment_basis varchar(24),delivered_basis varchar(24),synced_at timestamp,primary key(site_code,item_nr))");
        jdbc.execute("create table noon_sales_link (id bigint auto_increment primary key, site_code varchar(8), item_nr varchar(128), sal_order_id bigint, sal_order_item_id bigint, status varchar(32), delivered_at timestamp(3), synced_at timestamp(3))");
        jdbc.execute("create table sal_order_item (id bigint auto_increment primary key, sku_id bigint, sal_order_id bigint)");
        jdbc.execute("create table noon_opening_proposal (id bigint auto_increment primary key, proposal_no varchar(64), site_code varchar(8), partner_sku varchar(128), sku_id bigint, warehouse_id bigint, qty_saleable int, qty_non_saleable int, snapshot_at timestamp(3), overlap_note varchar(512), status varchar(24), cost_status varchar(24), unit_cost decimal(18,4), confirmed_by varchar(64), confirmed_at timestamp(3), source varchar(32), created_at timestamp(3))");
        jdbc.execute("create table noon_opening_audit (id bigint auto_increment primary key, proposal_no varchar(64), site_code varchar(8), action varchar(24), operator varchar(64), detail_json varchar(1000), created_at timestamp(3))");

        jdbc.update("insert into md_sku(id,sku_code) values (1,'SKU-1')");
        jdbc.update("insert into md_partner_sku(partner_sku,sku_id,site_code,business_model) values ('NM1',1,'AE','noon')");
        jdbc.update("insert into md_warehouse(id,warehouse_code,site_code,is_fbn) values (1,'FBN-AE','AE',1)");
        jdbc.update("insert into noon_fbn_warehouse_binding values ('AE',1,'test')");
        jdbc.update("insert into noon_fbn_inventory_snapshot(site_code,partner_sku,sku,warehouse_code,saleable,non_saleable,qty,captured_at) values ('AE','NM1','Z1','FBN-AE',10,2,12,?)",
                java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,20,0,0)));

        jdbc.update("insert into noon_fbn_sync_run values ('AE',?,?,1)", java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,20,0,0)), java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,20,0,0)));
        SysUser u = new SysUser(); u.setUserId(1L); u.setUserName("admin");
        LoginUser lu = new LoginUser(1L, 100L, u, java.util.Set.of("*:*:*"));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(lu, null, List.of()));
        service = context.getBean(NoonOpeningService.class);
    }

    @AfterEach
    void tearDown()
    {
        SecurityContextHolder.clearContext();
        if (context != null) context.close();
    }

    @Test
    void generateIsReadOnlyAndMarksOverlap()
    {
        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available) values (1,1,'AE',99)");
        List<OpeningProposalRow> rows = service.generate("AE", "P1", "2026-11-23");
        assertEquals(1, rows.size());
        assertEquals(10, rows.get(0).qtySaleable());
        assertEquals(99, rows.get(0).systemSaleable());
        assertEquals(0, rows.get(0).systemNonSaleable());
        assertTrue(rows.get(0).overlapNote().contains("已有 FBN 台账"));
        assertEquals(0, jdbc.queryForObject("select count(*) from inv_batch", Integer.class), "generate 不得建批");
        assertEquals(99, jdbc.queryForObject("select qty_available from inv_stock_ledger", Integer.class), "generate 不得改库存");
        assertEquals(1, service.generate("AE", "P1", "2026-11-23").size());
        assertEquals(1, jdbc.queryForObject("select count(*) from noon_opening_proposal where proposal_no='P1'", Integer.class));
    }

    @Test
    void retryShowsExistingConfirmedRowsWithoutResettingThem()
    {
        service.generate("AE","P-retry","2026-11-23");
        jdbc.update("UPDATE noon_opening_proposal SET status='CONFIRMED',cost_status='PROVIDED' WHERE proposal_no='P-retry'");
        var rows=service.generate("AE","P-retry","2026-11-23");
        assertEquals(1,rows.size());
        assertEquals("CONFIRMED",rows.get(0).status());
        assertEquals("PROVIDED",rows.get(0).costStatus());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM noon_opening_proposal WHERE proposal_no='P-retry'",Integer.class));
    }

    @Test
    void duplicateMappingsProduceOneUnconfirmableRowWithoutMultiplyingStock()
    {
        jdbc.update("insert into md_sku(id,sku_code) values (2,'SKU-2')");
        jdbc.update("insert into md_partner_sku(partner_sku,sku_id,site_code,business_model) values ('NM1',2,'AE','noon')");
        var rows=service.generate("AE","P-ambiguous","2026-11-23");
        assertEquals(1,rows.size());
        assertEquals(10,rows.get(0).qtySaleable());
        assertEquals(2,rows.get(0).qtyNonSaleable());
        assertTrue(rows.get(0).skuId()==null);
        assertTrue(rows.get(0).overlapNote().contains("映射存在歧义"));
    }

    @Test
    void openingUsesOnlyLatestSnapshotBeforeCutoff()
    {
        jdbc.update("insert into noon_fbn_inventory_snapshot(site_code,partner_sku,sku,warehouse_code,saleable,non_saleable,qty,captured_at) values ('AE','NM1','Z1','FBN-AE',7,1,8,?)",
                java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,22,0,0)));
        jdbc.update("insert into noon_fbn_inventory_snapshot(site_code,partner_sku,sku,warehouse_code,saleable,non_saleable,qty,captured_at) values ('AE','NM1','Z1','FBN-AE',3,0,3,?)",
                java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,24,0,0)));
        jdbc.update("insert into noon_fbn_sync_run values ('AE',?,?,1)", java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,22,0,0)), java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,22,0,0)));
        jdbc.update("insert into noon_fbn_sync_run values ('AE',?,?,1)", java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,24,0,0)), java.sql.Timestamp.valueOf(LocalDateTime.of(2026,11,24,0,0)));
        List<OpeningProposalRow> rows = service.generate("AE", "P2", "2026-11-23");
        assertEquals(1, rows.size());
        assertEquals(7, rows.get(0).qtySaleable());
        assertEquals(1, rows.get(0).qtyNonSaleable());
    }

    @Test
    void confirmRequiresRealCostAndIsIdempotent()
    {
        jdbc.update("update noon_fbn_inventory_snapshot set non_saleable=0");
        service.generate("AE", "P1", "2026-11-23");
        assertThrows(IllegalArgumentException.class, () -> service.confirm("AE", "P1", "admin", BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> service.confirm("AE", "P1", "admin", null));
        assertEquals(0, jdbc.queryForObject("select count(*) from inv_batch", Integer.class));

        assertEquals(1, service.confirm("AE", "P1", "admin", new BigDecimal("12.5")));
        assertEquals(1, jdbc.queryForObject("select count(*) from inv_batch", Integer.class));
        assertEquals(10, jdbc.queryForObject("select qty_available from inv_stock_ledger", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from noon_opening_audit", Integer.class));

        // 重复确认：PENDING 已无行，不再建账
        assertEquals(0, service.confirm("AE", "P1", "admin", new BigDecimal("12.5")));
        assertEquals(1, jdbc.queryForObject("select count(*) from inv_batch", Integer.class));
        assertEquals(10, jdbc.queryForObject("select qty_available from inv_stock_ledger", Integer.class));
    }

    @Test
    void batchConfirmationRollsBackWhenOneItemFails() {
        service.generate("AE","P-batch","2026-11-23");
        var items=java.util.List.of(new OpeningConfirmItem("NM1",null,null,10,0,null),new OpeningConfirmItem("MISSING",null,null,1,0,null));
        assertThrows(IllegalStateException.class,()->service.confirmLines("AE","P-batch","admin",items));
        assertEquals(0,jdbc.queryForObject("select count(*) from inv_batch",Integer.class));
        assertEquals("PENDING",jdbc.queryForObject("select status from noon_opening_proposal where proposal_no='P-batch'",String.class));
    }

    @Test
    void openingCanBeConfirmedWithoutCost() {
        service.generate("AE", "P-unknown", "2026-11-23");
        assertEquals(1,service.confirmLine("AE","P-unknown","NM1","admin",null,null,10,0,null));
        assertEquals(10,jdbc.queryForObject("select qty_available from inv_stock_ledger",Integer.class));
        org.junit.jupiter.api.Assertions.assertNull(jdbc.queryForObject("select unit_cost from inv_batch",BigDecimal.class));
        assertEquals("UNKNOWN",jdbc.queryForObject("select cost_status from noon_opening_proposal where proposal_no='P-unknown'",String.class));
    }

    @Test
    void confirmedLineAddsOnlyReviewedDifferenceAndCannotRepeat()
    {
        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable) values (1,1,'AE',3,1)");
        OpeningProposalRow row = service.generate("AE", "P-line", "2026-11-23").get(0);
        assertEquals(3, row.systemSaleable());
        assertEquals(1, service.confirmLine("AE", "P-line", "NM1", "admin", 3, 1, 10, 2, new BigDecimal("12.5")));
        assertEquals(10, jdbc.queryForObject("select qty_available from inv_stock_ledger", Integer.class));
        assertEquals(2, jdbc.queryForObject("select qty_unsellable from inv_stock_ledger", Integer.class));
        assertEquals(7, jdbc.queryForObject("select qty_in from inv_batch", Integer.class));
        assertThrows(IllegalStateException.class, () -> service.confirmLine("AE", "P-line", "NM1", "admin", 3, 1, 10, 2, new BigDecimal("12.5")));
    }

    @Test
    void nonSaleableOnlyCanBeRecordedWithoutInventedCost()
    {
        service.generate("AE", "P-unsellable", "2026-11-23");
        assertEquals(1, service.confirmLine("AE", "P-unsellable", "NM1", "admin", null, null, 0, 2, null));
        assertEquals(0, jdbc.queryForObject("select qty_available from inv_stock_ledger", Integer.class));
        assertEquals(2, jdbc.queryForObject("select qty_unsellable from inv_stock_ledger", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from inv_batch", Integer.class));
        assertEquals("UNKNOWN", jdbc.queryForObject("select cost_status from noon_opening_proposal where proposal_no='P-unsellable'", String.class));
    }

    @Test
    void confirmedLineRejectsChangedSkuMapping()
    {
        service.generate("AE", "P-map", "2026-11-23");
        jdbc.update("insert into md_partner_sku(partner_sku,sku_id,site_code,business_model) values ('NM2',1,'AE','noon')");
        assertThrows(IllegalStateException.class, () -> service.confirmLine("AE", "P-map", "NM1", "admin", null, null, 10, 2, BigDecimal.ONE));
        assertEquals(0, jdbc.queryForObject("select count(*) from inv_stock_ledger", Integer.class));
    }

    @Test
    void confirmedLineRejectsStaleOrReducingStock()
    {
        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available,qty_unsellable) values (1,1,'AE',3,1)");
        service.generate("AE", "P-stale", "2026-11-23");
        assertThrows(IllegalStateException.class, () -> service.confirmLine("AE", "P-stale", "NM1", "admin", 2, 1, 10, 2, BigDecimal.ONE));
        jdbc.update("update inv_stock_ledger set updated_at='2026-11-21 00:00:00'");
        assertThrows(IllegalStateException.class, () -> service.confirmLine("AE", "P-stale", "NM1", "admin", 3, 1, 10, 2, BigDecimal.ONE));
        jdbc.update("update inv_stock_ledger set updated_at='2026-11-19 00:00:00'");
        assertThrows(IllegalArgumentException.class, () -> service.confirmLine("AE", "P-stale", "NM1", "admin", 3, 1, 2, 1, BigDecimal.ONE));
        assertEquals(3, jdbc.queryForObject("select qty_available from inv_stock_ledger", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from inv_batch", Integer.class));
    }

    @Test
    void warehouseBindingIsExplicitAndCannotBeSilentlyChanged()
    {
        FbnWarehouseBindingService binding = new FbnWarehouseBindingService(jdbc, context.getBean(SiteAuthGuard.class));
        binding.bind("AE", 1, "admin");
        assertEquals(1, binding.candidates("AE").size());
        jdbc.update("insert into md_warehouse(id,warehouse_code,site_code,is_fbn) values (2,'FBN-AE-2','AE',1)");
        assertThrows(IllegalArgumentException.class, () -> binding.bind("AE", 2, "admin"));
        jdbc.update("insert into md_warehouse(id,warehouse_code,site_code,is_fbn) values (3,'LOCAL','AE',0)");
        assertThrows(IllegalArgumentException.class, () -> binding.bind("AE", 3, "admin"));
        assertEquals(1L, jdbc.queryForObject("select warehouse_id from noon_fbn_warehouse_binding where site_code='AE'", Long.class));
    }

    @Test
    void unfinishedOrdersAreSiteAndCutoffScoped()
    {
        jdbc.update("insert into noon_sales_item values ('AE','before','NM1','shipped',?,?,?)", java.sql.Timestamp.valueOf("2026-11-20 12:00:00"), null, java.sql.Timestamp.valueOf("2026-11-28 00:00:00"));
        jdbc.update("insert into noon_sales_item values ('SA','other','NM1','shipped',?,?,?)", java.sql.Timestamp.valueOf("2026-11-20 12:00:00"), null, java.sql.Timestamp.valueOf("2026-11-28 00:00:00"));
        jdbc.update("insert into noon_sales_item values ('AE','late','NM1','shipped',?,?,?)", java.sql.Timestamp.valueOf("2026-11-25 12:00:00"), null, java.sql.Timestamp.valueOf("2026-11-28 00:00:00"));
        jdbc.update("insert into noon_sales_item values ('AE','later-delivered','NM1','delivered',?,?,?)", java.sql.Timestamp.valueOf("2026-11-20 12:00:00"), java.sql.Timestamp.valueOf("2026-11-25 12:00:00"), java.sql.Timestamp.valueOf("2026-11-28 00:00:00"));
        assertEquals(2, service.unfinishedOrders("AE", "2026-11-23").size());
        assertThrows(IllegalArgumentException.class, () -> service.unfinishedOrders("AE", "invalid"));
    }

    @Test
    void confirmRejectsExistingStockAndUnsellable()
    {
        service.generate("AE", "P1", "2026-11-23");
        assertThrows(IllegalStateException.class, () -> service.confirm("AE", "P1", "admin", BigDecimal.ONE));
        jdbc.update("update noon_opening_proposal set qty_non_saleable=0");
        jdbc.update("insert into inv_stock_ledger(sku_id,warehouse_id,site_code,qty_available) values (1,1,'AE',30)");
        assertThrows(IllegalStateException.class, () -> service.confirm("AE", "P1", "admin", BigDecimal.ONE));
        assertEquals(30, jdbc.queryForObject("select qty_available from inv_stock_ledger", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from inv_batch", Integer.class));
    }

    @Configuration
    @org.springframework.transaction.annotation.EnableTransactionManagement
    static class TestConfig
    {
        @Bean DataSource dataSource()
        {
            JdbcDataSource ds = new JdbcDataSource();
            ds.setURL("jdbc:h2:mem:opening-" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
            return ds;
        }
        @Bean SysUserSiteMapper mapper(DataSource ds) throws Exception
        {
            SqlSessionFactoryBean f = new SqlSessionFactoryBean(); f.setDataSource(ds);
            f.setMapperLocations(new ClassPathResource("mapper/system/SysUserSiteMapper.xml"));
            return new SqlSessionTemplate(f.getObject()).getMapper(SysUserSiteMapper.class);
        }
        @Bean SiteAuthGuard guard(SysUserSiteMapper m) { return new SiteAuthGuard(m); }
        @Bean org.springframework.transaction.PlatformTransactionManager transactionManager(DataSource ds) { return new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds); }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean NoonOpeningService openingService(JdbcTemplate j, SiteAuthGuard g) { return new NoonOpeningService(j, g); }
    }
}
