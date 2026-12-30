package com.yx.noon.shipment;

import com.yx.framework.security.site.SiteAuthGuard;
import com.yx.noon.masterdata.PageResult;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FirstLegService {
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    public FirstLegService(JdbcTemplate jdbc, SiteAuthGuard guard) { this.jdbc=jdbc; this.guard=guard; }
    private String field(String s, int max) {
        if (s == null || s.isBlank()) return null;
        s=s.trim(); if (s.length()>max) throw new IllegalArgumentException("文本长度超限"); return s;
    }
    @Transactional(rollbackFor=Exception.class)
    public long create(FirstLegInput in) {
        if (in==null) throw new IllegalArgumentException("请求不能为空");
        String site=guard.requireSite(in.siteCode()); long user=guard.requireCurrentUserId();
        List<Long> ids=orderIds(in.poIds());
        BigDecimal amount=in.freightAmount();
        if(amount!=null && (amount.signum()<0 || amount.scale()>4 || amount.compareTo(new BigDecimal("99999999999999.9999"))>0)) throw new IllegalArgumentException("运费金额不合法");
        String currency=field(in.currency(),3);
        if(currency==null || !List.of("CNY","AED","SAR","USD").contains(currency)) throw new IllegalArgumentException("请选择币种");
        validateAvailable(site, ids);
        String no="FL:"+site+":"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(Locale.ROOT);
        String carrier=field(in.carrier(),128), tracking=field(in.trackingNo(),128), remark=field(in.remark(),512);
        KeyHolder key=new GeneratedKeyHolder();
        jdbc.update(c->{PreparedStatement p=c.prepareStatement("INSERT INTO log_first_leg(shipment_no,site_code,freight_amount,currency,carrier,tracking_no,remark,created_by) VALUES(?,?,?,?,?,?,?,?)",new String[]{"id"});p.setString(1,no);p.setString(2,site);p.setBigDecimal(3,amount);p.setString(4,currency);p.setString(5,carrier);p.setString(6,tracking);p.setString(7,remark);p.setLong(8,user);return p;},key);
        long id=Objects.requireNonNull(key.getKey()).longValue();
        try { for(long po:ids) jdbc.update("INSERT INTO log_first_leg_po(first_leg_id,po_id) VALUES(?,?)",id,po); }
        catch(DuplicateKeyException e){throw new IllegalArgumentException("采购单已加入其他头程",e);}
        audit(id,"CREATE",user); return id;
    }
    private List<Long> orderIds(List<Long> input) {
        if (input==null || input.isEmpty() || input.size()>100 || input.stream().anyMatch(x->x==null || x<=0)) throw new IllegalArgumentException("请选择 1 至 100 张采购单");
        List<Long> ids=input.stream().distinct().sorted().toList();
        if(ids.size()!=input.size()) throw new IllegalArgumentException("采购单重复");
        return ids;
    }

    private void validateAvailable(String site, List<Long> ids) {
        for(long id:ids) {
            List<Map<String,Object>> orders=jdbc.queryForList("SELECT site_code,status FROM pur_order WHERE id=? FOR UPDATE",id);
            if(orders.isEmpty() || !site.equals(orders.get(0).get("site_code"))) throw new IllegalArgumentException("采购单不存在或不属于该站点");
            if(!List.of("CONFIRMED","PARTIAL_RECEIVED","RECEIVED","CLOSED").contains(orders.get(0).get("status"))) throw new IllegalArgumentException("采购单须先确认");
            if(jdbc.queryForObject("SELECT COUNT(*) FROM log_first_leg_po WHERE po_id=?",Integer.class,id)>0) throw new IllegalArgumentException("采购单已加入其他头程");
        }
    }

    public List<Map<String,Object>> availableOrders(long id) {
        var head = requireHead(id, false);
        if (!"DRAFT".equals(head.get("status"))) return List.of();
        return jdbc.queryForList("""
                SELECT o.id, o.order_no FROM pur_order o
                WHERE o.site_code=? AND o.status IN ('CONFIRMED','PARTIAL_RECEIVED','RECEIVED','CLOSED')
                  AND NOT EXISTS (SELECT 1 FROM log_first_leg_po p WHERE p.po_id=o.id)
                ORDER BY o.id DESC
                """, head.get("site_code"));
    }

    // 与发运、装箱共用头程主行锁，过期弹窗不得覆盖其他人的关联调整。
    private String changeOrders(long id, Map<String,Object> head, FirstLegUpdateInput in) {
        if (in.poIds() == null) return "";
        if (!"DRAFT".equals(head.get("status"))) throw new IllegalArgumentException("仅待发运的头程可修改关联采购单");
        List<Long> next = orderIds(in.poIds());
        List<Long> current = jdbc.queryForList(
                "SELECT po_id FROM log_first_leg_po WHERE first_leg_id=? ORDER BY po_id FOR UPDATE", Long.class, id);
        if (!current.equals(orderIds(in.originalPoIds())))
            throw new IllegalArgumentException("关联采购单已变化，请重新打开修改窗口");
        List<Long> added = next.stream().filter(po -> !current.contains(po)).toList();
        List<Long> removed = current.stream().filter(po -> !next.contains(po)).toList();
        if (added.isEmpty() && removed.isEmpty()) return "";
        validateAvailable((String) head.get("site_code"), added);
        if (!removed.isEmpty()) {
            Set<Long> removedItems = new HashSet<>();
            for (long po : removed)
                removedItems.addAll(jdbc.queryForList("SELECT id FROM pur_order_item WHERE pur_order_id=?", Long.class, po));
            for (String json : jdbc.queryForList("SELECT boxes FROM log_first_leg_packing WHERE first_leg_id=?", String.class, id))
                for (Box box : decode(json))
                    if (box.lines().stream().anyMatch(line -> removedItems.contains(line.itemId())))
                        throw new IllegalArgumentException("采购单商品已装入箱 " + box.number() + "，请先在头程详情移出相关商品并保存装箱明细");
        }
        try {
            for (long po : added)
                jdbc.update("INSERT INTO log_first_leg_po(first_leg_id,po_id) VALUES(?,?)", id, po);
        } catch (DuplicateKeyException e) {
            throw new IllegalArgumentException("采购单已加入其他头程，请刷新后重试", e);
        }
        for (long po : removed)
            jdbc.update("DELETE FROM log_first_leg_po WHERE first_leg_id=? AND po_id=?", id, po);
        return "采购单新增 ID " + added + "，移除 ID " + removed + "；";
    }

    public PageResult<Map<String,Object>> list(String site, int offset, int limit, String shipmentNo, String trackingNo, String status) {
        List<String> sites;
        if (site != null && !site.isBlank()) sites=List.of(guard.requireSite(site));
        else sites=guard.allowedSiteCodes();
        if (sites.isEmpty()) return PageResult.empty();
        int safeOffset=Math.max(0,offset), safeLimit=Math.max(1,Math.min(200,limit));
        String where=" WHERE f.site_code IN ("+String.join(",",Collections.nCopies(sites.size(),"?"))+")";
        List<Object> args=new ArrayList<>(sites);
        String shipment=field(shipmentNo,64), tracking=field(trackingNo,128), state=field(status,16);
        if (shipment!=null) { where+=" AND f.shipment_no LIKE ?"; args.add("%"+shipment+"%"); }
        if (tracking!=null) { where+=" AND f.tracking_no LIKE ?"; args.add("%"+tracking+"%"); }
        if (state!=null) { if (!List.of("DRAFT","IN_TRANSIT","ARRIVED","CANCELLED").contains(state)) throw new IllegalArgumentException("头程状态无效"); where+=" AND f.status=?"; args.add(state); }
        long total=Objects.requireNonNull(jdbc.queryForObject("SELECT COUNT(*) FROM log_first_leg f"+where,Long.class,args.toArray()));
        args.add(safeLimit); args.add(safeOffset);
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT f.id,f.shipment_no,f.site_code,f.status,f.freight_amount,f.currency,f.carrier,f.tracking_no,f.remark,f.created_at,f.shipped_at,f.arrived_at,(SELECT COUNT(*) FROM log_first_leg_po p WHERE p.first_leg_id=f.id) po_count FROM log_first_leg f"+where+" ORDER BY f.created_at DESC,f.id DESC LIMIT ? OFFSET ?",args.toArray());
        return PageResult.of(rows,total);
    }
    public List<Map<String,Object>> orders(long id) {
        requireHead(id,false);
        return jdbc.queryForList("SELECT o.id,o.order_no,o.status FROM log_first_leg_po p JOIN pur_order o ON o.id=p.po_id WHERE p.first_leg_id=? ORDER BY o.id",id);
    }
    public Map<String,Object> detail(long id) {
        requireHead(id,false);
        Map<String,Object> head=jdbc.queryForMap("SELECT id,shipment_no,site_code,status,freight_amount,currency,carrier,tracking_no,remark,created_at,shipped_at,arrived_at FROM log_first_leg WHERE id=?",id);
        List<Map<String,Object>> lines=jdbc.queryForList("SELECT o.id AS order_id,o.order_no,o.status AS order_status,i.id AS item_id,i.sku_id,s.sku_code,s.name_en,s.image_url,i.qty_ordered,i.qty_received,i.unit_price,i.currency,i.fx_rate "
                +"FROM log_first_leg_po p JOIN pur_order o ON o.id=p.po_id JOIN pur_order_item i ON i.pur_order_id=o.id LEFT JOIN md_sku s ON s.id=i.sku_id WHERE p.first_leg_id=? ORDER BY o.id,i.id",id);
        head.put("items",lines);
        var packing=jdbc.queryForList("SELECT revision,boxes FROM log_first_leg_packing WHERE first_leg_id=?",id);
        head.put("revision",packing.isEmpty()?0:packing.get(0).get("revision"));
        head.put("boxes",packing.isEmpty()?List.of():decode(packing.get(0).get("boxes").toString()));
        return head;
    }
    @Transactional(rollbackFor=Exception.class)
    public void update(long id, FirstLegUpdateInput in) {
        Map<String,Object> head=requireHead(id,true);
        long user=guard.requireCurrentUserId();
        if (in==null) throw new IllegalArgumentException("请求不能为空");
        if ("CANCELLED".equals(head.get("status"))) throw new IllegalArgumentException("已取消的头程不能修改");
        BigDecimal amount=in.freightAmount();
        if (amount!=null && (amount.signum()<0 || amount.scale()>4 || amount.compareTo(new BigDecimal("99999999999999.9999"))>0)) throw new IllegalArgumentException("运费金额不合法");
        String currency=field(in.currency(),3);
        if (currency==null || !List.of("CNY","AED","SAR","USD").contains(currency)) throw new IllegalArgumentException("请选择币种");
        String carrier=field(in.carrier(),128), tracking=field(in.trackingNo(),128), remark=field(in.remark(),512);
        Map<String,Object> before=jdbc.queryForMap("SELECT freight_amount,currency,carrier,tracking_no,remark FROM log_first_leg WHERE id=?",id);
        String orderChanges = changeOrders(id, head, in);
        jdbc.update("UPDATE log_first_leg SET freight_amount=?,currency=?,carrier=?,tracking_no=?,remark=? WHERE id=?",amount,currency,carrier,tracking,remark,id);
        String summary=orderChanges+"修改前："+before+"；修改后：运费="+amount+" "+currency+"，承运商="+carrier+"，运单号="+tracking+"，备注="+remark;
        if (summary.length()>1024) summary=summary.substring(0,1024);
        jdbc.update("INSERT INTO noon_m4_inventory_audit(biz_type,biz_id,action,detail,operator_id,created_at) VALUES('FIRST_LEG',?,'UPDATE',?,?,CURRENT_TIMESTAMP)",String.valueOf(id),summary,user);
    }
    @Transactional(rollbackFor=Exception.class)
    public void transition(long id, String action) {
        Map<String,Object> head=requireHead(id,true); long user=guard.requireCurrentUserId();
        String from,to,col;
        if("cancel".equals(action)) {
            if (!"DRAFT".equals(head.get("status"))) throw new IllegalArgumentException("只有待发运的头程可以取消");
            String linked = jdbc.queryForList("SELECT po_id FROM log_first_leg_po WHERE first_leg_id=? ORDER BY po_id", Long.class, id).toString();
            jdbc.update("DELETE FROM log_first_leg_po WHERE first_leg_id=?", id);
            jdbc.update("UPDATE log_first_leg SET status='CANCELLED' WHERE id=?", id);
            jdbc.update("INSERT INTO noon_m4_inventory_audit(biz_type,biz_id,action,detail,operator_id,created_at) VALUES('FIRST_LEG',?,'CANCELLED',?,?,CURRENT_TIMESTAMP)", String.valueOf(id), "取消前采购单 ID：" + linked, user);
            return;
        }
        if("ship".equals(action)){from="DRAFT";to="IN_TRANSIT";col="shipped_at";}
        else if("arrive".equals(action)){from="IN_TRANSIT";to="ARRIVED";col="arrived_at";}
        else throw new IllegalArgumentException("无效操作");
        if(!from.equals(head.get("status"))) throw new IllegalArgumentException("状态已变化，请刷新后重试");
        jdbc.update("UPDATE log_first_leg SET status=?, "+col+"=CURRENT_TIMESTAMP(3) WHERE id=?",to,id);
        audit(id,to,user);
    }
    private Map<String,Object> requireHead(long id,boolean lock){
        List<Map<String,Object>> r=jdbc.queryForList("SELECT site_code,status FROM log_first_leg WHERE id=?"+(lock?" FOR UPDATE":""),id);
        if(r.isEmpty()) throw new IllegalArgumentException("头程单不存在"); guard.requireSite((String)r.get(0).get("site_code"));return r.get(0);
    }
    private void audit(long id,String action,long user){jdbc.update("INSERT INTO noon_m4_inventory_audit(biz_type,biz_id,action,detail,operator_id,created_at) VALUES('FIRST_LEG',?,?,?,?,CURRENT_TIMESTAMP)",String.valueOf(id),action,"头程运输单",user);}

    public record Allocation(Long itemId, Integer qty) {}
    public record Box(String number, BigDecimal weight, BigDecimal length, BigDecimal width,
                      BigDecimal height, List<Allocation> lines) {}
    public record Packing(int revision, List<Box> boxes) {}
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private List<Box> decode(String value) {
        try { return JSON.readValue(value, new com.fasterxml.jackson.core.type.TypeReference<List<Box>>() {}); }
        catch (java.io.IOException e) { throw new IllegalStateException("装箱记录读取失败",e); }
    }

    @Transactional(rollbackFor=Exception.class)
    public void savePacking(long id, Packing input) throws java.io.IOException {
        var head=requireHead(id,true);
        if (!"DRAFT".equals(head.get("status"))) throw new IllegalArgumentException("仅待发运时可编辑装箱");
        if (input==null || input.boxes()==null) throw new IllegalArgumentException("缺少装箱清单");
        var remaining=new HashMap<Long,Integer>();
        jdbc.query("SELECT i.id,i.qty_ordered FROM log_first_leg_po p JOIN pur_order_item i ON i.pur_order_id=p.po_id WHERE p.first_leg_id=?",
                rs->{remaining.put(rs.getLong(1),rs.getInt(2));},id);
        var names=new HashSet<String>();
        for (Box b:input.boxes()) {
            if (b==null || field(b.number(),64)==null || !names.add(b.number().trim().toUpperCase(Locale.ROOT)))
                throw new IllegalArgumentException("箱号不能为空或重复");
            for (var dimension:Arrays.asList(b.weight(),b.length(),b.width(),b.height()))
                if (dimension!=null && dimension.signum()<=0) throw new IllegalArgumentException("重量和尺寸须为正数");
            if (b.lines()==null || b.lines().isEmpty()) throw new IllegalArgumentException("每箱至少选择一个商品");
            for (var line:b.lines()) {
                if (line==null || line.qty()==null || line.qty()<=0 || remaining.getOrDefault(line.itemId(),0)<line.qty())
                    throw new IllegalArgumentException("请核对商品和装箱数量，累计不能超过采购数量");
                remaining.merge(line.itemId(),-line.qty(),Integer::sum);
            }
        }
        long user=guard.requireCurrentUserId();
        String json=JSON.writeValueAsString(input.boxes());
        var versions=jdbc.queryForList("SELECT revision FROM log_first_leg_packing WHERE first_leg_id=? FOR UPDATE",Integer.class,id);
        if(input.revision()!=(versions.isEmpty()?0:versions.get(0))) throw new IllegalArgumentException("装箱记录已修改，请刷新后重试");
        if(versions.isEmpty()) jdbc.update("INSERT INTO log_first_leg_packing(first_leg_id,revision,boxes,updated_by) VALUES(?,1,?,?)",id,json,user);
        else jdbc.update("UPDATE log_first_leg_packing SET revision=revision+1,boxes=?,updated_by=? WHERE first_leg_id=?",json,user,id);
        audit(id,"UPDATE",user);
    }
}
