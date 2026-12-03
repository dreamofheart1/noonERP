-- 订单币种下的实付金额，历史订单为空，不改变商品成本。
ALTER TABLE pur_order ADD COLUMN paid_amount DECIMAL(18,2) NULL COMMENT '采购单实际支付金额，订单币种';
