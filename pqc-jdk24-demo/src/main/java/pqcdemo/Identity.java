package pqcdemo;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.regex.Pattern;

/** A long-term ML-DSA-65 identity. Private keys are stored as unencrypted PKCS#8: demo use only. */
public record Identity(PublicKey publicKey, PrivateKey privateKey) {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    public static Identity generate() throws GeneralSecurityException {
        KeyPair pair = KeyPairGenerator.getInstance(Algorithms.SIGNATURE).generateKeyPair();
        return new Identity(pair.getPublic(), pair.getPrivate());
    }

    /** Writes {@code name.key} and {@code name.pub}, refusing to replace existing files. */
    public void save(Path directory, String name) throws IOException {
        requireValid(name);
        Files.createDirectories(directory);
        Path keyFile = directory.resolve(name + ".key");
        Path publicFile = directory.resolve(name + ".pub");
        if (Files.exists(keyFile) || Files.exists(publicFile)) {
            throw new FileAlreadyExistsException(keyFile.toString());
        }
        Files.createFile(keyFile);
        if (keyFile.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.setPosixFilePermissions(keyFile, PosixFilePermissions.fromString("rw-------"));
        }
        byte[] encoded = privateKey.getEncoded();
        try {
            Files.write(keyFile, encoded);
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
        Files.write(publicFile, publicKey.getEncoded(), StandardOpenOption.CREATE_NEW);
    }

    public static Identity load(Path directory, String name) throws IOException, GeneralSecurityException {
        requireValid(name);
        byte[] encoded = Files.readAllBytes(directory.resolve(name + ".key"));
        try {
            PrivateKey key = KeyFactory.getInstance(Algorithms.SIGNATURE)
                    .generatePrivate(new PKCS8EncodedKeySpec(encoded));
            return new Identity(loadPublicKey(directory.resolve(name + ".pub")), key);
        } finally {
            Arrays.fill(encoded, (byte) 0);
        }
    }

    public static PublicKey loadPublicKey(Path file) throws IOException, GeneralSecurityException {
        return decodePublicKey(Files.readAllBytes(file));
    }

    /** The parameter-set specific factory rejects keys of any other algorithm. */
    static PublicKey decodePublicKey(byte[] encoded) throws GeneralSecurityException {
        return KeyFactory.getInstance(Algorithms.SIGNATURE).generatePublic(new X509EncodedKeySpec(encoded));
    }

    private static void requireValid(String name) {
        if (!NAME.matcher(name).matches()) throw new IllegalArgumentException("invalid key name: " + name);
    }

    @Override
    public String toString() {
        return "Identity[" + Algorithms.SIGNATURE + "]"; // never print key material
    }
}
