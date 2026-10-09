CREATE TABLE photo_assets (
 id VARCHAR(36) PRIMARY KEY,
 content_type VARCHAR(30) NOT NULL,
 byte_length BIGINT NOT NULL CHECK(byte_length BETWEEN 1 AND 8388608),
 sha256 VARCHAR(64) NOT NULL,
 thumbnail_length BIGINT NOT NULL CHECK(thumbnail_length BETWEEN 1 AND 8388608),
 thumbnail_sha256 VARCHAR(64) NOT NULL,
 created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP NOT NULL
);
ALTER TABLE photos ALTER COLUMN image_data DROP NOT NULL;
ALTER TABLE photos ADD COLUMN asset_id VARCHAR(36);
ALTER TABLE photos ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE photos ADD CONSTRAINT fk_photo_asset FOREIGN KEY(asset_id) REFERENCES photo_assets(id);
ALTER TABLE photos ADD CONSTRAINT photo_has_bytes CHECK(image_data IS NOT NULL OR asset_id IS NOT NULL);
ALTER TABLE fragment_photos ALTER COLUMN image_data DROP NOT NULL;
ALTER TABLE fragment_photos ADD COLUMN asset_id VARCHAR(36);
ALTER TABLE fragment_photos ADD COLUMN deleted_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE fragment_photos ADD CONSTRAINT fk_fragment_photo_asset FOREIGN KEY(asset_id) REFERENCES photo_assets(id);
ALTER TABLE fragment_photos ADD CONSTRAINT fragment_photo_has_bytes CHECK(image_data IS NOT NULL OR asset_id IS NOT NULL);
