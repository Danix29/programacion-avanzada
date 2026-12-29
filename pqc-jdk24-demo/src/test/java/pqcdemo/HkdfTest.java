package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class HkdfTest {
    private static final HexFormat HEX = HexFormat.of();

    @Test
    void matchesRfc5869TestCase1() {
        byte[] okm = Hkdf.derive("HmacSHA256",
                HEX.parseHex("000102030405060708090a0b0c"),
                HEX.parseHex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"),
                HEX.parseHex("f0f1f2f3f4f5f6f7f8f9"), 42);
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",
                HEX.formatHex(okm));
    }

    @Test
    void rejectsOutOfRangeLengths() {
        byte[] x = {1};
        assertThrows(IllegalArgumentException.class, () -> Hkdf.derive("HmacSHA256", x, x, x, 0));
        assertThrows(IllegalArgumentException.class, () -> Hkdf.derive("HmacSHA256", x, x, x, 255 * 32 + 1));
    }
}
