package org.kekrop.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.paging.KekropPage;
import org.kekrop.paging.KekropPagingException;
import org.kekrop.reference.Fixtures.AuthPermission;
import org.kekrop.reference.Fixtures.BillingPermission;
import org.kekrop.reference.Fixtures.CountedEnum;
import org.kekrop.reference.Fixtures.DualReference;
import org.kekrop.reference.Fixtures.Level;
import org.kekrop.reference.Fixtures.LevelEnum;
import org.kekrop.reference.Fixtures.Permission;
import org.kekrop.reference.Fixtures.SpecialPermission;
import org.kekrop.reference.Fixtures.SuperPermission;
import org.kekrop.reference.Fixtures.Tagged;
import org.kekrop.reference.Fixtures.Unregistered;

/**
 * {@link References} against the ServiceLoader registrations in this module's test resources — the
 * hand-registered stand-in for what {@code kekrop-reference-handler} will generate.
 */
@DisplayName("References")
class ReferencesTest {

    private static final List<String> PERMISSION_KEYS =
            List.of(
                    "billing.invoice.read",
                    "dual.one",
                    "special.root",
                    "user.read",
                    "user.write",
                    "zz.last");

    // Pins REFERENCE-LOOKUP-1
    @Test
    @DisplayName("get finds an element by key and returns null when absent")
    void getByKey() {
        assertThat(References.get(Permission.class, "user.read"))
                .isSameAs(AuthPermission.USER_READ);
        assertThat(References.get(Permission.class, "billing.invoice.read"))
                .isSameAs(BillingPermission.INVOICE_READ);
        assertThat(References.get(Permission.class, "no.such.key")).isNull();
    }

    // Pins REFERENCE-LOOKUP-2
    @Test
    @DisplayName("contains mirrors get")
    void containsByKey() {
        assertThat(References.contains(Permission.class, "user.write")).isTrue();
        assertThat(References.contains(Permission.class, "no.such.key")).isFalse();
    }

    // Pins REFERENCE-COLLECTION-3, REFERENCE-ORDERING-1
    @Test
    @DisplayName(
            "two enums from different modules merge into one collection ordered by key, not by registration")
    void mergedAndOrderedByKey() {
        List<Permission> all = References.all(Permission.class);

        assertThat(all).extracting(Permission::key).containsExactlyElementsOf(PERMISSION_KEYS);
        assertThat(all).contains(AuthPermission.USER_READ, BillingPermission.ZZ_LAST);
    }

