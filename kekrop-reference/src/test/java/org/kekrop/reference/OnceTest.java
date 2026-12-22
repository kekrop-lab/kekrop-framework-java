package org.kekrop.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Once")
class OnceTest {

    // Pins REFERENCE-LOADING-2
    @Test
    @DisplayName(
            "many threads racing on first access run the supplier exactly once and all see its value")
    void supplierRunsOnceUnderContention() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        Once<Object> once =
                new Once<>(() -> {
                    runs.incrementAndGet();
                    return new Object();
                });
        int threads = 16;
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(
                        pool.submit(() -> {
                            start.await();
                            return once.get();
                        }));
            }
            start.countDown();
            Object first = results.getFirst().get();
            for (Future<Object> result : results) {
                assertThat(result.get()).isSameAs(first);
            }
        }

        assertThat(runs.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("a null supplier is rejected by the constructor")
    void nullSupplierIsRejected() {
        assertThatThrownBy(() -> new Once<>(nothing()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("supplier");
    }

    @Test
    @DisplayName("a supplier that returns null makes get throw and caches nothing")
    void nullFromSupplierIsRejectedAndNotCached() {
        AtomicInteger runs = new AtomicInteger();
        Once<String> once = new Once<>(() -> runs.incrementAndGet() < 3 ? null : "late");

        assertThatThrownBy(once::get)
                .isInstanceOf(NullPointerException.class)
                .hasMessage("supplier returned null");
        assertThatThrownBy(once::get)
                .isInstanceOf(NullPointerException.class)
                .hasMessage("supplier returned null");
        assertThat(once.get())
                .as("the supplier ran again, so nothing had been cached")
                .isEqualTo("late");
        assertThat(runs.get()).isEqualTo(3);
    }

    // Pins REFERENCE-LOADING-3
    @Test
    @DisplayName("a failing supplier rethrows its own exception on every access")
    void failureIsRethrownEachTime() {
        AtomicInteger runs = new AtomicInteger();
        Once<Object> once =
                new Once<>(() -> {
                    runs.incrementAndGet();
                    throw new KekropReferenceException("boom");
                });

        assertThatThrownBy(once::get)
                .isInstanceOf(KekropReferenceException.class)
                .hasMessage("boom");
        assertThatThrownBy(once::get)
                .isInstanceOf(KekropReferenceException.class)
                .hasMessage("boom");
        assertThat(runs.get()).isEqualTo(2);
    }

    /**
     * A null the data-flow inspection cannot see through: the fail-fast tests pass it on purpose, and a literal
     * {@code null} would be reported as a violated parameter contract.
     */
    private static <T> T nothing() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }
}
