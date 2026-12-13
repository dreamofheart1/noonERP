-- 供应商删除需要保留删除前审计快照。MySQL 8.0；执行前确认已有约束名称。
ALTER TABLE noon_m3_audit_log DROP CHECK chk_m3_audit_action,
  ADD CONSTRAINT chk_m3_audit_action CHECK (action IN ('INSERT','UPDATE','STATUS','RECEIVE','DELETE'));
