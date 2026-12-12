-- MySQL 8.0.35。允许库存余额记录计算出的负数，其他库存状态仍不得为负。
ALTER TABLE inv_stock_ledger DROP CHECK chk_ledger_qty;
ALTER TABLE inv_stock_ledger ADD CONSTRAINT chk_ledger_qty
  CHECK (qty_in_transit >= 0 AND qty_reserved >= 0 AND qty_unsellable >= 0);
