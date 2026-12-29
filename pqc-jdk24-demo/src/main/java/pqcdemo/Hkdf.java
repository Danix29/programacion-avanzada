package pqcdemo;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** HKDF (RFC 5869). {@code javax.crypto.KDF} is still a preview API on JDK 24, hence this small copy. */
public final class Hkdf {
    private Hkdf() {}

    public static byte[] derive(String macAlgorithm, byte[] salt, byte[] ikm, byte[] info, int length) {
        try {
            Mac mac = Mac.getInstance(macAlgorithm);
            if (length <= 0 || length > 255 * mac.getMacLength()) {
                throw new IllegalArgumentException("HKDF length out of range: " + length);
            }
            mac.init(new SecretKeySpec(salt, macAlgorithm));
            byte[] prk = mac.doFinal(ikm);
            mac.init(new SecretKeySpec(prk, macAlgorithm));
            Arrays.fill(prk, (byte) 0);

            byte[] output = new byte[length];
            byte[] block = new byte[0];
            for (int counter = 1, filled = 0; filled < length; counter++) {
                mac.update(block);
                mac.update(info);
                mac.update((byte) counter);
                block = mac.doFinal();
                int take = Math.min(block.length, length - filled);
                System.arraycopy(block, 0, output, filled, take);
                filled += take;
            }
            return output;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HKDF unavailable: " + macAlgorithm, e);
        }
    }
}
