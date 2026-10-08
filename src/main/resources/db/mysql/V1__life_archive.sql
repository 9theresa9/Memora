-- MySQL 8.4 LTS. Independent from the unchanged H2 V1/V2 migration history.
-- All DATETIME(6) values are UTC; every JDBC connection sets session time_zone=UTC.
CREATE TABLE users (
 username VARCHAR(80) PRIMARY KEY, password_hash VARCHAR(100) NOT NULL,
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE stages (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, title VARCHAR(80) NOT NULL,
 summary TEXT NOT NULL, start_year INT, end_year INT, ongoing BOOLEAN DEFAULT FALSE NOT NULL,
 version BIGINT DEFAULT 0 NOT NULL, submission_key VARCHAR(36) NOT NULL,
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 CONSTRAINT uq_stage_submission UNIQUE(owner,submission_key),
 CONSTRAINT uq_stage_owner_id UNIQUE(owner,id),
 INDEX stage_owner(owner,start_year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE entries (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, stage_id VARCHAR(36),
 title VARCHAR(120) NOT NULL, body MEDIUMTEXT NOT NULL, feelings MEDIUMTEXT NOT NULL,
 occurred_on DATE, date_precision VARCHAR(10) NOT NULL, category VARCHAR(20) NOT NULL,
 mood VARCHAR(60) NOT NULL, place VARCHAR(160) NOT NULL, tags VARCHAR(300) NOT NULL,
 highlight BOOLEAN DEFAULT FALSE NOT NULL, version BIGINT DEFAULT 0 NOT NULL,
 submission_key VARCHAR(36) NOT NULL, deleted_at DATETIME(6),
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 updated_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 CONSTRAINT uq_entry_submission UNIQUE(owner,submission_key),
 CONSTRAINT uq_entry_owner_id UNIQUE(owner,id),
 CONSTRAINT fk_entry_stage_owner FOREIGN KEY(owner,stage_id) REFERENCES stages(owner,id),
 INDEX entry_owner_date(owner,deleted_at,occurred_on), INDEX entry_stage(stage_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE reflections (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, stage_id VARCHAR(36), entry_id VARCHAR(36),
 body MEDIUMTEXT NOT NULL, submission_key VARCHAR(36) NOT NULL,
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 CONSTRAINT reflection_target CHECK ((stage_id IS NULL AND entry_id IS NOT NULL) OR (stage_id IS NOT NULL AND entry_id IS NULL)),
 CONSTRAINT uq_reflection_submission UNIQUE(owner,submission_key),
 CONSTRAINT fk_reflection_stage_owner FOREIGN KEY(owner,stage_id) REFERENCES stages(owner,id),
 CONSTRAINT fk_reflection_entry_owner FOREIGN KEY(owner,entry_id) REFERENCES entries(owner,id),
 INDEX reflection_stage(owner,stage_id,created_at), INDEX reflection_entry(owner,entry_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE photos (
 id VARCHAR(36) PRIMARY KEY, entry_id VARCHAR(36) NOT NULL,
 content_type VARCHAR(30) NOT NULL, image_data MEDIUMBLOB NOT NULL,
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 CONSTRAINT fk_photo_entry FOREIGN KEY(entry_id) REFERENCES entries(id), INDEX photo_entry(entry_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE submission_lock (id INT PRIMARY KEY) ENGINE=InnoDB;
INSERT INTO submission_lock(id) VALUES(1);
