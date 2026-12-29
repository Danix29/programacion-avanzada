package pqcdemo;

import java.io.*;
import java.net.*;
import java.security.*;
import java.time.Duration;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.crypto.KEM;

/** Micro-benchmark with warm-up, median and p95. Indicative only; use JMH for publishable figures. */
final class Benchmark {
    private static final byte[] MESSAGE = new byte[48]; // size of the SHA-384 hash that gets signed

    private interface Task {
        void run() throws IOException, GeneralSecurityException;
    }

    private Benchmark() {}

    static String report(int warmup, int iterations) throws IOException, GeneralSecurityException {
        if (warmup < 0 || iterations < 1) throw new IllegalArgumentException("iterations must be positive");
        StringBuilder report = new StringBuilder();
        report.append(String.format("JDK %s, %s %s, %d warm-up + %d measured iterations%n%n",
                Runtime.version(), System.getProperty("os.name"), System.getProperty("os.arch"),
                warmup, iterations));
        report.append("| Operation | median (us) | p95 (us) |\n|---|---:|---:|\n");
        kem(report, "ML-KEM-768", Algorithms.KEM, Algorithms.KEM, warmup, iterations);
        kem(report, "X25519", "X25519", "DHKEM", warmup, iterations);
        signature(report, Algorithms.SIGNATURE, warmup, iterations);
        signature(report, "Ed25519", warmup, iterations);
        handshake(report, warmup, iterations);
        return report.toString();
    }

    private static void kem(StringBuilder report, String label, String keys, String kemName,
            int warmup, int iterations) throws IOException, GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(keys);
        KeyPair pair = generator.generateKeyPair();
        KEM kem = KEM.getInstance(kemName);
        byte[] ciphertext = kem.newEncapsulator(pair.getPublic()).encapsulate().encapsulation();
        measure(report, label + " keygen", warmup, iterations, generator::generateKeyPair);
        measure(report, label + " encapsulate", warmup, iterations,
                () -> kem.newEncapsulator(pair.getPublic()).encapsulate());
        measure(report, label + " decapsulate", warmup, iterations,
                () -> kem.newDecapsulator(pair.getPrivate()).decapsulate(ciphertext));
    }

    private static void signature(StringBuilder report, String algorithm, int warmup, int iterations)
            throws IOException, GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(algorithm);
        KeyPair pair = generator.generateKeyPair();
        Signature engine = Signature.getInstance(algorithm);
        Task sign = () -> {
            engine.initSign(pair.getPrivate());
            engine.update(MESSAGE);
            engine.sign();
        };
        engine.initSign(pair.getPrivate());
        engine.update(MESSAGE);
        byte[] signature = engine.sign();
        measure(report, algorithm + " keygen", warmup, iterations, generator::generateKeyPair);
        measure(report, algorithm + " sign", warmup, iterations, sign);
        measure(report, algorithm + " verify", warmup, iterations, () -> {
            engine.initVerify(pair.getPublic());
            engine.update(MESSAGE);
            if (!engine.verify(signature)) throw new IllegalStateException("verification failed");
        });
    }

    private static void handshake(StringBuilder report, int warmup, int iterations) throws IOException, GeneralSecurityException {
        Identity server = Identity.generate();
        Identity client = Identity.generate();
        Duration timeout = Duration.ofSeconds(10);
        Logger log = Logger.getLogger(PqcServer.class.getName());
        Level previous = log.getLevel();
        log.setLevel(Level.OFF); // one log line per connection would dominate the measurement
        try (PqcServer running = new PqcServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
                server, Set.of(client.publicKey()), timeout, timeout)) {
            String host = InetAddress.getLoopbackAddress().getHostAddress();
            measure(report, "Full handshake (TCP loopback, mutual auth)", warmup, iterations,
                    () -> PqcClient.connect(host, running.port(), client, server.publicKey(), timeout).close());

            ByteArrayOutputStream sent = new ByteArrayOutputStream();
            ByteArrayOutputStream received = new ByteArrayOutputStream();
            try (Socket socket = new Socket(host, running.port())) {
                InputStream in = new FilterInputStream(socket.getInputStream()) {
                    @Override
                    public int read() throws IOException {
                        int value = super.read();
                        if (value >= 0) received.write(value);
                        return value;
                    }

                    @Override
                    public int read(byte[] buffer, int offset, int length) throws IOException {
                        int count = super.read(buffer, offset, length);
                        if (count > 0) received.write(buffer, offset, count);
                        return count;
                    }
                };
                OutputStream out = new FilterOutputStream(socket.getOutputStream()) {
                    @Override
                    public void write(byte[] buffer, int offset, int length) throws IOException {
                        sent.write(buffer, offset, length);
                        out.write(buffer, offset, length);
                    }
                };
                Handshake.initiate(in, out, socket, client, server.publicKey());
            }
            sizes(report, sent.toByteArray(), received.toByteArray());
        } finally {
            log.setLevel(previous);
        }
    }

    private static void sizes(StringBuilder report, byte[] sent, byte[] received) throws IOException {
        DataInputStream fromClient = new DataInputStream(new ByteArrayInputStream(sent));
        DataInputStream fromServer = new DataInputStream(new ByteArrayInputStream(received));
        int hello = frameSize(fromClient);
        int auth = frameSize(fromClient);
        int serverHello = frameSize(fromServer);
        int accept = frameSize(fromServer);
        report.append("\n| Handshake message | bytes on the wire |\n|---|---:|\n")
                .append("| ClientHello | ").append(hello).append(" |\n")
                .append("| ServerHello | ").append(serverHello).append(" |\n")
                .append("| ClientAuth | ").append(auth).append(" |\n")
                .append("| Acceptance record | ").append(accept).append(" |\n")
                .append("| Total (TCP payload) | ").append(hello + auth + serverHello + accept).append(" |\n");
    }

    private static int frameSize(DataInputStream frames) throws IOException {
        frames.readUnsignedByte();
        int length = Wire.readPayload(frames, SecureChannel.MAX_PLAINTEXT).length;
        return Wire.HEADER_LENGTH + length;
    }

    private static void measure(StringBuilder report, String label, int warmup, int iterations, Task task)
            throws IOException, GeneralSecurityException {
        for (int i = 0; i < warmup; i++) task.run();
        long[] samples = new long[iterations];
        for (int i = 0; i < iterations; i++) {
            long start = System.nanoTime();
            task.run();
            samples[i] = System.nanoTime() - start;
        }
        Arrays.sort(samples);
        report.append(String.format(Locale.ROOT, "| %s | %.0f | %.0f |%n", label,
                samples[iterations / 2] / 1e3, samples[(int) Math.ceil(iterations * 0.95) - 1] / 1e3));
    }
}
