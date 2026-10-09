CREATE TABLE photo_assets (
 id VARCHAR(36) PRIMARY KEY,
 content_type VARCHAR(30) NOT NULL,
 byte_length BIGINT NOT NULL CHECK(byte_length BETWEEN 1 AND 8388608),
 sha256 VARCHAR(64) NOT NULL,
 thumbnail_length BIGINT NOT NULL CHECK(thumbnail_length BETWEEN 1 AND 8388608),
 thumbnail_sha256 VARCHAR(64) NOT NULL,
 created_at DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
ALTER TABLE photos MODIFY COLUMN image_data MEDIUMBLOB NULL;
ALTER TABLE photos ADD COLUMN asset_id VARCHAR(36), ADD COLUMN deleted_at DATETIME(6),
 ADD CONSTRAINT fk_photo_asset FOREIGN KEY(asset_id) REFERENCES photo_assets(id),
 ADD CONSTRAINT photo_has_bytes CHECK(image_data IS NOT NULL OR asset_id IS NOT NULL);
ALTER TABLE fragment_photos MODIFY COLUMN image_data MEDIUMBLOB NULL;
ALTER TABLE fragment_photos ADD COLUMN asset_id VARCHAR(36), ADD COLUMN deleted_at DATETIME(6),
 ADD CONSTRAINT fk_fragment_photo_asset FOREIGN KEY(asset_id) REFERENCES photo_assets(id),
 ADD CONSTRAINT fragment_photo_has_bytes CHECK(image_data IS NOT NULL OR asset_id IS NOT NULL);
