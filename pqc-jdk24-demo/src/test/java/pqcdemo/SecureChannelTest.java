package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class SecureChannelTest {
    private static final byte[] A_TO_B = filled(1);
    private static final byte[] B_TO_A = filled(2);

    private static byte[] filled(int value) {
        byte[] key = new byte[32];
        Arrays.fill(key, (byte) value);
        return key;
    }

    private static SecureChannel sender(OutputStream out) {
        return new SecureChannel(InputStream.nullInputStream(), out, A_TO_B, B_TO_A, () -> {});
    }

    private static SecureChannel receiver(byte[] wire) {
        return new SecureChannel(new ByteArrayInputStream(wire), OutputStream.nullOutputStream(), B_TO_A, A_TO_B, () -> {});
    }

    private static byte[] record(String text) throws IOException {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        sender(wire).send(text.getBytes());
        return wire.toByteArray();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] result = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, result, a.length, b.length);
        return result;
    }

    @Test
    void deliversInOrderAndReportsAuthenticatedClose() throws IOException {
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        SecureChannel a = sender(wire);
        a.send("one".getBytes());
        a.send("two".getBytes());
        a.close();
        SecureChannel b = receiver(wire.toByteArray());
        assertEquals("one", new String(b.receive().orElseThrow()));
        assertEquals("two", new String(b.receive().orElseThrow()));
        assertTrue(b.receive().isEmpty());
    }

    @Test
    void plaintextDoesNotAppearOnTheWire() throws IOException {
        assertFalse(new String(record("top-secret-payload")).contains("top-secret"));
    }

    @Test
    void rejectsTampering() throws IOException {
        byte[] wire = record("hello");
        wire[wire.length - 1] ^= 1;
        assertThrows(IOException.class, () -> receiver(wire).receive());
    }

    @Test
    void rejectsReplayAndStaysUnusable() throws IOException {
        byte[] once = record("pay 10");
        SecureChannel b = receiver(concat(concat(once, once), once));
        b.receive();
        assertThrows(IOException.class, b::receive);
        assertThrows(IOException.class, b::receive);
    }

    @Test
    void rejectsReflectionBackToTheSender() throws IOException {
        byte[] wire = record("hello");
        SecureChannel a = new SecureChannel(new ByteArrayInputStream(wire), OutputStream.nullOutputStream(), A_TO_B, B_TO_A, () -> {});
        assertThrows(IOException.class, a::receive);
    }

    @Test
    void truncationWithoutCloseRecordIsAnError() throws IOException {
        SecureChannel b = receiver(record("hello"));
        b.receive();
        assertThrows(EOFException.class, b::receive);
    }

    @Test
    void rejectsOversizedPlaintext() {
        assertThrows(IllegalArgumentException.class,
                () -> sender(OutputStream.nullOutputStream()).send(new byte[SecureChannel.MAX_PLAINTEXT + 1]));
    }
}
