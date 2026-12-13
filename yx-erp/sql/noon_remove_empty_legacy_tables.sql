-- MySQL 8.0。仅允许删除空表；执行前仍需备份结构并核对外部依赖。
-- 正式环境须单独核对并授权，不能沿用开发库的空表结论。
DELIMITER $$
CREATE PROCEDURE noon_remove_empty_legacy_tables()
BEGIN
  DECLARE evidence_count BIGINT DEFAULT 0;
  DECLARE reconcile_count BIGINT DEFAULT 0;
  IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='noon_return_evidence') THEN
    SELECT COUNT(*) INTO evidence_count FROM noon_return_evidence;
  END IF;
  IF EXISTS (SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='noon_reconcile_snapshot') THEN
    SELECT COUNT(*) INTO reconcile_count FROM noon_reconcile_snapshot;
  END IF;
  IF evidence_count > 0 OR reconcile_count > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='旧表不为空，停止删除并核对历史数据';
  END IF;
  DROP TABLE IF EXISTS noon_return_evidence;
  DROP TABLE IF EXISTS noon_reconcile_snapshot;
END$$
DELIMITER ;
CALL noon_remove_empty_legacy_tables();
DROP PROCEDURE noon_remove_empty_legacy_tables;
