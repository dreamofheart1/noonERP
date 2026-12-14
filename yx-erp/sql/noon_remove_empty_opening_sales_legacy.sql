-- MySQL 8.0：清理无业务源码引用的旧期初审计和旧销售关联表。
-- 先核对目标数据库、外部依赖及历史数据，暂停相关写入；表非空或有外键依赖时停止。
-- DDL 会隐式提交，不能依靠事务回滚；请勿将一个环境的检查结果用于其他环境。
-- 若上次检查失败后中断，先清除上次遗留的同名迁移过程，以便核对后重试。
DROP PROCEDURE IF EXISTS noon_remove_empty_opening_sales_legacy;
DELIMITER $$
CREATE PROCEDURE noon_remove_empty_opening_sales_legacy()
BEGIN
  DECLARE opening_count BIGINT DEFAULT 0;
  DECLARE sales_count BIGINT DEFAULT 0;

  IF DATABASE() IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='请先选择目标数据库';
  END IF;

  IF EXISTS (SELECT 1 FROM information_schema.tables
             WHERE table_schema=DATABASE() AND table_name='noon_opening_audit' AND table_type='BASE TABLE') THEN
    SELECT COUNT(*) INTO opening_count FROM noon_opening_audit;
  END IF;
  IF EXISTS (SELECT 1 FROM information_schema.tables
             WHERE table_schema=DATABASE() AND table_name='noon_sales_link' AND table_type='BASE TABLE') THEN
    SELECT COUNT(*) INTO sales_count FROM noon_sales_link;
  END IF;
  IF opening_count > 0 OR sales_count > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='旧表不为空，停止删除并核对历史数据';
  END IF;

  IF EXISTS (SELECT 1 FROM information_schema.KEY_COLUMN_USAGE
             WHERE referenced_table_schema=DATABASE()
               AND referenced_table_name IN ('noon_opening_audit','noon_sales_link')) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='旧表仍被外键引用，请先核对依赖';
  END IF;

  DROP TABLE IF EXISTS noon_opening_audit, noon_sales_link;
END$$
DELIMITER ;
CALL noon_remove_empty_opening_sales_legacy();
DROP PROCEDURE noon_remove_empty_opening_sales_legacy;
