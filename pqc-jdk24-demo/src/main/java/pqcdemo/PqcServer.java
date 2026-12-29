package pqcdemo;

import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.*;
import java.security.PublicKey;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;

/** Echo server: one virtual thread per connection, bounded, with a hard handshake deadline. */
public final class PqcServer implements AutoCloseable {
    private static final Logger LOG = System.getLogger(PqcServer.class.getName());
    private static final int MAX_CONNECTIONS = 64;

    private final Identity identity;
    private final Set<PublicKey> trustedClients;
    private final Duration handshakeTimeout;
    private final Duration idleTimeout;
    private final ServerSocket listener = new ServerSocket();
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();
    private final Semaphore slots = new Semaphore(MAX_CONNECTIONS);
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor();

    public PqcServer(InetSocketAddress bind, Identity identity, Set<PublicKey> trustedClients,
            Duration handshakeTimeout, Duration idleTimeout) throws IOException {
        this.identity = identity;
        this.trustedClients = Set.copyOf(trustedClients);
        this.handshakeTimeout = handshakeTimeout;
        this.idleTimeout = idleTimeout;
        listener.bind(bind);
        workers.submit(this::acceptLoop);
    }

    public int port() {
        return listener.getLocalPort();
    }

    private void acceptLoop() {
        while (!listener.isClosed()) {
            try {
                Socket socket = listener.accept();
                if (!slots.tryAcquire()) {
                    LOG.log(Level.WARNING, "event=connection_rejected reason=capacity");
                    socket.close();
                    continue;
                }
                open.add(socket);
                workers.submit(() -> serve(socket));
            } catch (IOException e) {
                if (!listener.isClosed()) LOG.log(Level.ERROR, "event=accept_failed", e);
            }
        }
    }

    private void serve(Socket socket) {
        String peer = String.valueOf(socket.getRemoteSocketAddress());
        ScheduledFuture<?> deadline = deadlines.schedule(() -> closeQuietly(socket),
                handshakeTimeout.toMillis(), TimeUnit.MILLISECONDS);
        try (socket) {
            socket.setSoTimeout(Math.toIntExact(idleTimeout.toMillis()));
            socket.setTcpNoDelay(true);
            long started = System.nanoTime();
            Handshake.Accepted session = Handshake.accept(socket.getInputStream(), socket.getOutputStream(),
                    socket, identity, trustedClients);
            deadline.cancel(false);
            LOG.log(Level.INFO, "event=session_established peer={0} handshake_ms={1}",
                    peer, (System.nanoTime() - started) / 1_000_000);
            try (SecureChannel channel = session.channel()) {
                Optional<byte[]> message;
                while ((message = channel.receive()).isPresent()) channel.send(message.get());
            }
        } catch (HandshakeException e) {
            LOG.log(Level.WARNING, "event=handshake_rejected peer={0} reason=\"{1}\"", peer, e.getMessage());
        } catch (IOException e) {
            LOG.log(Level.WARNING, "event=session_failed peer={0} reason=\"{1}\"", peer, e.getMessage());
        } catch (RuntimeException e) {
            LOG.log(Level.ERROR, "event=session_crashed peer=" + peer, e);
        } finally {
            deadline.cancel(false);
            open.remove(socket);
            slots.release();
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException e) {
            LOG.log(Level.DEBUG, "event=close_failed", e);
        }
    }

    @Override
    public void close() throws IOException {
        listener.close();
        open.forEach(PqcServer::closeQuietly);
        deadlines.shutdownNow();
        workers.shutdownNow(); // interrupting a virtual thread also closes its blocked socket
        workers.close();
    }
}
