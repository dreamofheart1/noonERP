package com.yx.noon.masterdata;

import java.util.*;
import com.yx.framework.security.site.SiteAuthGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** SKU 分组与混合排序；库存、采购和 SKU 数据不合并。 */
@Service
public class SpuGroupService
{
    private final SkuService sku;
    private final JdbcTemplate jdbc;
    private final SiteAuthGuard guard;
    private final MasterDataAudit audit;
    public SpuGroupService(SkuService sku, JdbcTemplate jdbc, SiteAuthGuard guard, MasterDataAudit audit)
    { this.sku=sku; this.jdbc=jdbc; this.guard=guard; this.audit=audit; }
    public record Group(String key, String code, String name, Integer sortOrder, List<SkuRow> children, boolean grouped, long tieId) {}
    public record Assign(List<Long> ids, String code, String name, boolean overwrite) {}
    public record GroupSort(String code, Integer sortOrder) {}
    public record SortRequest(List<GroupSort> groups, List<SkuService.SortEntry> skus) {}

    public List<Map<String,Object>> options()
    {
        if (guard.allowedSiteCodes().isEmpty()) throw new org.springframework.security.access.AccessDeniedException("至少需要一个授权站点");
        return jdbc.queryForList("SELECT spu_code AS code,name,sort_order AS sortOrder FROM md_spu ORDER BY name,spu_code");
    }

    public PageResult<Group> groups(int offset, int limit, String keyword, String nameEn, String brand, String status)
    {
        MasterDataRules.offset(offset); int size=MasterDataRules.limit(limit);
        List<SkuRow> all=new ArrayList<>();
        for (int page=0;;page+=200) {
            PageResult<SkuRow> part=sku.list(null,page,200,null); all.addAll(part.rows());
            if(part.rows().isEmpty() || all.size()>=part.total()) break;
        }
        Map<String,Map<String,Object>> meta=new HashMap<>();
        for (Map<String,Object> r:options()) meta.put(String.valueOf(r.get("code")).toUpperCase(Locale.ROOT),r);
        Map<String,List<SkuRow>> grouped=new LinkedHashMap<>();
        List<Group> result=new ArrayList<>();
        Comparator<SkuRow> within=Comparator.comparing(SkuRow::sortOrder,Comparator.nullsLast(Integer::compareTo)).thenComparingLong(SkuRow::id);
        for (SkuRow row:all) {
            String code=row.spuId()==null?"":row.spuId().trim().toUpperCase(Locale.ROOT);
            if(code.isEmpty()) result.add(new Group("sku:"+row.id(),null,row.nameEn(),row.sortOrder(),List.of(row),false,row.id()));
            else grouped.computeIfAbsent(code,k->new ArrayList<>()).add(row);
        }
        for(var e:grouped.entrySet()) {
            List<SkuRow> rows=e.getValue(); rows.sort(within); Map<String,Object> m=meta.get(e.getKey());
            String name=m==null?e.getKey():String.valueOf(m.get("name"));
            Integer order=m==null?null:((Number)m.get("sortOrder")==null?null:((Number)m.get("sortOrder")).intValue());
            long tie=rows.stream().mapToLong(SkuRow::id).min().orElseThrow();
            result.add(new Group("spu:"+e.getKey(),e.getKey(),name,order,List.copyOf(rows),true,tie));
        }
        String k=keyword==null?"":keyword.trim().toLowerCase(Locale.ROOT);
        if(!k.isEmpty()) result.removeIf(g->!contains(g.code(),k)&&!contains(g.name(),k)&&g.children().stream().noneMatch(r->contains(r.skuCode(),k)||contains(r.nameEn(),k)));
        String nameFilter=nameEn==null?"":nameEn.trim().toLowerCase(Locale.ROOT);
        if(!nameFilter.isEmpty()) result.removeIf(g->!contains(g.name(),nameFilter)&&g.children().stream().noneMatch(r->contains(r.nameEn(),nameFilter)));
        String brandFilter=brand==null?"":brand.trim().toLowerCase(Locale.ROOT);
        String statusFilter=status==null?"":status.trim().toUpperCase(Locale.ROOT);
        if(!brandFilter.isEmpty()||!statusFilter.isEmpty()) result.removeIf(g->g.children().stream().noneMatch(r->(brandFilter.isEmpty()||contains(r.brand(),brandFilter))&&(statusFilter.isEmpty()||statusFilter.equals(r.status()))));
        result.sort(Comparator.comparing(Group::sortOrder,Comparator.nullsLast(Integer::compareTo)).thenComparingLong(Group::tieId).thenComparing(Group::key));
        int from=Math.min(offset,result.size()), to=Math.min(from+size,result.size());
        return new PageResult<>(result.subList(from,to),result.size());
    }
    private static boolean contains(String s,String k){return s!=null&&s.toLowerCase(Locale.ROOT).contains(k);}

