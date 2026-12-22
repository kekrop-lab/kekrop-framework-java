package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What happens to a provider whose {@code acquire} fails part way: it is released, and the release
 * never becomes the exception the consumer sees.
 *
 * <p><b>Why this drives {@link KekropDatabaseExtension#acquireOrRelease} directly rather than
 * {@code acquireProvider}.</b> The candidate list is built inside the extension, and reaching this
 * branch through the fixture's own surface means a provider whose {@code acquire} actually fails.
 * {@link EnvironmentDatabaseProvider} never does — it acquires nothing, and its {@code close} is a
 * no-op. {@link TestcontainersDatabaseProvider}, the second candidate added, genuinely does:
 * a container that cannot start fails there, and the failure travels this exact path. But provoking it
 * needs a Docker daemon, which this module's tests deliberately never require (the container
 * mode is exercised by kekrop-database-it, which starts its own PostgreSQL), so through the fixture's
 * surface the branch is reachable in principle and not exercisable here. Opening the candidate list up
 * for injection was rejected: it would be new public API on a published artifact, added purely for
 * observability. The package-private seam is the smaller answer, and it is the only one that reaches this branch with no daemon at all.
 *
 * <p>own {@code TestcontainersDatabaseProviderTest} carries the complementary half against
 * the real second provider — that a failing {@code close} is not retried, on a stub container — so the
 * suppressed-exception mechanic this class pins and the ordering that mechanic relies on each have an
 * oracle of their own.
 *
 * <p>(This paragraph named {@code kekrop-lifecycle}'s SPI as where the second provider would arrive,
 * until corrected it. {@code kekrop-lifecycle} is the precedent for the suppressed-exception
 * <i>mechanic</i> this test pins, which is how the module doc's parallel paragraph already put it — not
 * the module the second provider was ever going to arrive in.)
 */
class KekropDatabaseExtensionProviderCleanupTest {

    // Pins DATABASE-TESTKIT-FIXTURE-7
    @Test
    @DisplayName("a provider whose acquire() fails is released")
    void aFailedAcquisitionReleasesTheProvider() {
        // try-with-resources is a harmless, defensive second close here: acquireOrRelease already
        // releases the provider on a failed acquire(), and FailingProvider's own close() is
        // idempotent
        // (no cleanupFailure in this test), so the redundant close changes nothing this test
        // asserts.
        try (FailingProvider provider =
                new FailingProvider(new KekropTestkitException("acquire failed"), null)) {

            assertThatThrownBy(() -> KekropDatabaseExtension.acquireOrRelease(provider))
                    .isInstanceOf(KekropTestkitException.class)
                    .hasMessage("acquire failed");
            assertThat(provider.closed).isTrue();
        }
    }

    // Pins DATABASE-TESTKIT-FIXTURE-7
    @Test
    @DisplayName("a failing close() is suppressed, never substituted for the acquire failure")
    // Not wrapped in try-with-resources: this provider's close() deliberately throws to prove the
    // suppressed-exception contract above; a second close() from an outer resource clause would
    // escape
    // this test as an uncaught IllegalStateException instead of being suppressed. The suppression
    // is deliberately a
    // point suppression at the site.
    @SuppressWarnings("resource") // close() throws by design; a second close would escape uncaught
    void aFailingCloseDoesNotMaskTheAcquireFailure() {
        KekropTestkitException acquireFailure =
                new KekropTestkitException("no database: set MYAPP_IT_JDBC_URL");
        IllegalStateException cleanupFailure =
                new IllegalStateException("container refused to stop");
        FailingProvider provider = new FailingProvider(acquireFailure, cleanupFailure);

        assertThatThrownBy(() -> KekropDatabaseExtension.acquireOrRelease(provider))
                .isSameAs(acquireFailure)
                .hasSuppressedException(cleanupFailure);
        assertThat(provider.closed).isTrue();
    }

    // Pins DATABASE-TESTKIT-FIXTURE-7
    @Test
    @DisplayName("a successful acquisition returns its settings and releases nothing")
    void aSuccessfulAcquisitionKeepsTheProvider() {
        FailingProvider provider = new FailingProvider(null, null);

        assertThat(KekropDatabaseExtension.acquireOrRelease(provider))
                .isEqualTo(new ConnectionSettings("jdbc:stub:acquired", null, null));
        assertThat(provider.closed).isFalse();
    }

    /**
     * A hand-written stub rather than a mock: {@link TestDatabaseProvider} is a plain contract with no
     * infrastructure behind it, and what this suite needs from it — throw this from {@code acquire()},
     * throw that from {@code close()}, record that {@code close()} ran — is three fields and no
     * behaviour. It stands in for the Testcontainers provider this branch exists for, whose {@code
     * close()} genuinely stops a container and can genuinely fail while doing so.
     */
    private static final class FailingProvider implements TestDatabaseProvider {

        private final @Nullable RuntimeException acquireFailure;
        private final @Nullable RuntimeException cleanupFailure;
        private boolean closed;

        private FailingProvider(
                @Nullable RuntimeException acquireFailure,
                @Nullable RuntimeException cleanupFailure) {
            this.acquireFailure = acquireFailure;
            this.cleanupFailure = cleanupFailure;
        }

        @Override
        public @NotNull String id() {
            return "failing";
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public @NotNull String remedy() {
            return "remedy for the failing stub";
        }

        @Override
        public @NotNull ConnectionSettings acquire() {
            if (acquireFailure != null) {
                throw acquireFailure;
            }
            return new ConnectionSettings("jdbc:stub:acquired", null, null);
        }

        @Override
        public void close() {
            closed = true;
            if (cleanupFailure != null) {
                throw cleanupFailure;
            }
        }
    }
}
