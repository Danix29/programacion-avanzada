package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import java.security.*;
import javax.crypto.KEM;
import org.junit.jupiter.api.Test;

/** Pins the FIPS 203 / FIPS 204 sizes quoted in the README against the running provider. */
class AlgorithmsTest {
    @Test
    void mlKem768SizesAndSharedSecretAgreement() throws Exception {
        KeyPair keys = KeyPairGenerator.getInstance(Algorithms.KEM).generateKeyPair();
        KEM kem = KEM.getInstance(Algorithms.KEM);
        KEM.Encapsulated sent = kem.newEncapsulator(keys.getPublic()).encapsulate();
        byte[] received = kem.newDecapsulator(keys.getPrivate()).decapsulate(sent.encapsulation()).getEncoded();

        assertEquals(1206, keys.getPublic().getEncoded().length); // 1184 raw + X.509 header
        assertEquals(1088, sent.encapsulation().length);
        assertEquals(32, received.length);
        assertArrayEquals(sent.key().getEncoded(), received);
    }

    @Test
    void mlDsa65SizesAndVerification() throws Exception {
        KeyPair keys = KeyPairGenerator.getInstance(Algorithms.SIGNATURE).generateKeyPair();
        Signature signer = Signature.getInstance(Algorithms.SIGNATURE);
        signer.initSign(keys.getPrivate());
        signer.update("message".getBytes());
        byte[] signature = signer.sign();

        assertEquals(1974, keys.getPublic().getEncoded().length); // 1952 raw + X.509 header
        assertEquals(3309, signature.length);
        Signature verifier = Signature.getInstance(Algorithms.SIGNATURE);
        verifier.initVerify(keys.getPublic());
        verifier.update("messagf".getBytes());
        assertFalse(verifier.verify(signature));
    }
}
