package pqcdemo;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Framing: {@code type(1) || length(4) || payload}. Fields inside a payload are length-prefixed. */
public final class Wire {
    static final int HEADER_LENGTH = 5;

    private Wire() {}

    public static void writeFrame(OutputStream out, int type, byte[] payload) throws IOException {
        out.write(frame(type, payload)); // single write so a frame is never interleaved
        out.flush();
    }

    static byte[] frame(int type, byte[] payload) {
        return ByteBuffer.allocate(HEADER_LENGTH + payload.length)
                .put((byte) type).putInt(payload.length).put(payload).array();
    }

    /** Validates type and length before allocating anything sized by the peer. */
    public static byte[] readFrame(InputStream in, int expectedType, int maxLength) throws IOException {
        DataInputStream data = new DataInputStream(in);
        int type = data.readUnsignedByte();
        if (type != expectedType) {
            throw new IOException("unexpected frame type " + type + ", expected " + expectedType);
        }
        return readPayload(data, maxLength);
    }

    static byte[] readPayload(DataInputStream data, int maxLength) throws IOException {
        int length = data.readInt();
        if (length < 0 || length > maxLength) {
            throw new IOException("frame length out of bounds: " + length);
        }
        byte[] payload = new byte[length];
        data.readFully(payload);
        return payload;
    }

    public static byte[] encodeFields(byte[]... fields) {
        int size = 0;
        for (byte[] field : fields) size += Integer.BYTES + field.length;
        ByteBuffer buffer = ByteBuffer.allocate(size);
        for (byte[] field : fields) buffer.putInt(field.length).put(field);
        return buffer.array();
    }

    public static List<byte[]> decodeFields(byte[] payload, int count) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        List<byte[]> fields = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (buffer.remaining() < Integer.BYTES) throw new IOException("missing field");
            int length = buffer.getInt();
            if (length < 0 || length > buffer.remaining()) throw new IOException("bad field length");
            byte[] field = new byte[length];
            buffer.get(field);
            fields.add(field);
        }
        if (buffer.hasRemaining()) throw new IOException("trailing bytes");
        return fields;
    }
}
