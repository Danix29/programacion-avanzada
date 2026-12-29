package pqcdemo;

import java.io.*;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Optional;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM records with one key per direction. The nonce is an implicit sequence number, so
 * replayed, reordered, dropped or reflected records fail authentication. Any receive error is fatal.
 * One thread may send while another receives.
 */
public final class SecureChannel implements Closeable {
    public static final int MAX_PLAINTEXT = 64 * 1024;
    private static final int TAG_BITS = 128;
    private static final int DATA = 0x10;
    private static final int CLOSE = 0x11;

    private final DataInputStream in;
    private final OutputStream out;
    private final SecretKeySpec sendKey;
    private final SecretKeySpec receiveKey;
    private final Closeable transport;
    private final Object sendLock = new Object();
    private final Object receiveLock = new Object();
    private long sendSequence;
    private long receiveSequence;
    private boolean sendClosed;
    private boolean receiveFailed;

    SecureChannel(InputStream in, OutputStream out, byte[] sendKey, byte[] receiveKey, Closeable transport) {
        this.in = new DataInputStream(in);
        this.out = out;
        this.sendKey = new SecretKeySpec(sendKey, "AES");
        this.receiveKey = new SecretKeySpec(receiveKey, "AES");
        this.transport = transport;
    }

    public void send(byte[] plaintext) throws IOException {
        if (plaintext.length > MAX_PLAINTEXT) {
            throw new IllegalArgumentException("plaintext too large: " + plaintext.length);
        }
        synchronized (sendLock) {
            if (sendClosed) throw new IOException("channel closed");
            write(DATA, plaintext);
        }
    }

    /** @return the next message, or empty once the peer has sent an authenticated close. */
    public Optional<byte[]> receive() throws IOException {
        synchronized (receiveLock) {
            if (receiveFailed) throw new IOException("channel unusable after a previous failure");
            try {
                int type = in.readUnsignedByte();
                if (type != DATA && type != CLOSE) throw new IOException("unexpected record type " + type);
                byte[] sealed = Wire.readPayload(in, MAX_PLAINTEXT + TAG_BITS / 8);
                Cipher cipher = cipher(Cipher.DECRYPT_MODE, receiveKey, receiveSequence++, type);
                byte[] plaintext = cipher.doFinal(sealed);
                return type == CLOSE ? Optional.empty() : Optional.of(plaintext);
            } catch (GeneralSecurityException e) {
                receiveFailed = true;
                throw new IOException("record authentication failed", e);
            } catch (IOException e) {
                receiveFailed = true;
                throw e;
            }
        }
    }

    private void write(int type, byte[] plaintext) throws IOException {
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, sendKey, sendSequence++, type);
            Wire.writeFrame(out, type, cipher.doFinal(plaintext));
        } catch (GeneralSecurityException e) {
            throw new IOException("record encryption failed", e);
        }
    }

    private static Cipher cipher(int mode, SecretKeySpec key, long sequence, int type)
            throws GeneralSecurityException, IOException {
        if (sequence < 0) throw new IOException("sequence number exhausted");
        byte[] nonce = ByteBuffer.allocate(12).putInt(0).putLong(sequence).array();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(new byte[] {(byte) type});
        return cipher;
    }

    @Override
    public void close() throws IOException {
        synchronized (sendLock) {
            if (sendClosed) return;
            sendClosed = true;
            try (transport) {
                write(CLOSE, new byte[0]);
            }
        }
    }
}
