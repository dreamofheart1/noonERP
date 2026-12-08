package com.yx.noon.sync;
import java.util.Map;
/** 每个异常 Partner SKU 的依据为 PLATFORM（平台正常收货）或 SHIPPED（系统发运数）。 */
public record PlatformAsnReviewInput(String siteCode,String platformAsnNr,Map<String,String> decisions) {}
