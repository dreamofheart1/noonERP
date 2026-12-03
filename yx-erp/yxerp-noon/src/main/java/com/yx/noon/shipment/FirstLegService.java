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
        if (in.poIds()==null || in.poIds().isEmpty() || in.poIds().size()>100 || in.poIds().stream().anyMatch(x->x==null || x<=0)) throw new IllegalArgumentException("请选择 1 至 100 张采购单");
        List<Long> ids=in.poIds().stream().distinct().sorted().toList();
        if(ids.size()!=in.poIds().size()) throw new IllegalArgumentException("采购单重复");
        BigDecimal amount=in.freightAmount();
        if(amount!=null && (amount.signum()<0 || amount.scale()>4 || amount.compareTo(new BigDecimal("99999999999999.9999"))>0)) throw new IllegalArgumentException("运费金额不合法");
        String currency=field(in.currency(),3);
        if(currency==null || !List.of("CNY","AED","SAR","USD").contains(currency)) throw new IllegalArgumentException("请选择币种");
        for(long id:ids) {
            List<Map<String,Object>> orders=jdbc.queryForList("SELECT site_code,status FROM pur_order WHERE id=? FOR UPDATE",id);
            if(orders.isEmpty() || !site.equals(orders.get(0).get("site_code"))) throw new IllegalArgumentException("采购单不存在或不属于该站点");
            if(!List.of("CONFIRMED","PARTIAL_RECEIVED","RECEIVED","CLOSED").contains(orders.get(0).get("status"))) throw new IllegalArgumentException("采购单须先确认");
            if(jdbc.queryForObject("SELECT COUNT(*) FROM log_first_leg_po WHERE po_id=?",Integer.class,id)>0) throw new IllegalArgumentException("采购单已加入其他头程");
        }
        String no="FL:"+site+":"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(Locale.ROOT);
        String carrier=field(in.carrier(),128), tracking=field(in.trackingNo(),128), remark=field(in.remark(),512);
        KeyHolder key=new GeneratedKeyHolder();
        jdbc.update(c->{PreparedStatement p=c.prepareStatement("INSERT INTO log_first_leg(shipment_no,site_code,freight_amount,currency,carrier,tracking_no,remark,created_by) VALUES(?,?,?,?,?,?,?,?)",new String[]{"id"});p.setString(1,no);p.setString(2,site);p.setBigDecimal(3,amount);p.setString(4,currency);p.setString(5,carrier);p.setString(6,tracking);p.setString(7,remark);p.setLong(8,user);return p;},key);
        long id=Objects.requireNonNull(key.getKey()).longValue();
        try { for(long po:ids) jdbc.update("INSERT INTO log_first_leg_po(first_leg_id,po_id) VALUES(?,?)",id,po); }
        catch(DuplicateKeyException e){throw new IllegalArgumentException("采购单已加入其他头程",e);}
        audit(id,"CREATE",user); return id;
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
        List<Map<String,Object>> lines=jdbc.queryForList("SELECT o.id AS order_id,o.order_no,o.status AS order_status,i.id AS item_id,i.sku_id,s.sku_code,s.name_en,s.image_url,i.qty_ordered,i.qty_received,i.unit_price,i.currency "
                +"FROM log_first_leg_po p JOIN pur_order o ON o.id=p.po_id JOIN pur_order_item i ON i.pur_order_id=o.id LEFT JOIN md_sku s ON s.id=i.sku_id WHERE p.first_leg_id=? ORDER BY o.id,i.id",id);
        head.put("items",lines);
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
        jdbc.update("UPDATE log_first_leg SET freight_amount=?,currency=?,carrier=?,tracking_no=?,remark=? WHERE id=?",amount,currency,carrier,tracking,remark,id);
        String summary="修改前："+before+"；修改后：运费="+amount+" "+currency+"，承运商="+carrier+"，运单号="+tracking+"，备注="+remark;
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
}
