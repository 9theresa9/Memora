package com.jianzhang.journal.backup;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class SnapshotSchemaTest {
    @Test void legacyPhotoColumnsKeepTheirOriginalOrder() {
        assertThat(SnapshotSchema.V1_TABLES.stream().filter(t->t.name().equals("photos")).findFirst().orElseThrow().names()).isEqualTo("id,entry_id,content_type,image_data,created_at");
        assertThat(SnapshotSchema.V2_TABLES.stream().filter(t->t.name().equals("fragment_photos")).findFirst().orElseThrow().names()).isEqualTo("id,fragment_id,content_type,image_data,created_at");
    }
}
