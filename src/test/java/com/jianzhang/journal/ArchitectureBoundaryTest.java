package com.jianzhang.journal;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Checks compiled dependencies, including method bodies, using the project's required JDK. */
class ArchitectureBoundaryTest {
    @Test void onlyTheApplicationEntryPointLivesInTheRootPackage() throws Exception {
        Path root = Path.of("src/main/java/com/jianzhang/journal");
        try (var sources = Files.list(root)) {
            assertThat(sources.map(path -> path.getFileName().toString())
                .filter(name -> name.endsWith(".java"))).containsExactly("JournalApplication.java");
        }
    }

    @Test void mediaPortsDependOnlyOnTheJdkAndOtherMediaPorts() throws Exception {
        Path port = Path.of("target/classes/com/jianzhang/journal/media/port");
        assertThat(port.resolve("PhotoUpload.class")).exists();
        assertThat(port.resolve("PhotoStorage.class")).exists();
        String output = dependenciesOf(port);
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
        assertArchiveDependencies(domain);
    }

    @Test void archiveReadPortHasNoPersistenceFrameworkOrWebDependencies() throws Exception {
        Path port=Path.of("target/classes/com/jianzhang/journal/archive/port");
        assertThat(port.resolve("ArchiveReadRepository.class")).exists();
        assertThat(port.resolve("ArchiveOverviewQueries.class")).exists();
        assertArchiveDependencies(port,"com.jianzhang.journal.archive.port.");
    }

    @Test void archiveGateRejectsCompiledStandardJdbcDependencies(@TempDir Path directory) throws Exception {
        Path source = directory.resolve("JdbcDependencyFixture.java");
        for (String dependency : new String[]{"java.sql.Connection", "javax.sql.DataSource"}) {
            Files.writeString(source, "package com.jianzhang.journal.archive.domain; "
                + "class JdbcDependencyFixture { Object dependency(){return " + dependency + ".class;} }");
            assertThat(ToolProvider.getSystemJavaCompiler().run(null, null, null,
                "-d", directory.toString(), source.toString())).isZero();
            assertThatThrownBy(() -> assertArchiveDependencies(directory))
                .isInstanceOf(AssertionError.class).hasMessageContaining(dependency);
        }
    }

    @Test void applicationLayersDoNotDependOnWebAdapters() throws Exception {
        for (String module : new String[]{"archive", "media"}) {
            Path application = Path.of("target/classes/com/jianzhang/journal", module, "application");
            String dependencies = dependenciesOf(application);
            assertThat(dependencies).as("Compiled %s upload path", module)
                .contains("com.jianzhang.journal.media.port.PhotoUpload")
                .doesNotContain(".adapter.web.", "org.springframework.web.", "jakarta.servlet.");
        }
    }

    private static String dependenciesOf(Path directory) throws Exception {
        Path jdeps = Path.of(System.getProperty("java.home"), "bin",
            System.getProperty("os.name").startsWith("Windows") ? "jdeps.exe" : "jdeps");
        var process = new ProcessBuilder(jdeps.toString(), "--ignore-missing-deps", "-recursive",
            "-filter:none", "-verbose:class", directory.toString()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor()).as(output).isZero();
        return output;
    }

    private static void assertArchiveDependencies(Path domain) throws Exception {
        assertArchiveDependencies(domain,"com.jianzhang.journal.archive.domain.");
    }

    private static void assertArchiveDependencies(Path domain,String prefix) throws Exception {
        String output = dependenciesOf(domain);
        long dependencies = 0;
        for (String line : output.lines().toList()) {
            String[] edge = line.trim().split("\\s+->\\s+", 2);
            if (edge.length == 2 && edge[0].startsWith(prefix)) {
                dependencies++;
                String target = edge[1].split("\\s+")[0];
                assertThat(target.startsWith("java.lang.") || target.startsWith("java.time.")
                    || target.startsWith("java.util.") || target.startsWith("com.jianzhang.journal.archive.domain.")
                    || target.startsWith("com.jianzhang.journal.archive.port."))
                    .as("Pure archive domain dependency: %s", line).isTrue();
            }
        }
        assertThat(dependencies).as("jdeps must inspect actual class dependencies").isPositive();
    }
}
