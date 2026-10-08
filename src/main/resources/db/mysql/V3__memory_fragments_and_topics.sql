-- MySQL 8.4 LTS; all DATETIME(6) columns are stored in UTC.
CREATE TABLE fragments (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, body MEDIUMTEXT NOT NULL,
 occurred_on DATE, date_precision VARCHAR(10) NOT NULL,
 version BIGINT DEFAULT 0 NOT NULL, submission_key VARCHAR(36) NOT NULL,
 converted_entry_id VARCHAR(36), conversion_key VARCHAR(36), deleted_at DATETIME(6),
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 updated_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 CONSTRAINT uq_fragment_submission UNIQUE(owner,submission_key),
 CONSTRAINT uq_fragment_owner_id UNIQUE(owner,id),
 CONSTRAINT uq_fragment_conversion_key UNIQUE(owner,conversion_key),
 CONSTRAINT uq_fragment_converted_entry UNIQUE(owner,converted_entry_id),
 CONSTRAINT ck_fragment_conversion CHECK ((converted_entry_id IS NULL AND conversion_key IS NULL) OR (converted_entry_id IS NOT NULL AND conversion_key IS NOT NULL)),
 CONSTRAINT ck_fragment_version CHECK (version>=0),
 CONSTRAINT fk_fragment_entry_owner FOREIGN KEY(owner,converted_entry_id) REFERENCES entries(owner,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE INDEX fragment_owner_date ON fragments(owner,deleted_at,created_at);
CREATE TABLE fragment_photos (
 id VARCHAR(36) PRIMARY KEY, fragment_id VARCHAR(36) NOT NULL,
 content_type VARCHAR(30) NOT NULL, image_data MEDIUMBLOB NOT NULL,
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 CONSTRAINT fk_fragment_photo FOREIGN KEY(fragment_id) REFERENCES fragments(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE INDEX fragment_photo_fragment ON fragment_photos(fragment_id);
CREATE TABLE topics (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, title VARCHAR(120) NOT NULL,
 description MEDIUMTEXT NOT NULL, version BIGINT DEFAULT 0 NOT NULL, submission_key VARCHAR(36) NOT NULL,
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 updated_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 CONSTRAINT uq_topic_submission UNIQUE(owner,submission_key),
 CONSTRAINT uq_topic_owner_id UNIQUE(owner,id),
 CONSTRAINT ck_topic_version CHECK (version>=0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE INDEX topic_owner ON topics(owner,updated_at);
CREATE TABLE topic_entries (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL,
 topic_id VARCHAR(36) NOT NULL, entry_id VARCHAR(36) NOT NULL, position_index INT NOT NULL,
 CONSTRAINT uq_topic_entry UNIQUE(topic_id,entry_id),
 CONSTRAINT uq_topic_position UNIQUE(topic_id,position_index),
 CONSTRAINT ck_topic_position CHECK (position_index>=0 AND position_index<200),
 CONSTRAINT fk_topic_entry_topic_owner FOREIGN KEY(owner,topic_id) REFERENCES topics(owner,id),
 CONSTRAINT fk_topic_entry_entry_owner FOREIGN KEY(owner,entry_id) REFERENCES entries(owner,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE INDEX topic_entry_owner ON topic_entries(owner,entry_id);
