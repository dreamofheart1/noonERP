CREATE TABLE IF NOT EXISTS log_first_leg_packing (
 first_leg_id BIGINT PRIMARY KEY COMMENT '头程单ID',
 revision INT NOT NULL COMMENT '装箱版本',
 boxes LONGTEXT NOT NULL COMMENT '箱号、重量、尺寸及采购行分配 JSON',
 updated_by BIGINT NOT NULL COMMENT '最后编辑人',
 updated_at DATETIME(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
 CONSTRAINT fk_packing_first_leg FOREIGN KEY(first_leg_id) REFERENCES log_first_leg(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='头程装箱明细';
