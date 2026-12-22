package org.kekrop.database.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs in the ordinary execution, where Testcontainers is present: the {@link HalfPresentTestcontainersClass}
 * fixture is well-formed there, and only the stripped execution of {@code TestkitWithoutTestcontainersTest}
 * (which loads it by name) sees it fail to link.
 */
@DisplayName("HalfPresentTestcontainersClass fixture")
class HalfPresentTestcontainersClassTest {

    @Test
    @DisplayName("links and constructs while Testcontainers is on the classpath")
    void theFixtureIsWellFormedWhenTestcontainersIsPresent() {
        assertThat(new HalfPresentTestcontainersClass()).isNotNull();
    }
}
