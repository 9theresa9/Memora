package com.jianzhang.journal;

import com.jianzhang.journal.media.port.PhotoStorage;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

/** Checks compiled dependencies, including method bodies, using the project's required JDK. */
class ArchitectureBoundaryTest {
    @Test void mediaPortsDependOnlyOnTheJdkAndOtherMediaPorts() throws Exception {
        Path port = Path.of("target/classes/com/jianzhang/journal/media/port");
        assertThat(port.resolve("PhotoUpload.class")).exists();
        assertThat(port.resolve("PhotoStorage.class")).exists();
        Path jdeps = Path.of(System.getProperty("java.home"), "bin",
            System.getProperty("os.name").startsWith("Windows") ? "jdeps.exe" : "jdeps");
        var process = new ProcessBuilder(jdeps.toString(), "--ignore-missing-deps", "-recursive",
            "-filter:none", "-verbose:class", port.toString()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor()).as(output).isZero();
        long dependencies = 0;
        for (String line : output.lines().toList()) {
            String[] edge = line.trim().split("\\s+->\\s+", 2);
            if (edge.length == 2 && edge[0].startsWith("com.jianzhang.journal.media.port.")) {
                dependencies++;
                String target = edge[1].split("\\s+")[0];
                assertThat(target.startsWith("java.lang.") || target.startsWith("java.io.")
                    || target.startsWith("java.nio.file.")
                    || target.startsWith("com.jianzhang.journal.media.port."))
                    .as("Media port dependency: %s", line).isTrue();
            }
        }
        assertThat(dependencies).as("jdeps must inspect actual class dependencies").isPositive();
    }

    @Test void archiveModelsExistAndDependOnlyOnJavaAndTheirDomain() throws Exception {
        Path domain = Path.of("target/classes/com/jianzhang/journal/archive/domain");
        assertThat(domain.resolve("ArchiveModels.class")).exists();
        Path jdeps = Path.of(System.getProperty("java.home"), "bin",
            System.getProperty("os.name").startsWith("Windows") ? "jdeps.exe" : "jdeps");
        var process = new ProcessBuilder(jdeps.toString(), "--ignore-missing-deps", "-recursive",
            "-filter:none", "-verbose:class", domain.toString()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor()).as(output).isZero();
        long dependencies = 0;
        for (String line : output.lines().toList()) {
            String[] edge = line.trim().split("\\s+->\\s+", 2);
            if (edge.length == 2 && edge[0].startsWith("com.jianzhang.journal.archive.domain.")) {
                dependencies++;
                String target = edge[1].split("\\s+")[0];
                assertThat(target.startsWith("java.") || target.startsWith("com.jianzhang.journal.archive.domain."))
                    .as("Pure archive domain dependency: %s", line).isTrue();
            }
        }
        assertThat(dependencies).as("jdeps must inspect actual class dependencies").isPositive();
    }
}
