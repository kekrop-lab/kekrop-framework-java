package org.kekrop.lifecycle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.Collections;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Bucket-A contract oracle for {@link KekropModule}'s defaulted members. A module declaring nothing
 * beyond {@link KekropModule#id()} and
 * {@link KekropModule#init(KekropModuleRegistry)} must still be a legal, no-op-shutdown, no-ordering
 * participant.
 */
@DisplayName("KekropModule contract")
class KekropModuleContractTest {

    private static final class MinimalModule implements KekropModule {
        @Override
        @NotNull
        public String id() {
            return "minimal-module";
        }

        @Override
        public void init(@NotNull KekropModuleRegistry registry) {
            // Nothing to do: this module only exists to pin the interface's defaults.
        }
    }

    @Test
    @DisplayName("after() defaults to an empty set — no ordering constraint")
    // Pins LIFECYCLE-MODULE-2.
    void afterDefaultsToEmpty() {
        Set<Class<? extends KekropModule>> after = new MinimalModule().after();

        assertThat(after).isEqualTo(Collections.emptySet());
    }

    @Test
    @DisplayName(
            "started() defaults to a no-op — a module with no post-init() work declares nothing")
    // Pins LIFECYCLE-MODULE-3.
    void startedDefaultsToNoOp() {
        assertThatCode(() -> new MinimalModule().started()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("stopping() defaults to a no-op — a module with no work to stop declares nothing")
    // Pins LIFECYCLE-MODULE-3.
    void stoppingDefaultsToNoOp() {
        assertThatCode(() -> new MinimalModule().stopping()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("shutdown() defaults to a no-op — a module with nothing to close declares nothing")
    // Pins LIFECYCLE-MODULE-3.
    void shutdownDefaultsToNoOp() {
        assertThatCode(() -> new MinimalModule().shutdown()).doesNotThrowAnyException();
    }

    @Test
    @DisplayName(
            "ready() defaults to true — a module with no readiness condition of its own is ready as soon as it exists")
    // Pins LIFECYCLE-MODULE-4.
    void readyDefaultsToTrue() {
        assertThat(new MinimalModule().ready()).isTrue();
    }

    @Test
    @DisplayName("first() defaults to false — an ordinary module declares no run-first constraint")
    // Pins LIFECYCLE-MODULE-4.
    void firstDefaultsToFalse() {
        assertThat(new MinimalModule().first()).isFalse();
    }
}
