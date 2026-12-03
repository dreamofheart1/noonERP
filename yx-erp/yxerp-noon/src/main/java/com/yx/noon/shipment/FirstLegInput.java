package com.yx.noon.shipment;
import java.math.BigDecimal;
import java.util.List;
public record FirstLegInput(String siteCode, List<Long> poIds, BigDecimal freightAmount,
                            String currency, String carrier, String trackingNo, String remark) {}
