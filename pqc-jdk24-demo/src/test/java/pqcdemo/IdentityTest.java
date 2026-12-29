package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IdentityTest {
    @TempDir Path directory;

    @Test
    void savedIdentityLoadsBack() throws Exception {
        Identity original = Identity.generate();
        original.save(directory, "server");
        Identity loaded = Identity.load(directory, "server");
        assertEquals(original.publicKey(), loaded.publicKey());
        assertArrayEquals(original.privateKey().getEncoded(), loaded.privateKey().getEncoded());
        assertEquals(original.publicKey(), Identity.loadPublicKey(directory.resolve("server.pub")));
    }

    @Test
    void neverOverwritesAnExistingKey() throws Exception {
        Identity first = Identity.generate();
        first.save(directory, "server");
        assertThrows(IOException.class, () -> Identity.generate().save(directory, "server"));
        assertEquals(first.publicKey(), Identity.load(directory, "server").publicKey());
    }

    @Test
    void rejectsGarbageAndOtherAlgorithms() throws Exception {
        Path file = directory.resolve("bad.pub");
        Files.write(file, new byte[] {1, 2, 3});
        assertThrows(GeneralSecurityException.class, () -> Identity.loadPublicKey(file));
        Files.write(file, KeyPairGenerator.getInstance(Algorithms.KEM).generateKeyPair().getPublic().getEncoded());
        assertThrows(GeneralSecurityException.class, () -> Identity.loadPublicKey(file));
    }

    @Test
    void rejectsNamesThatEscapeTheDirectory() throws Exception {
        Identity identity = Identity.generate();
        assertThrows(IllegalArgumentException.class, () -> identity.save(directory, "../evil"));
    }
}
