# Advanced Programming — UAH (`programacion-avanzada`)

**Concurrent & distributed Java systems** (*Programación Avanzada · Universidad de Alcalá, GII · 2025–26*) — featuring ***Batalla de Hawkins***, a multithreaded Swing/RMI simulation with up to **1,500+ concurrent entities**, plus an independent **JDK 24+ post-quantum socket demo** (`ML-KEM-768` + `ML-DSA-65`).

![Java 21+](https://img.shields.io/badge/Java-21%2B%20%2F%2024%2B%20(PQC)-ED8B00?style=flat-square&logo=openjdk&logoColor=white)
![Java RMI](https://img.shields.io/badge/Java_RMI-Port_1099-0F172A?style=flat-square)
![Swing GUI](https://img.shields.io/badge/Swing-CRT_Telemetry_UI-1F6F3F?style=flat-square)
![PQC](https://img.shields.io/badge/PQC-ML--KEM--768_%2B_ML--DSA--65-B91C1C?style=flat-square)
![UAH](https://img.shields.io/badge/UAH-GII_2025--26-085041?style=flat-square)
[![License: MIT](https://img.shields.io/badge/License-MIT-334155?style=flat-square)](LICENSE)

---

## Live execution — *Batalla de Hawkins*

Captured directly from a live OpenJDK 21 execution under Xvfb (with **1,500 staggered child threads**, Demogorgon patrolling threads, active RMI registry on port `1099`, and real-time 1 Hz polling from `ClienteRemoto`):

![Batalla de Hawkins — Live concurrent server monitor](docs/screenshots/hawkins-server-live.png)

| Start screen (`InicioGUI`) | Remote RMI console (`ClienteRemoto`) |
|:---:|:---:|
| ![Batalla de Hawkins start screen](docs/screenshots/hawkins-inicio.png) | ![Batalla de Hawkins live RMI console](docs/screenshots/hawkins-rmi-live.png) |

*In the live snapshot above (`t ≈ 28 s`), `N0034` and `N0009` are preparing in Sótano Byers, 27 threads are synchronized at the 4 portals (`BOSQUE [12]`, `LABORATORIO [2]`, `CENTRO_COMERCIAL [5]`, `ALCANTARILLADO [8]`), `D0000` is patrolling Alcantarillado, 16 units of Vecna blood have been collected, and 2 subjects are held in the Hive — all replicated in real time to the remote RMI console.*

---

## Concurrency & synchronization architecture

```mermaid
flowchart LR
    subgraph Client["Remote Process (RMI Client)"]
        CLI["ClienteRemoto (Swing)<br/>1 Hz polling + emergency pause"]
    end
    subgraph Server["Simulation Core (JVM · port 1099)"]
        GUI["HawkinsGUI (EDT · 500 ms Timer)"]
        RMI["ServidorRemoto<br/>CopyOnWriteArrayList&lt;Demogorgon&gt;"]
        STATE["EstadoGlobal<br/>fair ReentrantReadWriteLock<br/>pause Condition + volatile flags"]
        PORTALS["4 × Portal<br/>CyclicBarrier (2/3/4/2) · Semaphore(1, fair)<br/>return-priority Condition"]
        ZONES["ZonaHawkins · 4 × ZonaUpsideDown · Colmena<br/>ReentrantLock · synchronized · AtomicInteger"]
        LOG["SistemaLog<br/>ReentrantLock → hawkins.txt"]
    end
    CLI <-->|"EstadoDTO / setPausado()"| RMI
    RMI --> STATE
    RMI --> ZONES
    PORTALS --> ZONES
    GUI --> ZONES
    GUI --> STATE
    ZONES --> LOG
```

### Synchronization primitives (verified in source)

| Module | Primitives used | Responsibility |
|---|---|---|
| [`zones/Portal.java`](batalla-de-hawkins/Hawkins/src/zones/Portal.java) | `CyclicBarrier`, `Semaphore(1, true)`, `ReentrantLock(true)`, `Condition`, `AtomicInteger` | Forms exact crossing groups (`BOSQUE`: 2, `LABORATORIO`: 3, `CENTRO_COMERCIAL`: 4, `ALCANTARILLADO`: 2), enforces single-file fair crossings, and prioritizes returning threads over outbound queues |
| [`state/EstadoGlobal.java`](batalla-de-hawkins/Hawkins/src/state/EstadoGlobal.java) | `ReentrantReadWriteLock(true)`, `ReentrantLock` + `Condition`, `AtomicInteger`, `volatile` | Coordinates global events (`writeLock` for `GestorEventos`, interruptible `readLock` for actors) and implements remote pause/resume from RMI |
| [`remote/ServidorRemoto.java`](batalla-de-hawkins/Hawkins/src/remote/ServidorRemoto.java) | `CopyOnWriteArrayList`, `UnicastRemoteObject`, `LocateRegistry` | Creates the embedded RMI registry on port `1099`, builds consistent `EstadoDTO` snapshots and serves Top-3 Demogorgon capture rankings |
| [`zones/Colmena.java`](batalla-de-hawkins/Hawkins/src/zones/Colmena.java) | `synchronized`, `AtomicInteger` | Tracks captured subjects, triggers Eleven rescues and spawns additional Demogorgons safely |
| [`zones/ZonaHawkins.java`](batalla-de-hawkins/Hawkins/src/zones/ZonaHawkins.java) · [`ZonaUpsideDown.java`](batalla-de-hawkins/Hawkins/src/zones/ZonaUpsideDown.java) | `ReentrantLock` | Guards concurrent occupancy lists across Calle Principal, Sótano Byers, Radio WSQK and the 4 Upside Down zones |
| [`model/Nino.java`](batalla-de-hawkins/Hawkins/src/model/Nino.java) · [`Demogorgon.java`](batalla-de-hawkins/Hawkins/src/model/Demogorgon.java) | `ReentrantLock`, `Condition`, `volatile`, `AtomicInteger` | Per-entity capture/rescue handoff, attack probability checks and capture counters |
| [`log/SistemaLog.java`](batalla-de-hawkins/Hawkins/src/log/SistemaLog.java) | `ReentrantLock`, static-holder singleton | Thread-safe, non-interleaved UTF-8 event logging to `hawkins.txt` with shutdown hook |

<details>
<summary><strong>Sample live event log (real execution excerpt — 232 lines in 28 s)</strong></summary>

```text
[30-12-2026 17:12:06] === Sistema Hawkins iniciado ===
[30-12-2026 17:12:06] Demogorgon Alpha D0000 inicia patrullaje
[30-12-2026 17:12:06] Iniciando creación escalonada de 1500 niños...
[30-12-2026 17:12:10] N0005 cruza portal LABORATORIO → Upside Down
[30-12-2026 17:12:16] N0005 recoge sangre de Vecna (total acumulado: 1)
[30-12-2026 17:12:16] N0005 cruza portal LABORATORIO → Hawkins
[30-12-2026 17:12:21] El demogorgon D0000 ataca al niño N0011 (capturas: 1)
[30-12-2026 17:12:21] N0011 está capturado en la Colmena, esperando a Eleven
[30-12-2026 17:12:23] El demogorgon D0000 ataca al niño N0004 (capturas: 2)
[30-12-2026 17:12:33] D0000 se desplaza a ALCANTARILLADO
[30-12-2026 17:12:34] D0000 ataca a N0014 pero el niño resiste (probabilidad 1/3)
```

</details>

---

## Post-quantum extension — [`pqc-jdk24-demo/`](pqc-jdk24-demo/)

Independent extension (not part of the graded coursework) demonstrating **mutually authenticated post-quantum key establishment over raw TCP sockets** using only standard JDK 24+ cryptographic providers:

- **Algorithms:** `ML-KEM-768` ([FIPS 203](https://csrc.nist.gov/pubs/fips/203/final) / [JEP 496](https://openjdk.org/jeps/496)) for ephemeral forward-secret key exchange + `ML-DSA-65` ([FIPS 204](https://csrc.nist.gov/pubs/fips/204/final) / [JEP 497](https://openjdk.org/jeps/497)) for transcript authentication + `HKDF-SHA-384` + `AES-256-GCM` record layer.
- **Measured handshake payload:** **11,140 B** total across `ClientHello` (`1,265 B`), `ServerHello` (`4,498 B`), `ClientAuth` (`5,348 B`) and acceptance record (`29 B`).
- **Verification:** **42 JUnit 5 tests** covering RFC 5869 HKDF vectors, single-bit MITM tampering, replay/reflection attacks, concurrent clients and deadline enforcement.
- **Full protocol diagram, benchmarks and security caveats:** see [`pqc-jdk24-demo/README.md`](pqc-jdk24-demo/README.md). *(Educational demo — not audited, not TLS.)*

---

## Coursework modules

| Directory | Description | Stack |
|---|---|---|
| [`batalla-de-hawkins/`](batalla-de-hawkins/) | Full Java Swing + RMI distributed concurrency simulation (`Main`, `model`, `zones`, `state`, `log`, `remote`, `gui`) + submitted PDF report | Java 21 · Swing · RMI · Ant |
| [`pqc-jdk24-demo/`](pqc-jdk24-demo/) | Standalone post-quantum TCP socket handshake & benchmark suite (42 JUnit 5 tests) | Java 24+ · JEP 496/497 |
| [`docs/screenshots/`](docs/screenshots/) | Live-rendered captures of `InicioGUI`, `HawkinsGUI` and `ClienteRemoto` | PNG (captured under Xvfb) |

---

## Build & run

### Batalla de Hawkins (Linux / macOS)

```bash
cd batalla-de-hawkins/Hawkins
mkdir -p /tmp/hawkins-classes
javac -encoding UTF-8 -cp lib/AbsoluteLayout.jar -d /tmp/hawkins-classes $(find src -name "*.java")
cp -r src/gui/img /tmp/hawkins-classes/gui/
cp -r src/remote/img /tmp/hawkins-classes/remote/
java -cp /tmp/hawkins-classes:lib/AbsoluteLayout.jar Main
```

*(On Windows use `;` instead of `:` in `-cp`, or open `batalla-de-hawkins/Hawkins/` directly in NetBeans and press `F6`.)*

### Post-quantum socket demo (JDK 24+)

```bash
cd pqc-jdk24-demo
java Build.java check
java Build.java test
java Build.java bench 2000
```

---

## Syllabus coverage

- Thread lifecycle, cooperative interruption, daemons and graceful shutdown
- Mutual exclusion (`synchronized`, `ReentrantLock`), fairness and read/write locks (`ReentrantReadWriteLock`)
- Coordination primitives: `Semaphore`, `CyclicBarrier`, `Condition` variables and lock-free atomics
- Swing Event Dispatch Thread (EDT) discipline & periodic snapshots (`javax.swing.Timer`)
- Distributed objects with **Java RMI** (registry bootstrapping, remote interfaces, serializable DTOs)

---

<sub>Programación Avanzada · Grado en Ingeniería Informática · Universidad de Alcalá (2025–26) · [MIT License](LICENSE)</sub>
