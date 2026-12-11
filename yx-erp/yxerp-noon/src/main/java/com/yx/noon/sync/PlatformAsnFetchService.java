package com.yx.noon.sync;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 拉取平台 ASN 明细仅保存快照，不触发收货或库存过账。 */
@Service
public class PlatformAsnFetchService {
 private final PlatformAsnLinkService links;
 public PlatformAsnFetchService(PlatformAsnLinkService links){this.links=links;}
 public Map<String,Object> fetch(String site,String nr){
  return links.fetch(site,nr);
 }
}
