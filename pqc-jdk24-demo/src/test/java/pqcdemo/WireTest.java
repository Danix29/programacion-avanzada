package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class WireTest {
    private static InputStream stream(int... bytes) {
        byte[] data = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) data[i] = (byte) bytes[i];
        return new ByteArrayInputStream(data);
    }

    @Test
    void frameRoundTrips() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Wire.writeFrame(out, 7, new byte[] {1, 2, 3});
        assertArrayEquals(new byte[] {1, 2, 3},
                Wire.readFrame(new ByteArrayInputStream(out.toByteArray()), 7, 16));
    }

    @Test
    void rejectsUnexpectedType() {
        assertThrows(IOException.class, () -> Wire.readFrame(stream(2, 0, 0, 0, 0), 1, 16));
    }

    @Test
    void rejectsOversizedAndNegativeLengthsBeforeAllocating() {
        assertThrows(IOException.class, () -> Wire.readFrame(stream(1, 0x7f, 0xff, 0xff, 0xff), 1, 16));
        assertThrows(IOException.class, () -> Wire.readFrame(stream(1, 0xff, 0xff, 0xff, 0xff), 1, 16));
    }

    @Test
    void rejectsTruncatedFrame() {
        assertThrows(EOFException.class, () -> Wire.readFrame(stream(1, 0, 0, 0, 4, 9), 1, 16));
        assertThrows(EOFException.class, () -> Wire.readFrame(stream(), 1, 16));
    }

    @Test
    void fieldsRoundTripAndAreStrict() throws IOException {
        byte[] encoded = Wire.encodeFields(new byte[] {1}, new byte[0], new byte[] {2, 3});
        List<byte[]> fields = Wire.decodeFields(encoded, 3);
        assertArrayEquals(new byte[] {2, 3}, fields.get(2));
        assertThrows(IOException.class, () -> Wire.decodeFields(encoded, 2)); // trailing bytes
        assertThrows(IOException.class, () -> Wire.decodeFields(encoded, 4)); // missing field
        assertThrows(IOException.class, () -> Wire.decodeFields(new byte[] {0, 0, 0, 9, 1}, 1));
    }
}
