-- 北京时间每日执行；仅新增缺失任务，不覆盖已有任务设置。0=启用，1=禁止并发。
-- 商品默认仅配置 AE 定时任务，SA 可手动同步；ASN 在列表同步后处理已绑定且未入账的已到货单。
INSERT INTO sys_job(job_name,job_group,invoke_target,cron_expression,misfire_policy,concurrent,status,create_by,create_time,remark)
SELECT 'Noon AE商品同步','DEFAULT','noonSkuSyncTask.syncAe()','0 0 3 * * ?','3','1','0','system',NOW(),'每日同步 AE 商品目录'
WHERE NOT EXISTS (SELECT 1 FROM sys_job WHERE invoke_target='noonSkuSyncTask.syncAe()');
INSERT INTO sys_job(job_name,job_group,invoke_target,cron_expression,misfire_policy,concurrent,status,create_by,create_time,remark)
SELECT 'Noon AE库存快照','DEFAULT','noonSellerLabTask.syncFbnAe()','0 30 3 * * ?','3','1','0','system',NOW(),'每日同步 AE 官方库存快照'
WHERE NOT EXISTS (SELECT 1 FROM sys_job WHERE invoke_target='noonSellerLabTask.syncFbnAe()');
INSERT INTO sys_job(job_name,job_group,invoke_target,cron_expression,misfire_policy,concurrent,status,create_by,create_time,remark)
SELECT 'Noon SA库存快照','DEFAULT','noonSellerLabTask.syncFbnSa()','0 45 3 * * ?','3','1','0','system',NOW(),'每日同步 SA 官方库存快照'
WHERE NOT EXISTS (SELECT 1 FROM sys_job WHERE invoke_target='noonSellerLabTask.syncFbnSa()');
INSERT INTO sys_job(job_name,job_group,invoke_target,cron_expression,misfire_policy,concurrent,status,create_by,create_time,remark)
SELECT 'Noon AE ASN同步','DEFAULT','noonSellerLabTask.syncAsnAe()','0 0 4 * * ?','3','1','0','system',NOW(),'同步 ASN 列表并处理已绑定待入账单据'
WHERE NOT EXISTS (SELECT 1 FROM sys_job WHERE invoke_target='noonSellerLabTask.syncAsnAe()');
INSERT INTO sys_job(job_name,job_group,invoke_target,cron_expression,misfire_policy,concurrent,status,create_by,create_time,remark)
SELECT 'Noon SA ASN同步','DEFAULT','noonSellerLabTask.syncAsnSa()','0 30 4 * * ?','3','1','0','system',NOW(),'同步 ASN 列表并处理已绑定待入账单据'
WHERE NOT EXISTS (SELECT 1 FROM sys_job WHERE invoke_target='noonSellerLabTask.syncAsnSa()');
INSERT INTO sys_job(job_name,job_group,invoke_target,cron_expression,misfire_policy,concurrent,status,create_by,create_time,remark)
SELECT 'Noon AE销售同步','DEFAULT','noonSellerLabTask.syncSalesRecentAe()','0 0 5 * * ?','3','1','0','system',NOW(),'每日同步近14天销售并处理符合条件的送达'
WHERE NOT EXISTS (SELECT 1 FROM sys_job WHERE invoke_target='noonSellerLabTask.syncSalesRecentAe()');
INSERT INTO sys_job(job_name,job_group,invoke_target,cron_expression,misfire_policy,concurrent,status,create_by,create_time,remark)
SELECT 'Noon SA销售同步','DEFAULT','noonSellerLabTask.syncSalesRecentSa()','0 30 5 * * ?','3','1','0','system',NOW(),'每日同步近14天销售并处理符合条件的送达'
WHERE NOT EXISTS (SELECT 1 FROM sys_job WHERE invoke_target='noonSellerLabTask.syncSalesRecentSa()');
