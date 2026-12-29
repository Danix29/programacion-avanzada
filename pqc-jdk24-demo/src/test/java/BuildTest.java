import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuildTest {
    @TempDir Path root;

    private Path jdk(String name, String version) throws Exception {
        Path home = Files.createDirectories(root.resolve(name));
        Files.writeString(home.resolve("release"), "IMPLEMENTOR=\"x\"\nJAVA_VERSION=\"" + version + "\"\n");
        Files.createDirectories(home.resolve("bin"));
        Files.createFile(home.resolve("bin").resolve("javac"));
        return home;
    }

    @Test
    void parsesModernLegacyAndEarlyAccessVersions() {
        assertEquals(25, Build.featureVersion("25.0.5.1"));
        assertEquals(24, Build.featureVersion("24"));
        assertEquals(26, Build.featureVersion("26-ea"));
        assertEquals(8, Build.featureVersion("1.8.0_402"));
        assertEquals(0, Build.featureVersion("garbage"));
    }

    @Test
    void picksTheNewestJdkAtLeast24() throws Exception {
        Path old = jdk("a", "17.0.1");
        Path ok = jdk("b", "24.0.2");
        Path best = jdk("c", "25.0.1");
        assertEquals(best, Build.select(List.of(old, ok, best)).orElseThrow());
    }

    @Test
    void reportsNothingWhenOnlyOldJdksOrJres() throws Exception {
        Path jre = jdk("jre", "25");
        Files.delete(jre.resolve("bin").resolve("javac"));
        assertTrue(Build.select(List.of(jdk("a", "21.0.1"), jre, root.resolve("missing"))).isEmpty());
    }
}
