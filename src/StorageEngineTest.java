import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class StorageEngineTest {

    private final StorageEngine storage = new StorageEngine();

    @Test
    void getOfMissingKeyReturnsNull() {
        assertNull(storage.get("missing"));
    }

    @Test
    void setThenGetReturnsTheValue() {
        storage.set("name", "Ilai");
        assertEquals("Ilai", storage.get("name"));
    }

    @Test
    void setOverwritesAnExistingValue() {
        storage.set("name", "Ilai");
        storage.set("name", "Amir");
        assertEquals("Amir", storage.get("name"));
    }

    @Test
    void keysAreIndependent() {
        storage.set("a", "1");
        storage.set("b", "2");
        assertEquals("1", storage.get("a"));
        assertEquals("2", storage.get("b"));
    }

    @Test
    void delOfExistingKeyReturnsTrueAndRemovesIt() {
        storage.set("name", "Ilai");
        assertTrue(storage.del("name"));
        assertNull(storage.get("name"));
    }

    @Test
    void delOfMissingKeyReturnsFalse() {
        assertFalse(storage.del("missing"));
    }

    @Test
    void delTwiceReturnsFalseTheSecondTime() {
        storage.set("name", "Ilai");
        assertTrue(storage.del("name"));
        assertFalse(storage.del("name"));
    }

    // ---- incr ----

    @Test
    void incrOfMissingKeyCreatesItWithOne() {
        assertEquals(1L, storage.incr("counter"));
        assertEquals("1", storage.get("counter"));
    }

    @Test
    void incrAddsOneEachTime() {
        storage.incr("counter");
        storage.incr("counter");
        assertEquals(3L, storage.incr("counter"));
        assertEquals("3", storage.get("counter"));
    }

    @Test
    void incrWorksOnAnExistingNumber() {
        storage.set("counter", "41");
        assertEquals(42L, storage.incr("counter"));
    }

    @Test
    void incrWorksOnNegativeNumbers() {
        storage.set("counter", "-5");
        assertEquals(-4L, storage.incr("counter"));
    }

    @Test
    void incrRejectsAValueThatIsNotAWholeNumberAndLeavesItAlone() {
        for (String bad : List.of("abc", "1.5", "", " 5", "+5", "007", "99999999999999999999")) {
            storage.set("k", bad);
            assertThrows(NumberFormatException.class, () -> storage.incr("k"));
            assertEquals(bad, storage.get("k"));
        }
    }

    @Test
    void incrAtTheLargestLongOverflowsAndLeavesTheValueAlone() {
        String largest = Long.toString(Long.MAX_VALUE);
        storage.set("k", largest);
        assertThrows(ArithmeticException.class, () -> storage.incr("k"));
        assertEquals(largest, storage.get("k"));
    }

    @Test
    void concurrentIncrsDoNotLoseUpdates() throws Exception {
        int threads = 16;
        int perThread = 1000;
        ExecutorService workers = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> done = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                done.add(workers.submit(() -> {
                    for (int j = 0; j < perThread; j++) {
                        storage.incr("counter");
                    }
                }));
            }
            for (Future<?> f : done) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            workers.shutdownNow();
        }
        assertEquals(Long.toString((long) threads * perThread), storage.get("counter"));
    }
}
