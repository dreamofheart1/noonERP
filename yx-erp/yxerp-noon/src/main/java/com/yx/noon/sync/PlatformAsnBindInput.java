package com.yx.noon.sync;
public record PlatformAsnBindInput(String siteCode, String platformAsnNr, Long firstLegId,
                                   Long existingAsnId, String warehouseCode, String requestId) {}
