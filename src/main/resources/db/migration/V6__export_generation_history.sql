CREATE TABLE export_generations (
 id VARCHAR(36) PRIMARY KEY,
 owner VARCHAR(80) NOT NULL,
 generated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL,
 byte_count BIGINT NOT NULL,
 CONSTRAINT ck_export_generation_bytes CHECK (byte_count>=0)
);
CREATE INDEX export_generation_owner ON export_generations(owner,generated_at,id);
