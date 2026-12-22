package org.kekrop.database.testkit;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * A class that exists on the test classpath but cannot be linked once Testcontainers is stripped from it:
 * its superclass is a Testcontainers type. It stands in for a <b>half-present</b> Testcontainers (its own
 * dependency missing, a version clash), the state in which loading a class by name fails with a {@link
 * LinkageError} rather than a {@link ClassNotFoundException}.
 *
 * <p>Only ever referenced <b>by name</b>, from {@code TestkitWithoutTestcontainersTest}, which runs in the
 * execution where Testcontainers is absent. A class literal or any other direct reference would load it
 * and fail the referencing class. It is a top-level class on purpose: a nested class would be loaded by
 * JUnit's discovery of the enclosing test class.
 */
final class HalfPresentTestcontainersClass
        extends PostgreSQLContainer<HalfPresentTestcontainersClass> {

    HalfPresentTestcontainersClass() {
        super(DockerImageName.parse("postgres:18.4-alpine"));
    }
}
