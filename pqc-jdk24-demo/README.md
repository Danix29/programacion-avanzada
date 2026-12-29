# pqc-jdk24-demo

Post-quantum authentication and key establishment over a plain Java socket, using only the JDK's own
providers: **ML-KEM-768** ([FIPS 203](https://csrc.nist.gov/pubs/fips/203/final),
[JEP 496](https://openjdk.org/jeps/496)) and **ML-DSA-65**
([FIPS 204](https://csrc.nist.gov/pubs/fips/204/final), [JEP 497](https://openjdk.org/jeps/497)).

Independent of the coursework in this repository. **Educational demo: not audited, not TLS, do not use
it to protect real data.**

## Requirements

- **JDK 24 or newer** to build and run.
- No Maven or Gradle. The only third-party artifact is the JUnit console launcher (tests only),
  downloaded from Maven Central into `.cache/` and checked against a pinned SHA-256.

`Build.java` runs on any JDK 11+, looks for a suitable JDK (`PQC_JDK_HOME`, `JAVA_HOME`, the running
JVM and the usual install folders) and exits with status 2 if there is none:

```bash
java Build.java check                 # which JDK will be used
java Build.java test                  # compile and run the JUnit 5 suite
java Build.java bench 2000            # sizes and timings on your machine
```

Offline, point `PQC_JUNIT_JAR` at a local `junit-platform-console-standalone-1.13.4.jar`.

## Run it between two processes

```bash
java Build.java run keygen keys server
java Build.java run keygen keys client

# terminal 1
java Build.java run server 127.0.0.1 7443 keys server keys/client.pub

# terminal 2
java Build.java run client 127.0.0.1 7443 keys client keys/server.pub "hello"
```

For two machines, bind the server to its LAN address and copy **only the `.pub` files** across, over a
channel you already trust. `run` rebuilds `out/`; on Windows, where a running JVM can lock it, start
extra processes with `java -cp out pqcdemo.Main ...` using the JDK 24+ `java`.

## Protocol

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Server
    Note over C,S: Each side holds an ML-DSA-65 key and has pinned the other's public key
    C->>S: ClientHello: version, nonceC, ephemeral ML-KEM-768 public key
    Note over S: encapsulate
    S->>C: ServerHello: nonceS, ciphertext, ML-DSA signature, HMAC
    Note over C: verify, decapsulate
    C->>S: ClientAuth: client public key, ML-DSA signature, HMAC
    Note over S: trusted key? verify
    S->>C: "accepted" (first AES-256-GCM record)
    C->>S: application records
    S->>C: echo
```

| Aspect | Choice |
|---|---|
| Server and client authentication | ML-DSA-65 signature over a SHA-384 transcript hash, with a different context label per role |
| Transcript | Starts with the server identity key, then every handshake frame in order |
| Forward secrecy | New ML-KEM key pair for every connection |
| Key derivation | HKDF-SHA-384 (RFC 5869), separate keys per direction |
| Key confirmation | HMAC-SHA-384 finished values from both sides |
| Records | AES-256-GCM, implicit sequence-number nonce, authenticated close |
| Trust | Public keys pinned out of band; no certificates, no PKI |

HKDF is implemented here (`Hkdf.java`, tested against an RFC 5869 vector) because `javax.crypto.KDF`
is still a preview API on JDK 24.

The signature is applied to `context label || SHA-384(transcript)` with the standard (pure) ML-DSA
and an empty FIPS 204 context string.

## Sizes

Raw sizes come from FIPS 203/204; encoded sizes are what `getEncoded()` returns on Temurin 25.

| Object | Raw (bytes) | JDK encoding (bytes) | Classical counterpart |
|---|---:|---:|---|
| ML-KEM-768 public key | 1184 | 1206 (X.509) | X25519: 32 / 44 |
| ML-KEM-768 ciphertext | 1088 | 1088 | X25519: 32 |
| ML-KEM-768 shared secret | 32 | 32 | X25519: 32 |
| ML-KEM-768 private key | 2400 (expanded) | 86 (PKCS#8, seed) | X25519: 32 / 48 |
| ML-DSA-65 public key | 1952 | 1974 (X.509) | Ed25519: 32 / 44 |
| ML-DSA-65 signature | 3309 | 3309 | Ed25519: 64 |
| ML-DSA-65 private key | 4032 (expanded) | 54 (PKCS#8, seed) | Ed25519: 32 / 48 |

JDK 25 stores private keys as seeds. Other releases may default to a different private key encoding,
so generate and load key files with the same JDK.

| Handshake message | Bytes (frame header included) |
|---|---:|
| ClientHello | 1265 |
| ServerHello | 4498 |
| ClientAuth | 5348 |
| Acceptance record | 29 |
| **Total TCP payload** | **11140** |

About 11 KB per handshake, almost all of it ML-DSA signatures, the client public key and the KEM
material. That spans several TCP segments, which matters on lossy or high-latency links.

## Performance

One run of `java Build.java bench 2000`: Temurin 25.0.5.1, Windows 11, Intel Core i7-14700HX, 32 GB,
2000 warm-up and 2000 measured iterations, single thread.

| Operation | median (µs) | p95 (µs) |
|---|---:|---:|
| ML-KEM-768 keygen | 58 | 128 |
| ML-KEM-768 encapsulate | 100 | 141 |
| ML-KEM-768 decapsulate | 80 | 158 |
| X25519 keygen | 156 | 240 |
| X25519 encapsulate (`DHKEM`) | 329 | 546 |
| X25519 decapsulate (`DHKEM`) | 312 | 599 |
| ML-DSA-65 keygen | 257 | 385 |
| ML-DSA-65 sign | 682 | 2196 |
| ML-DSA-65 verify | 284 | 524 |
| Ed25519 keygen | 387 | 628 |
| Ed25519 sign | 837 | 1225 |
| Ed25519 verify | 1021 | 1293 |
| Full handshake (loopback, mutual auth) | 3765 | 6105 |

How to read it:

- These are **indicative** figures from a hand-written harness, not JMH. Medians of individual
  operations moved by up to about 70 % between runs on the same machine, and the handshake median
  ranged from roughly 3.8 to 6.4 ms.
- The classical rows compare **JDK implementations**, not the algorithms' intrinsic cost. Optimised
  native libraries give a different picture, especially for X25519 and Ed25519.
- ML-DSA signing uses rejection sampling, hence the long tail at p95.
- The handshake includes TCP connect and close. It is noticeably slower than the sum of its
  primitives; that overhead has not been profiled.

## Tests

42 JUnit 5 tests: algorithm sizes, the HKDF vector, strict framing and length limits, key storage,
record tampering / replay / reflection / truncation, a man in the middle flipping single bits in each
handshake message, impersonation of either side, concurrent clients, garbage input, the handshake
deadline, the CLI and the benchmark report.

Run so far only on Temurin 25.0.5.1 on Windows 11 (compiled with `--release 24`). Not yet run on a
JDK 24 runtime, Linux or macOS.

## Security limitations

- **Not hybrid.** Real deployments currently pair ML-KEM with a classical exchange (for example
  X25519MLKEM768), so that a flaw in either one is not enough.
- **Private key files are unencrypted.** On POSIX they are created `0600`; on Windows they inherit the
  folder's permissions. `keys/` is git-ignored.
- **Pre-authentication cost.** The server encapsulates and signs before it knows who the client is.
  Connections are capped at 64 and the handshake at 10 s, but there is no per-address rate limiting.
- **No identity privacy.** The client public key travels in the clear.
- **No rekeying, resumption or key rotation / revocation.**
- **Side channels** depend entirely on the JDK providers, and Java gives no reliable way to erase
  secrets from memory.
