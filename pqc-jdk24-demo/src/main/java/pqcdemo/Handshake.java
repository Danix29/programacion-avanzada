package pqcdemo;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import javax.crypto.KEM;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Mutually authenticated, ephemeral ML-KEM-768 key exchange signed with ML-DSA-65.
 *
 * <pre>
 *   C -> S  ClientHello  version, nonceC, ephemeral KEM public key
 *   S -> C  ServerHello  nonceS, ciphertext, signature, finished MAC
 *   C -> S  ClientAuth   client identity key, signature, finished MAC
 *   S -> C  first record: acceptance
 * </pre>
 *
 * Both signatures and MACs cover the running transcript, which starts with the server identity key.
 * Public keys of the peers are pinned out of band; there are no certificates.
 */
public final class Handshake {
    public record Accepted(SecureChannel channel, PublicKey peer) {}

    static final int CLIENT_HELLO = 1;
    static final int SERVER_HELLO = 2;
    static final int CLIENT_AUTH = 3;

    private static final byte[] VERSION = bytes("pqc-demo/1");
    private static final byte[] ACCEPTED = bytes("accepted");
    private static final byte[] SERVER_CONTEXT = bytes("pqc-demo/1 server signature");
    private static final byte[] CLIENT_CONTEXT = bytes("pqc-demo/1 client signature");
    private static final int MAX_HANDSHAKE_FRAME = 8 * 1024;
    private static final int NONCE_LENGTH = 32;
    private static final String MAC = "HmacSHA384";

    private Handshake() {}

    public static SecureChannel initiate(InputStream in, OutputStream out, Closeable transport,
            Identity self, PublicKey serverKey) throws IOException {
        try {
            Transcript transcript = new Transcript(serverKey);
            KeyPair ephemeral = KeyPairGenerator.getInstance(Algorithms.KEM).generateKeyPair();
            send(out, transcript, CLIENT_HELLO,
                    Wire.encodeFields(VERSION, nonce(), ephemeral.getPublic().getEncoded()));

            byte[] serverHello = Wire.readFrame(in, SERVER_HELLO, MAX_HANDSHAKE_FRAME);
            List<byte[]> fields = Wire.decodeFields(serverHello, 4);
            byte[] nonceS = fields.get(0), ciphertext = fields.get(1), signature = fields.get(2), mac = fields.get(3);
            byte[] signedPart = Wire.encodeFields(nonceS, ciphertext);
            verify(serverKey, SERVER_CONTEXT, transcript.hashWith(signedPart), signature, "server");

            byte[] secret = KEM.getInstance(Algorithms.KEM).newDecapsulator(ephemeral.getPrivate())
                    .decapsulate(ciphertext).getEncoded();
            byte[] salt = transcript.hashWith(signedPart);
            checkMac(secret, salt, "server finished",
                    transcript.hashWith(Wire.encodeFields(nonceS, ciphertext, signature)), mac);
            transcript.add(SERVER_HELLO, serverHello);

            byte[] identity = self.publicKey().getEncoded();
            byte[] clientSignature = sign(self.privateKey(), CLIENT_CONTEXT,
                    transcript.hashWith(Wire.encodeFields(identity)));
            byte[] clientMac = mac(secret, salt, "client finished",
                    transcript.hashWith(Wire.encodeFields(identity, clientSignature)));
            send(out, transcript, CLIENT_AUTH, Wire.encodeFields(identity, clientSignature, clientMac));

            SecureChannel channel = channel(in, out, transport, secret, transcript, true);
            Arrays.fill(secret, (byte) 0);
            if (!Arrays.equals(ACCEPTED, channel.receive().orElse(null))) {
                throw new HandshakeException("server did not accept the session");
            }
            return channel;
        } catch (GeneralSecurityException e) {
            throw new HandshakeException("handshake failed", e);
        } catch (HandshakeException e) {
            throw e;
        } catch (IOException e) {
            throw new HandshakeException("handshake aborted: " + e.getMessage(), e);
        }
    }

