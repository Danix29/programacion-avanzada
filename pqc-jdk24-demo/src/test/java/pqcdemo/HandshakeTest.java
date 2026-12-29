package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.net.*;
import java.security.PublicKey;
import java.util.Set;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@Timeout(30)
class HandshakeTest {
    private static Identity server;
    private static Identity client;

    @BeforeAll
    static void identities() throws Exception {
        server = Identity.generate();
        client = Identity.generate();
    }

    /** Which frame (0 = ClientHello, 1 = ServerHello, 2 = ClientAuth) to corrupt, and where. */
    private record Tamper(int frame, int offset) {}

    private record Outcome(SecureChannel client, Handshake.Accepted server, Exception clientError, Exception serverError) {}

    /** Runs both sides over loopback, optionally through a man in the middle. */
    private static Outcome run(Identity clientIdentity, PublicKey pinnedServerKey, Set<PublicKey> trusted, Tamper tamper)
            throws Exception {
        return run(server, clientIdentity, pinnedServerKey, trusted, tamper);
    }

    private static Outcome run(Identity serverIdentity, Identity clientIdentity, PublicKey pinnedServerKey,
            Set<PublicKey> trusted, Tamper tamper) throws Exception {
        ExecutorService pool = Executors.newCachedThreadPool();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Socket toServer = new Socket(listener.getInetAddress(), listener.getLocalPort());
            Socket atServer = listener.accept();
            toServer.setSoTimeout(10_000);
            atServer.setSoTimeout(10_000);

            InputStream clientIn = toServer.getInputStream();
            OutputStream clientOut = toServer.getOutputStream();
            if (tamper != null) clientOut = corrupting(clientOut, tamper, 0, 2);
            OutputStream serverOut = atServer.getOutputStream();
            if (tamper != null) serverOut = corrupting(serverOut, tamper, 1);

            OutputStream finalServerOut = serverOut;
            Future<Handshake.Accepted> accepting = pool.submit(() -> {
                try {
                    return Handshake.accept(atServer.getInputStream(), finalServerOut, atServer, serverIdentity, trusted);
                } catch (IOException e) {
                    atServer.close();
                    throw e;
                }
            });
            SecureChannel channel = null;
            Exception clientError = null;
            try {
                channel = Handshake.initiate(clientIn, clientOut, toServer, clientIdentity, pinnedServerKey);
            } catch (IOException e) {
                clientError = e;
                toServer.close();
            }
            Handshake.Accepted accepted = null;
            Exception serverError = null;
            try {
                accepted = accepting.get(20, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                serverError = (Exception) e.getCause();
            }
            return new Outcome(channel, accepted, clientError, serverError);
        } finally {
            pool.shutdownNow();
        }
    }

    /** Flips one payload bit of the frame sent in the given position by whichever side owns it. */
    private static OutputStream corrupting(OutputStream target, Tamper tamper, int... framesFromThisSide) {
        return new FilterOutputStream(target) {
            private int sent;

            @Override
            public void write(byte[] data, int off, int len) throws IOException {
                byte[] copy = java.util.Arrays.copyOfRange(data, off, off + len);
                if (sent < framesFromThisSide.length && framesFromThisSide[sent] == tamper.frame()) {
                    copy[5 + tamper.offset()] ^= 1; // 5 = frame header
                }
                sent++;
                out.write(copy);
            }
        };
    }

    @Test
    void establishesAMutuallyAuthenticatedChannel() throws Exception {
        Outcome outcome = run(client, server.publicKey(), Set.of(client.publicKey()), null);
        assertNull(outcome.clientError());
        assertNull(outcome.serverError());
        assertEquals(client.publicKey(), outcome.server().peer());

        outcome.client().send("ping".getBytes());
        assertEquals("ping", new String(outcome.server().channel().receive().orElseThrow()));
        outcome.server().channel().send("pong".getBytes());
        assertEquals("pong", new String(outcome.client().receive().orElseThrow()));
    }

    @Test
    void clientRejectsAServerWithAnotherIdentity() throws Exception {
        Outcome outcome = run(client, Identity.generate().publicKey(), Set.of(client.publicKey()), null);
        assertInstanceOf(HandshakeException.class, outcome.clientError());
        assertNull(outcome.server());
    }

    @Test
    void clientRejectsAServerImpersonatingThePinnedPublicKey() throws Exception {
        Identity impostor = new Identity(server.publicKey(), Identity.generate().privateKey());
        Outcome outcome = run(impostor, client, server.publicKey(), Set.of(client.publicKey()), null);
        assertInstanceOf(HandshakeException.class, outcome.clientError());
        assertTrue(outcome.clientError().getCause() == null
                && outcome.clientError().getMessage().contains("invalid server signature"),
                outcome.clientError().toString());
        assertNull(outcome.server());
    }

    @Test
    void serverRejectsAnUnknownClient() throws Exception {
        Outcome outcome = run(Identity.generate(), server.publicKey(), Set.of(client.publicKey()), null);
        assertInstanceOf(HandshakeException.class, outcome.serverError());
        assertInstanceOf(IOException.class, outcome.clientError());
        assertNull(outcome.client());
    }

    @Test
    void serverRejectsAClientImpersonatingATrustedPublicKey() throws Exception {
        Identity impostor = new Identity(client.publicKey(), Identity.generate().privateKey());
        Outcome outcome = run(impostor, server.publicKey(), Set.of(client.publicKey()), null);
        assertInstanceOf(HandshakeException.class, outcome.serverError());
        assertNull(outcome.client());
    }

    // offsets land inside: version, client nonce, KEM public key, server nonce, ciphertext, client identity key
    @ParameterizedTest
    @CsvSource({"0,4", "0,20", "0,200", "1,10", "1,200", "2,100", "2,3000"})
    void anySingleBitFlipAbortsTheHandshake(int frame, int offset) throws Exception {
        Outcome outcome = run(client, server.publicKey(), Set.of(client.publicKey()), new Tamper(frame, offset));
        assertNotNull(outcome.serverError(), "server must not accept");
        assertNotNull(outcome.clientError(), "client must not accept");
    }
}
