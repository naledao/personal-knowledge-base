CREATE TABLE es_history_import_progress (
    id TINYINT NOT NULL PRIMARY KEY COMMENT '固定为1',
    job_id CHAR(36) NOT NULL,
    state VARCHAR(16) NOT NULL,
    total INT NULL,
    processed INT NOT NULL DEFAULT 0,
    succeeded INT NOT NULL DEFAULT 0,
    failed INT NOT NULL DEFAULT 0,
    tasks_ahead INT NOT NULL DEFAULT 0,
    failed_ids VARCHAR(255) NULL,
    error_message VARCHAR(500) NULL,
    submitted_at DATETIME(3) NOT NULL,
    started_at DATETIME(3) NULL,
    finished_at DATETIME(3) NULL,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    CHECK (id = 1)
) COMMENT 'ES历史导入最近一次进度';
