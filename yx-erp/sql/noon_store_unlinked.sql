-- 允许新店铺在完成 Noon 认证之前独立创建。保留已有绑定。
ALTER TABLE md_store MODIFY COLUMN partner_id BIGINT NULL COMMENT 'md_partner_account.id；未认证时为空';
