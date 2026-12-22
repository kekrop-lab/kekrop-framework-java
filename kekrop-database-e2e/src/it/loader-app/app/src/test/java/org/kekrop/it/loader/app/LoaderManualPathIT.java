package org.kekrop.it.loader.app;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.kekrop.database.KekropDatabaseException;
import org.kekrop.database.core.KekropDatabase;
import org.kekrop.database.core.config.KekropDatabaseConfig;
import org.kekrop.it.loader.consumer.LoaderConsumerModule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * "the manual path still works" — an application in
 * this same sandbox that never calls {@link org.kekrop.lifecycle.KekropLifecycle#start} keeps opening
 * the database by hand exactly as, unaffected by {@code consumer-module}'s own {@code
 * KekropModule} ServiceLoader registration sitting on this very classpath. This test never references
 * {@link org.kekrop.lifecycle.KekropLifecycle}, {@link org.kekrop.lifecycle.KekropModuleLoader} or
 * {@link org.kekrop.lifecycle.KekropModuleRegistry} at all — the point is that nothing about the
 * lifecycle SPI needs to run for the hand-written {@code open}/{@code close} to keep working.
 */
class LoaderManualPathIT {

    @BeforeEach
    void resetConsumerModule() {
        // Not strictly needed for this test's own assertions (it never touches the loader), but keeps
        // this class's own state independent of whichever *IT ran before it in this shared-fork JVM.
        LoaderConsumerModule.reset();
    }

    @AfterEach
    void deregisterAnyStillOpenDatabase() {
        try {
            KekropDatabase.get().close();
        } catch (KekropDatabaseException noneOpen) {
            // Already closed by the test itself — the expected case.
        }
    }

    // Pins DATABASE-E2E-LOADER-8
    @Test
    void anApplicationThatNeverCallsTheLoaderStillOpensAndClosesTheDatabaseByHand() {
        KekropDatabaseConfig config = LoaderAppDatabaseConfigs.fromEnvironment();

        KekropDatabase opened = KekropDatabase.open(config);
        try {
            assertThat(KekropDatabase.get())
                    .as("the manually-opened database must be reachable exactly as before")
                    .isSameAs(opened);
            // The consumer-shaped module's init() was never invoked: nothing here called the loader.
            assertThat(LoaderConsumerModule.initCount())
                    .as("consumer-module's presence on the classpath must not, by itself, run anything")
                    .isEqualTo(0);
        } finally {
            opened.close();
        }

        assertThatThrownBy(KekropDatabase::get)
                .as("a hand-closed database must be gone from the static registry, exactly as before "
                        + "the lifecycle SPI ever existed")
                .isInstanceOf(KekropDatabaseException.class);
    }
}
