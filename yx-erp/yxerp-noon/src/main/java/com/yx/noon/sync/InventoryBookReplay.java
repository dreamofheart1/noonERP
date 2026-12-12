package com.yx.noon.sync;

import java.time.Instant;
import java.util.*;

/** 单个账本初始化的纯计算逻辑；不修改任何库存。 */
public final class InventoryBookReplay {
    private InventoryBookReplay() {}
    public record Event(String type, String id, String sku, int change, Instant occurredAt) {}
    public record Result(Map<String, Integer> quantities, List<Event> events) {
        public int applied() { return events.size(); }
    }

    /** 包含截止时间，排除起始快照时刻及之前的事件。 */
    public static Result calculate(Map<String, Integer> opening, Instant start, Instant end, List<Event> events) {
        if (opening == null || end == null || events == null || (start != null && start.isAfter(end)))
            throw new IllegalArgumentException("账本计算范围无效");
        Map<String, Integer> quantities = new HashMap<>(opening);
        Map<List<String>, Event> seen = new HashMap<>();
        List<Event> applied = new ArrayList<>();
        for (Event event : events) {
            if (event == null || event.type() == null || event.type().isBlank() || event.id() == null
                    || event.id().isBlank() || event.sku() == null || event.sku().isBlank() || event.occurredAt() == null)
                throw new IllegalArgumentException("库存事件缺少必要信息");
            if ((start != null && !event.occurredAt().isAfter(start)) || event.occurredAt().isAfter(end)) continue;
            Event previous = seen.putIfAbsent(List.of(event.type(), event.id()), event);
            if (previous != null) {
                if (!previous.equals(event)) throw new IllegalArgumentException("相同来源事件内容不一致，需核对");
                continue;
            }
            quantities.merge(event.sku(), event.change(), Math::addExact);
            applied.add(event);
        }
        return new Result(Map.copyOf(quantities), List.copyOf(applied));
    }
}