    public static Accepted accept(InputStream in, OutputStream out, Closeable transport,
            Identity self, Set<PublicKey> trustedClients) throws IOException {
        try {
            Transcript transcript = new Transcript(self.publicKey());
            byte[] clientHello = Wire.readFrame(in, CLIENT_HELLO, MAX_HANDSHAKE_FRAME);
            List<byte[]> hello = Wire.decodeFields(clientHello, 3);
            if (!Arrays.equals(VERSION, hello.get(0)) || hello.get(1).length != NONCE_LENGTH) {
                throw new HandshakeException("unsupported or malformed ClientHello");
            }
            PublicKey ephemeral = KeyFactory.getInstance(Algorithms.KEM)
                    .generatePublic(new X509EncodedKeySpec(hello.get(2)));
            transcript.add(CLIENT_HELLO, clientHello);

            KEM.Encapsulated encapsulated = KEM.getInstance(Algorithms.KEM)
                    .newEncapsulator(ephemeral).encapsulate();
            byte[] secret = encapsulated.key().getEncoded();
            byte[] nonceS = nonce();
            byte[] ciphertext = encapsulated.encapsulation();
            byte[] signedPart = Wire.encodeFields(nonceS, ciphertext);
            byte[] salt = transcript.hashWith(signedPart);
            byte[] signature = sign(self.privateKey(), SERVER_CONTEXT, salt);
            byte[] serverMac = mac(secret, salt, "server finished",
                    transcript.hashWith(Wire.encodeFields(nonceS, ciphertext, signature)));
            send(out, transcript, SERVER_HELLO, Wire.encodeFields(nonceS, ciphertext, signature, serverMac));

            byte[] clientAuth = Wire.readFrame(in, CLIENT_AUTH, MAX_HANDSHAKE_FRAME);
            List<byte[]> auth = Wire.decodeFields(clientAuth, 3);
            byte[] identity = auth.get(0), clientSignature = auth.get(1);
            PublicKey peer = Identity.decodePublicKey(identity);
            if (!trustedClients.contains(peer)) throw new HandshakeException("client identity is not trusted");
            verify(peer, CLIENT_CONTEXT, transcript.hashWith(Wire.encodeFields(identity)), clientSignature, "client");
            checkMac(secret, salt, "client finished",
                    transcript.hashWith(Wire.encodeFields(identity, clientSignature)), auth.get(2));
            transcript.add(CLIENT_AUTH, clientAuth);

            SecureChannel channel = channel(in, out, transport, secret, transcript, false);
            Arrays.fill(secret, (byte) 0);
            channel.send(ACCEPTED);
            return new Accepted(channel, peer);
        } catch (GeneralSecurityException e) {
            throw new HandshakeException("handshake failed", e);
        } catch (HandshakeException e) {
            throw e;
        } catch (IOException e) {
            throw new HandshakeException("handshake aborted: " + e.getMessage(), e);
        }
    }

    private static SecureChannel channel(InputStream in, OutputStream out, Closeable transport,
            byte[] secret, Transcript transcript, boolean client) {
        byte[] salt = transcript.hashWith(new byte[0]);
        byte[] toServer = Hkdf.derive(MAC, salt, secret, bytes("client to server"), 32);
        byte[] toClient = Hkdf.derive(MAC, salt, secret, bytes("server to client"), 32);
        SecureChannel channel = client
                ? new SecureChannel(in, out, toServer, toClient, transport)
                : new SecureChannel(in, out, toClient, toServer, transport);
        Arrays.fill(toServer, (byte) 0); // SecretKeySpec keeps its own copy
        Arrays.fill(toClient, (byte) 0);
        return channel;
    }

    private static void send(OutputStream out, Transcript transcript, int type, byte[] payload) throws IOException {
        Wire.writeFrame(out, type, payload);
        transcript.add(type, payload);
    }

    private static byte[] nonce() {
        byte[] nonce = new byte[NONCE_LENGTH];
        new SecureRandom().nextBytes(nonce);
        return nonce;
    }

    private static byte[] sign(PrivateKey key, byte[] context, byte[] hash) throws GeneralSecurityException {
        Signature signer = Signature.getInstance(Algorithms.SIGNATURE);
        signer.initSign(key);
        signer.update(context);
        signer.update(hash);
        return signer.sign();
    }

    private static void verify(PublicKey key, byte[] context, byte[] hash, byte[] signature, String who)
            throws GeneralSecurityException, HandshakeException {
        Signature verifier = Signature.getInstance(Algorithms.SIGNATURE);
        verifier.initVerify(key);
        verifier.update(context);
        verifier.update(hash);
        if (!verifier.verify(signature)) throw new HandshakeException("invalid " + who + " signature");
    }

    private static byte[] mac(byte[] secret, byte[] salt, String label, byte[] hash) throws GeneralSecurityException {
        Mac mac = Mac.getInstance(MAC);
        mac.init(new SecretKeySpec(Hkdf.derive(MAC, salt, secret, bytes(label), 48), MAC));
        return mac.doFinal(hash);
    }

    private static void checkMac(byte[] secret, byte[] salt, String label, byte[] hash, byte[] received)
            throws GeneralSecurityException, HandshakeException {
        if (!MessageDigest.isEqual(mac(secret, salt, label, hash), received)) {
            throw new HandshakeException(label + " MAC mismatch");
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    /** SHA-384 over the server identity and every handshake frame, in order. */
    private static final class Transcript {
        private final ByteArrayOutputStream data = new ByteArrayOutputStream();

        Transcript(PublicKey serverIdentity) {
            data.writeBytes(Wire.encodeFields(VERSION, serverIdentity.getEncoded()));
        }

        void add(int type, byte[] payload) {
            data.writeBytes(Wire.frame(type, payload));
        }

        byte[] hashWith(byte[] extra) {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-384");
                digest.update(data.toByteArray());
                return digest.digest(extra);
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
