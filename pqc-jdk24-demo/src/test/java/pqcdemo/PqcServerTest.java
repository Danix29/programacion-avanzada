package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;

@Timeout(30)
class PqcServerTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private Identity server;
    private Identity client;

    @BeforeEach
    void identities() throws Exception {
        server = Identity.generate();
        client = Identity.generate();
    }

    private PqcServer start(Duration handshakeTimeout) throws IOException {
        return new PqcServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), server,
                Set.of(client.publicKey()), handshakeTimeout, TIMEOUT);
    }

    private SecureChannel connect(PqcServer running) throws IOException {
        return PqcClient.connect("127.0.0.1".equals(InetAddress.getLoopbackAddress().getHostAddress())
                ? "127.0.0.1" : InetAddress.getLoopbackAddress().getHostAddress(),
                running.port(), client, server.publicKey(), TIMEOUT);
    }

    private static String echo(SecureChannel channel, String text) throws IOException {
        channel.send(text.getBytes());
        return new String(channel.receive().orElseThrow());
    }

    @Test
    void servesConcurrentClientsWithIndependentSessions() throws Exception {
        try (PqcServer running = start(TIMEOUT); ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<String>> replies = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                String message = "client-" + i;
                replies.add(pool.submit(() -> {
                    try (SecureChannel channel = connect(running)) {
                        return echo(channel, message);
                    }
                }));
            }
            for (int i = 0; i < replies.size(); i++) assertEquals("client-" + i, replies.get(i).get());
        }
    }

    @Test
    void survivesGarbageInput() throws Exception {
        try (PqcServer running = start(TIMEOUT)) {
            try (Socket attacker = new Socket(InetAddress.getLoopbackAddress(), running.port())) {
                attacker.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".getBytes());
            }
            try (SecureChannel channel = connect(running)) {
                assertEquals("still alive", echo(channel, "still alive"));
            }
        }
    }

    @Test
    void dropsASlowHandshake() throws Exception {
        try (PqcServer running = start(Duration.ofMillis(300));
                Socket silent = new Socket(InetAddress.getLoopbackAddress(), running.port())) {
            silent.setSoTimeout(5_000);
            silent.getOutputStream().write(1); // start a frame and never finish it
            int result;
            try {
                result = silent.getInputStream().read();
            } catch (SocketException reset) {
                result = -1;
            }
            assertEquals(-1, result);
        }
    }
}
