-- 允许审计普通仓库的删除；不改变现有仓库数据。
ALTER TABLE noon_m2_audit_log DROP CHECK chk_m2_audit_action,
  ADD CONSTRAINT chk_m2_audit_action CHECK (action IN ('INSERT','UPDATE','STATUS','DELETE'));