    @Transactional(rollbackFor=Exception.class)
    public void assign(Assign input)
    {
        guard.requireAdministrator();
        if(input==null||input.ids()==null||input.ids().isEmpty()||input.ids().size()>200) throw new IllegalArgumentException("请选择 1 到 200 个 SKU");
        String code=MasterDataRules.required("SPU编码",input.code(),64);
        Set<Long> seen=new HashSet<>(); List<SkuRow> before=new ArrayList<>();
        for(Long id:input.ids()) if(id==null||id<=0||!seen.add(id)) throw new IllegalArgumentException("SKU 无效或重复");
        List<Long> sortedIds=new ArrayList<>(seen); Collections.sort(sortedIds);
        for(Long id:sortedIds) {
            List<Long> locked=jdbc.queryForList("SELECT id FROM md_sku WHERE id=? FOR UPDATE",Long.class,id);
            if(locked.isEmpty()) throw new IllegalArgumentException("SKU 不存在");
            SkuRow row=sku.get(id);
            if(!input.overwrite()&&row.spuId()!=null&&!row.spuId().isBlank()&&!code.equalsIgnoreCase(row.spuId()))
                throw new IllegalArgumentException("所选商品已有其他 SPU，请确认调整后重试");
            before.add(row);
        }
        String name=input.name()==null||input.name().isBlank()?code:MasterDataRules.required("SPU名称",input.name(),256);
        Integer initial=before.stream().map(SkuRow::sortOrder).filter(Objects::nonNull).min(Integer::compareTo).orElse(null);
        Integer count=jdbc.queryForObject("SELECT COUNT(*) FROM md_spu WHERE spu_code=?",Integer.class,code);
        if(count==null||count==0) jdbc.update("INSERT INTO md_spu(spu_code,name,sort_order) VALUES(?,?,?)",code,name,initial);
        for(SkuRow row:before) if(!code.equalsIgnoreCase(row.spuId())) {
            jdbc.update("UPDATE md_sku SET spu_id=? WHERE id=?",code,row.id());
            audit.record("SKU",row.id(),"UPDATE",row,sku.get(row.id()));
        }
    }
    @Transactional(rollbackFor=Exception.class)
    public void unassign(List<Long> ids)
    {
        guard.requireAdministrator();
        if (ids == null || ids.isEmpty() || ids.size() > 200) throw new IllegalArgumentException("请选择 1 到 200 个 SKU");
        Set<Long> unique = new HashSet<>();
        for (Long id : ids) if (id == null || id <= 0 || !unique.add(id)) throw new IllegalArgumentException("SKU 无效或重复");
        List<Long> ordered = new ArrayList<>(unique); Collections.sort(ordered);
        for (Long id : ordered) {
            if (jdbc.queryForList("SELECT id FROM md_sku WHERE id=? FOR UPDATE",Long.class,id).isEmpty()) throw new IllegalArgumentException("SKU 不存在");
            SkuRow before = sku.get(id);
            if (before.spuId() == null || before.spuId().isBlank()) continue;
            jdbc.update("UPDATE md_sku SET spu_id=NULL WHERE id=?",id);
            audit.record("SKU",id,"UPDATE",before,sku.get(id));
        }
    }
    @Transactional(rollbackFor=Exception.class)
    public void sort(SortRequest input)
    {
        guard.requireAdministrator();
        if(input==null) throw new IllegalArgumentException("排序内容不能为空");
        List<GroupSort> groups=input.groups()==null?List.of():input.groups();
        List<SkuService.SortEntry> skus=input.skus()==null?List.of():input.skus();
        if(groups.size()+skus.size()>200) throw new IllegalArgumentException("一次最多保存 200 条排序");
        Set<String> seen=new HashSet<>();
        for(GroupSort g:groups) {
            if(g==null||g.code()==null||g.code().isBlank()||!seen.add(g.code())||(g.sortOrder()!=null&&(g.sortOrder()<0||g.sortOrder()>999999))) throw new IllegalArgumentException("商品组排序无效");
            if(jdbc.update("UPDATE md_spu SET sort_order=? WHERE spu_code=?",g.sortOrder(),g.code())!=1) throw new IllegalArgumentException("商品组不存在："+g.code());
        }
        if(!skus.isEmpty()) sku.updateSort(skus);
    }
}
