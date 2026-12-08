package com.yx.noon.sync;
import com.yx.common.utils.SecurityUtils;
import java.util.*;
import org.springframework.stereotype.Service;
/** Refresh sales tracking and post eligible linked deliveries after the confirmed opening. */
@Service
public class NoonSalesRefreshService {
 private final NoonSalesLinkService links; private final NoonSalesPostingService posting; private final NoonSalesAutoOrderService orders;
 public NoonSalesRefreshService(NoonSalesLinkService links,NoonSalesPostingService posting,NoonSalesAutoOrderService orders){this.links=links;this.posting=posting;this.orders=orders;}
 public List<SalesLinkRow> refresh(String site){
  var rows=links.refresh(site);
  if(!SecurityUtils.hasPermi("noon:sales:order:deliver")) return rows;
  List<SalesLinkRow> result=new ArrayList<>();
  for(var row:rows){
   if(!"READY_FOR_FIFO".equals(row.decision()) && !"NO_ORDER_LINK".equals(row.decision())){result.add(row);continue;}
   if("NO_ORDER_LINK".equals(row.decision()) && !SecurityUtils.hasPermi("noon:sales:order:import")){result.add(new SalesLinkRow(row.siteCode(),row.itemNr(),"NEEDS_REVIEW","缺少销售导入权限，未扣库存"));continue;}
   try {if("NO_ORDER_LINK".equals(row.decision())) orders.create(row.siteCode(),row.itemNr());var posted=posting.post(row.siteCode(),row.itemNr());result.add(new SalesLinkRow(row.siteCode(),row.itemNr(),"POSTED",posted.replayed()?"已扣减，未重复处理":"已送达，已扣减一件库存"));}
   catch(IllegalArgumentException e){result.add(new SalesLinkRow(row.siteCode(),row.itemNr(),"NEEDS_REVIEW",e.getMessage()));}
  }
  return result;
 }
}
