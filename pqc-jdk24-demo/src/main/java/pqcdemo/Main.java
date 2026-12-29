package pqcdemo;

import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class Main {
    private static final int USAGE = 64;
    private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(2);
    private static final String HELP = """
            keygen <keyDir> <name>
            server <bindAddress> <port> <keyDir> <name> <trustedClient.pub>...
            client <host> <port> <keyDir> <name> <server.pub> <message>...
            bench [iterations]""";

    private Main() {}

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            String command = args.length == 0 ? "" : args[0];
            if (command.equals("keygen") && args.length == 3) {
                Identity.generate().save(Path.of(args[1]), args[2]);
                out.println("wrote " + args[2] + ".key and " + args[2] + ".pub to " + args[1]);
            } else if (command.equals("server") && args.length >= 6) {
                serve(args, out);
            } else if (command.equals("client") && args.length >= 7) {
                talk(args, out);
            } else if (command.equals("bench") && args.length <= 2) {
                int iterations = args.length == 2 ? Integer.parseInt(args[1]) : 500;
                out.println(Benchmark.report(iterations, iterations));
            } else {
                err.println(HELP);
                return USAGE;
            }
            return 0;
        } catch (IllegalArgumentException e) {
            err.println("invalid argument: " + e.getMessage());
            return USAGE;
        } catch (IOException | GeneralSecurityException e) {
            err.println("error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            return 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 1;
        }
    }

    private static int port(String text) {
        int port = Integer.parseInt(text);
        if (port < 0 || port > 65_535) throw new IllegalArgumentException("port out of range: " + port);
        return port;
    }

    private static void serve(String[] args, PrintStream out)
            throws IOException, GeneralSecurityException, InterruptedException {
        InetSocketAddress bind = new InetSocketAddress(InetAddress.getByName(args[1]), port(args[2]));
        Identity identity = Identity.load(Path.of(args[3]), args[4]);
        Set<PublicKey> trusted = new HashSet<>();
        for (String file : Arrays.asList(args).subList(5, args.length)) {
            trusted.add(Identity.loadPublicKey(Path.of(file)));
        }
        try (PqcServer server = new PqcServer(bind, identity, trusted, HANDSHAKE_TIMEOUT, IDLE_TIMEOUT)) {
            out.println("listening on " + args[1] + ":" + server.port() + " (Ctrl+C to stop)");
            Thread.currentThread().join();
        }
    }

    private static void talk(String[] args, PrintStream out) throws IOException, GeneralSecurityException {
        int port = port(args[2]);
        Identity identity = Identity.load(Path.of(args[3]), args[4]);
        PublicKey serverKey = Identity.loadPublicKey(Path.of(args[5]));
        try (SecureChannel channel = PqcClient.connect(args[1], port, identity, serverKey, HANDSHAKE_TIMEOUT)) {
            for (String message : Arrays.asList(args).subList(6, args.length)) {
                channel.send(message.getBytes(StandardCharsets.UTF_8));
                byte[] reply = channel.receive().orElseThrow(() -> new IOException("server closed the session"));
                out.println("echo: " + new String(reply, StandardCharsets.UTF_8));
            }
        }
    }
}
