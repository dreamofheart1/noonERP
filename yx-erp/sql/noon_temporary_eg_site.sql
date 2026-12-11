-- 临时埃及站点用于仓库创建/删除测试；不代表 Noon 埃及业务接口已接入。
ALTER TABLE md_site DROP CHECK chk_site_code,
  ADD CONSTRAINT chk_site_code CHECK (site_code IN ('AE','SA','EG'));