    // Pins REFERENCE-LOOKUP-3
    @Test
    @DisplayName("all returns an immutable list")
    void allIsImmutable() {
        List<Permission> all = References.all(Permission.class);

        assertThatThrownBy(() -> all.add(AuthPermission.USER_READ))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    // Pins REFERENCE-ORDERING-1
    @Test
    @DisplayName("keys order by natural ordering of K, not by their text")
    void naturalKeyOrdering() {
        assertThat(References.all(Level.class))
                .containsExactly(LevelEnum.ONE, LevelEnum.TWO, LevelEnum.TEN);
        assertThat(References.get(Level.class, 10)).isSameAs(LevelEnum.TEN);
    }

    // Pins REFERENCE-COLLECTION-1
    @Test
    @DisplayName("an enum implementing two reference interfaces lands in both collections")
    void enumInTwoCollections() {
        assertThat(References.all(Tagged.class)).containsExactly(DualReference.DUAL_ONE);
        assertThat(References.all(Permission.class)).contains(DualReference.DUAL_ONE);
    }

    // Pins REFERENCE-COLLECTION-2
    @Test
    @DisplayName("an enum implementing a sub-interface lands in the sub-interface and its parent")
    void enumInParentAndSubInterface() {
        assertThat(References.all(SpecialPermission.class)).containsExactly(SuperPermission.ROOT);
        assertThat(References.all(Permission.class)).contains(SuperPermission.ROOT);
        assertThat(References.get(Permission.class, "special.root")).isSameAs(SuperPermission.ROOT);
    }

    // Pins REFERENCE-COLLECTION-4
    @Test
    @DisplayName("a type nobody contributed to is an empty collection, not an error")
    void unknownTypeIsEmpty() {
        assertThat(References.all(Unregistered.class)).isEmpty();
        assertThat(References.get(Unregistered.class, "x")).isNull();
        assertThat(References.contains(Unregistered.class, "x")).isFalse();
        assertThat(References.page(Unregistered.class, 0, 10).items()).isEmpty();
        assertThat(References.page(Unregistered.class, 0, 10).countTotal()).isZero();
    }

    // Pins REFERENCE-PAGING-1
    @Test
    @DisplayName("page returns the requested slice in key order with the total count")
    void pageSlices() {
        KekropPage<Permission> first = References.page(Permission.class, 0, 4);
        KekropPage<Permission> second = References.page(Permission.class, 1, 4);

        assertThat(first.items())
                .extracting(Permission::key)
                .containsExactly("billing.invoice.read", "dual.one", "special.root", "user.read");
        assertThat(second.items())
                .extracting(Permission::key)
                .containsExactly("user.write", "zz.last");
        assertThat(first.countTotal()).isEqualTo(6);
        assertThat(second.countTotal()).isEqualTo(6);
    }

    // Pins REFERENCE-PAGING-2
    @Test
    @DisplayName("a page past the end has no items but still reports the total")
    void pagePastTheEnd() {
        KekropPage<Permission> page = References.page(Permission.class, 5, 4);

        assertThat(page.items()).isEmpty();
        assertThat(page.countTotal()).isEqualTo(6);
    }

    // Pins REFERENCE-PAGING-3
    @Test
    @DisplayName("a page whose offset would overflow int is past the end, not a wrapped slice")
    void pageOffsetDoesNotOverflow() {
        KekropPage<Permission> page =
                References.page(Permission.class, Integer.MAX_VALUE, Integer.MAX_VALUE);

        assertThat(page.items()).isEmpty();
        assertThat(page.countTotal()).isEqualTo(6);
    }

    // Pins REFERENCE-PAGING-4
    @Test
    @DisplayName("filtered page applies the filter before paging and counts filtered items")
    void filteredPage() {
        KekropPage<Permission> page =
                References.page(Permission.class, p -> p.key().startsWith("user."), 0, 1);

        assertThat(page.items()).containsExactly(AuthPermission.USER_READ);
        assertThat(page.countTotal()).isEqualTo(2);

        KekropPage<Permission> next =
                References.page(Permission.class, p -> p.key().startsWith("user."), 1, 1);
        assertThat(next.items()).containsExactly(AuthPermission.USER_WRITE);

        KekropPage<Permission> past =
                References.page(Permission.class, p -> p.key().startsWith("user."), 2, 1);
        assertThat(past.items()).isEmpty();
        assertThat(past.countTotal()).isEqualTo(2);
    }

    // Pins REFERENCE-PAGING-6
    @Test
    @DisplayName("page rejects a negative page and a size below 1 exactly like fetchPage")
    void pageArgumentChecks() {
        assertThatThrownBy(() -> References.page(Permission.class, -1, 10))
                .isInstanceOf(KekropPagingException.class)
                .hasMessage("page(...) rejects a negative page number: -1.");
        assertThatThrownBy(() -> References.page(Permission.class, 0, 0))
                .isInstanceOf(KekropPagingException.class)
                .hasMessage("page(...) rejects a page size below 1: 0.");
        assertThatThrownBy(() -> References.page(Permission.class, p -> true, 0, -3))
                .isInstanceOf(KekropPagingException.class)
                .hasMessage("page(...) rejects a page size below 1: -3.");
    }

    // Pins REFERENCE-LOOKUP-4
    @Test
    @DisplayName(
            "a key of a type the collection's keys cannot be compared with is absent, never a ClassCastException")
    void keyOfAnUnrelatedTypeIsAbsent() throws Exception {
        // The signatures forbid this call at compile time, so it goes through reflection like a raw
        // caller.
        Method get = References.class.getMethod("get", Class.class, Comparable.class);
        Method contains = References.class.getMethod("contains", Class.class, Comparable.class);

        assertThat(get.invoke(null, Level.class, "ten")).isNull();
        assertThat(contains.invoke(null, Level.class, "ten")).isEqualTo(false);
        assertThat(get.invoke(null, Permission.class, 10)).isNull();
        assertThat(contains.invoke(null, Permission.class, 10)).isEqualTo(false);
    }

    // Pins REFERENCE-PAGING-5
    @Test
    @DisplayName(
            "the filter is called once per element of the whole collection, in key order, on the calling thread")
    void filterRunsOverTheWholeCollectionOnTheCallingThread() throws Exception {
        try (ExecutorService caller = Executors.newSingleThreadExecutor()) {
            Thread callerThread = caller.submit(Thread::currentThread).get();
            // Page 0 of size 1 and a page far past the end both still scan every element.
            for (int page : new int[] {0, 50}) {
                List<String> seenKeys = new ArrayList<>();
                List<Thread> seenThreads = new ArrayList<>();

                caller.submit(() ->
                                References.page(
                                        Permission.class,
                                        element -> {
                                            seenKeys.add(element.key());
                                            seenThreads.add(Thread.currentThread());
                                            return true;
                                        },
                                        page,
                                        1))
                        .get();

                assertThat(seenKeys).as("page " + page).containsExactlyElementsOf(PERMISSION_KEYS);
                assertThat(seenThreads)
                        .as("page " + page)
                        .hasSize(PERMISSION_KEYS.size())
                        .allSatisfy(thread -> assertThat(thread).isSameAs(callerThread));
            }
            assertThat(callerThread).isNotSameAs(Thread.currentThread());
        }
    }

    @Test
    @DisplayName(
            "page rejects a null filter before checking page and size, and a null type once they passed")
    void pageRejectsNullFilterAndNullType() {
        assertThatThrownBy(() -> References.page(Permission.class, nothing(), -1, 0))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("filter");
        assertThatThrownBy(() -> References.page(nothing(), 0, 1))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("type");
        assertThatThrownBy(() -> References.page(nothing(), element -> true, 0, 1))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("type");
        assertThatThrownBy(() -> References.page(nothing(), -1, 1))
                .as("the page check comes first, so the type is not looked at yet")
                .isInstanceOf(KekropPagingException.class);
    }

    // Pins REFERENCE-LOADING-6
    @Test
    @DisplayName(
            "registrations are discovered through the loader of References, not the context loader")
    void registrationsComeFromTheLoaderOfReferences() throws Exception {
        Thread current = Thread.currentThread();
        ClassLoader original = current.getContextClassLoader();
        try (IsolatedClasspath isolated = new IsolatedClasspath();
                URLClassLoader blind =
                        new URLClassLoader(new URL[0], ClassLoader.getPlatformClassLoader())) {
            Class<?> references = isolated.load(References.class.getName());
            Class<?> permission = isolated.load(Permission.class.getName());
            // A context loader that sees no registration at all must change nothing.
            current.setContextClassLoader(blind);

            List<?> all =
                    (List<?>) references.getMethod("all", Class.class).invoke(null, permission);

            assertThat(all).hasSize(PERMISSION_KEYS.size());
            assertThat(all)
                    .allSatisfy(element ->
                            assertThat(element.getClass().getClassLoader())
                                    .isSameAs(isolated.loader()));
            assertThat(all.getFirst().getClass().getClassLoader())
                    .isNotSameAs(Permission.class.getClassLoader());
        } finally {
            current.setContextClassLoader(original);
        }
    }

    // Pins REFERENCE-LOADING-1
    @Test
    @DisplayName("concurrent first access builds the collections once")
    void concurrentAccessBuildsOnce() throws Exception {
        // A fresh copy of the classes (IsolatedClasspath), so the first access really is the race —
        // never a load another test already did in the shared JVM.
        try (IsolatedClasspath isolated = new IsolatedClasspath()) {
            assertThat(isolated.countedKeyCalls()).as("before first access").isZero();
            Class<?> references = isolated.load(References.class.getName());
            Class<?> permission = isolated.load(Permission.class.getName());
            Method all = references.getMethod("all", Class.class);

            int threads = 16;
            try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> results = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    results.add(
                            pool.submit(() -> {
                                start.await();
                                return ((List<?>) all.invoke(null, permission)).size();
                            }));
                }
                start.countDown();
                for (Future<Integer> result : results) {
                    assertThat(result.get()).isEqualTo(PERMISSION_KEYS.size());
                }
            }

            // key() is read once per constant per build, and only by the build: a second build
            // would
            // double this counter.
            assertThat(isolated.countedKeyCalls()).isEqualTo(CountedEnum.values().length);
        }
    }

    /**
     * A null the data-flow inspection cannot see through: the fail-fast tests pass it on purpose, and a literal
     * {@code null} would be reported as a violated parameter contract.
     */
    private static <T> T nothing() {
        return new java.util.concurrent.atomic.AtomicReference<T>().get();
    }
}
