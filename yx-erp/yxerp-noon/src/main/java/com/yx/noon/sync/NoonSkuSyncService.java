package com.yx.noon.sync;

import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;

/**
 * Noon → 本地 SKU/Partner SKU 同步编排。支持 AE 和 SA；先读取平台清单与 Offer，
 * 再在事务内写入共用商品、站点映射和 Offer。
 */
@Service
public class NoonSkuSyncService
{
    private final NoonCatalogClient client;
    private final NoonSkuSyncWriter writer;
    private volatile Progress progress = new Progress(false, "IDLE", 0, 0);
    public record Progress(boolean running, String phase, int read, int total) {}
    public Progress progress() { return progress; }
    private synchronized void begin() {
        if (progress.running()) throw new IllegalStateException("商品同步正在进行，请等待完成");
        progress = new Progress(true, "CONNECTING", 0, 0);
    }

    public NoonSkuSyncService(NoonCatalogClient client, NoonSkuSyncWriter writer)
    {
        this.client = client;
        this.writer = writer;
    }

    public NoonSkuSyncResult sync(String siteCode)
    {
        String site = siteCode == null || siteCode.isBlank() ? "AE" : siteCode.trim().toUpperCase(Locale.ROOT);
        if (!java.util.Set.of("AE", "SA").contains(site))
            throw new IllegalArgumentException("商品同步仅支持 AE 和 SA 站点");

        begin();
        try
        {
            List<NoonOfferInfo> offers = client.listCatalog(site,
                    (read, total) -> progress = new Progress(true, "READING", read, total));
            if (offers.isEmpty())
            {
                progress = new Progress(false, "DONE", 0, 0);
                return NoonSkuSyncResult.empty(site, "Noon 商品目录为空，未写入任何数据");
            }
            progress = new Progress(true, "SAVING", offers.size(), offers.size());
            NoonSkuSyncWriter.Counters counters = writer.persist(site, offers);
            progress = new Progress(false, "DONE", offers.size(), offers.size());
            return new NoonSkuSyncResult(site, offers.size(), offers.size(),
                    counters.skuCreated(), counters.skuUpdated(), counters.mappingCreated(), counters.mappingUpdated(),
                    0, 0, "商品目录同步完成");
        }
        catch (RuntimeException e)
        {
            Progress last = progress;
            progress = new Progress(false, "FAILED", last.read(), last.total());
            throw e;
        }
    }
}
