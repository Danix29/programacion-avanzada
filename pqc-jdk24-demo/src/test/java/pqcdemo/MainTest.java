package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {
    @TempDir Path directory;

    private record Result(int status, String out, String err) {}

    private static Result run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int status = Main.run(args, new PrintStream(out), new PrintStream(err));
        return new Result(status, out.toString(), err.toString());
    }

    @Test
    void keygenThenClientTalksToAServer() throws Exception {
        String keys = directory.toString();
        assertEquals(0, run("keygen", keys, "server").status());
        assertEquals(0, run("keygen", keys, "client").status());

        try (PqcServer server = new PqcServer(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0),
                Identity.load(directory, "server"),
                Set.of(Identity.loadPublicKey(directory.resolve("client.pub"))),
                Duration.ofSeconds(5), Duration.ofSeconds(5))) {
            Result result = run("client", "127.0.0.1", String.valueOf(server.port()), keys, "client",
                    directory.resolve("server.pub").toString(), "hello");
            assertEquals(0, result.status(), result.err());
            assertTrue(result.out().contains("hello"));
        }
    }

    @Test
    void reportsUsageAndFailuresWithoutStackTraces() {
        assertEquals(64, run().status());
        assertEquals(64, run("nope").status());
        assertEquals(64, run("client", "127.0.0.1").status());
        assertEquals(64, run("client", "127.0.0.1", "99999", "d", "n", "k", "m").status());
        Result missing = run("client", "127.0.0.1", "1", directory.toString(), "client", "none.pub", "x");
        assertEquals(1, missing.status());
        assertFalse(missing.err().contains("\tat "));
    }
}
