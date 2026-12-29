package pqcdemo;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.PublicKey;
import java.time.Duration;

public final class PqcClient {
    private PqcClient() {}

    /** Connects and authenticates both ends. {@code timeout} bounds the connect and each read. */
    public static SecureChannel connect(String host, int port, Identity self, PublicKey serverKey,
            Duration timeout) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), Math.toIntExact(timeout.toMillis()));
            socket.setSoTimeout(Math.toIntExact(timeout.toMillis()));
            socket.setTcpNoDelay(true);
            return Handshake.initiate(socket.getInputStream(), socket.getOutputStream(), socket, self, serverKey);
        } catch (IOException | RuntimeException e) {
            socket.close();
            throw e;
        }
    }
}
