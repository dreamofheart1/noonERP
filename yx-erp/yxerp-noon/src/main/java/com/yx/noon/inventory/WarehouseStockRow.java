package com.yx.noon.inventory;
/** 一个仓库内一个商品的系统库存。 */
public record WarehouseStockRow(Long skuId, String skuCode, String nameEn, String nameAr, String imageUrl,
                                Integer qtyAvailable, Integer qtyInTransit, Integer qtyReserved, Integer qtyUnsellable) {}
