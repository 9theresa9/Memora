-- MySQL 8.4 LTS; generation times are UTC. This is not a backup-delivery log.
CREATE TABLE export_generations (
 id VARCHAR(36) PRIMARY KEY,
 owner VARCHAR(80) NOT NULL,
 generated_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL,
 byte_count BIGINT NOT NULL,
 CONSTRAINT ck_export_generation_bytes CHECK (byte_count>=0),
 INDEX export_generation_owner(owner,generated_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
