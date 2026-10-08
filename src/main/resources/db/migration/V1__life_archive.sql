CREATE TABLE users (username VARCHAR(80) PRIMARY KEY, password_hash VARCHAR(100) NOT NULL, created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL);
CREATE TABLE stages (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, title VARCHAR(80) NOT NULL,
 summary CLOB NOT NULL, start_year INT, end_year INT, ongoing BOOLEAN DEFAULT FALSE NOT NULL,
 version BIGINT DEFAULT 0 NOT NULL, submission_key VARCHAR(36) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
 CONSTRAINT uq_stage_submission UNIQUE(owner,submission_key)
);
CREATE INDEX stage_owner ON stages(owner,start_year);
CREATE TABLE entries (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL, stage_id VARCHAR(36) REFERENCES stages(id),
 title VARCHAR(120) NOT NULL, body CLOB NOT NULL, feelings CLOB NOT NULL,
 occurred_on DATE, date_precision VARCHAR(10) NOT NULL, category VARCHAR(20) NOT NULL,
 mood VARCHAR(60) NOT NULL, place VARCHAR(160) NOT NULL, tags VARCHAR(300) NOT NULL,
 highlight BOOLEAN DEFAULT FALSE NOT NULL, version BIGINT DEFAULT 0 NOT NULL,
 submission_key VARCHAR(36) NOT NULL, deleted_at TIMESTAMP WITH TIME ZONE,
 created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
 updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
 CONSTRAINT uq_entry_submission UNIQUE(owner,submission_key)
);
CREATE INDEX entry_owner_date ON entries(owner,deleted_at,occurred_on);
CREATE INDEX entry_stage ON entries(stage_id);
CREATE TABLE reflections (
 id VARCHAR(36) PRIMARY KEY, owner VARCHAR(80) NOT NULL,
 stage_id VARCHAR(36) REFERENCES stages(id), entry_id VARCHAR(36) REFERENCES entries(id),
 body CLOB NOT NULL, submission_key VARCHAR(36) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
 CONSTRAINT reflection_target CHECK ((stage_id IS NULL AND entry_id IS NOT NULL) OR (stage_id IS NOT NULL AND entry_id IS NULL)),
 CONSTRAINT uq_reflection_submission UNIQUE(owner,submission_key)
);
CREATE INDEX reflection_stage ON reflections(owner,stage_id,created_at);
CREATE INDEX reflection_entry ON reflections(owner,entry_id,created_at);
CREATE TABLE photos (
 id VARCHAR(36) PRIMARY KEY, entry_id VARCHAR(36) NOT NULL REFERENCES entries(id),
 content_type VARCHAR(30) NOT NULL, image_data BLOB NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL
);
CREATE INDEX photo_entry ON photos(entry_id);
