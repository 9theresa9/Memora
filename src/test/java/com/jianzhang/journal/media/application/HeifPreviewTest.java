package com.jianzhang.journal.media.application;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.assertThat;

class HeifPreviewTest {
    @Test void rejectsUnknownBrandsAvifAndImageSequences() {
        assertThat(HeifPreview.candidate(new byte[32])).isFalse();
        byte[] avif=ByteBuffer.allocate(24).putInt(24).put("ftypavif".getBytes()).putInt(0).put("mif1avif".getBytes()).array();
        assertThat(HeifPreview.candidate(avif)).isFalse();
        byte[] sequence=ByteBuffer.allocate(24).putInt(24).put("ftypmsf1".getBytes()).putInt(0).put("mif1hevc".getBytes()).array();
        assertThat(HeifPreview.candidate(sequence)).isFalse();
    }

    @Test @EnabledIfEnvironmentVariable(named="JOURNAL_HEIF_TEST_FILE",matches=".+")
    void recognizesIPhoneOriginal() throws Exception {
        byte[] bytes=Files.readAllBytes(Path.of(System.getenv("JOURNAL_HEIF_TEST_FILE")));
        assertThat(HeifPreview.candidate(bytes)).isTrue();
    }
}
