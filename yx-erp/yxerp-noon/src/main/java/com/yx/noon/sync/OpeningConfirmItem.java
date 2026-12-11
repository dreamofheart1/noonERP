package com.yx.noon.sync;
import java.math.BigDecimal;
/** 一条待确认的期初建议。 */
public record OpeningConfirmItem(String partnerSku, Integer expectedCurrentSaleable, Integer expectedCurrentNonSaleable,
                                 int targetSaleable, int targetNonSaleable, BigDecimal unitCostCny) {}
