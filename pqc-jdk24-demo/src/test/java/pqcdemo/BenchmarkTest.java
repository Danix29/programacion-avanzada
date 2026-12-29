package pqcdemo;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BenchmarkTest {
    @Test
    void reportsEveryOperationAndTheMeasuredHandshakeSizes() throws Exception {
        String report = Benchmark.report(2, 3);
        for (String row : new String[] {"ML-KEM-768 encapsulate", "ML-DSA-65 sign", "X25519 encapsulate",
                "Ed25519 verify", "Full handshake", "ClientHello", "ServerHello", "ClientAuth"}) {
            assertTrue(report.contains(row), row);
        }
    }

    @Test
    void rejectsNonPositiveIterationCounts() {
        assertThrows(IllegalArgumentException.class, () -> Benchmark.report(0, 0));
    }
}
