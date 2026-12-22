package org.kekrop.reference;

import org.jetbrains.annotations.NotNull;

/**
 * A registration that is deliberately NOT listed in this module's test {@code META-INF/services}: a test
 * that wants it adds an extra services file to an {@link IsolatedClasspath}, so no other test ever sees it.
 */
public final class ClashFixtures {

    private ClashFixtures() {}

    /** Repeats the key of {@link Fixtures.AuthPermission#USER_READ} in the Permission collection. */
    public enum ClashPermission implements Fixtures.Permission {
        CLASH;

        @Override
        public @NotNull String code() {
            return "user.read";
        }
    }

    public static final class RegisterClash implements ReferenceRegistration {
        @Override
        public @NotNull Class<? extends Enum<?>> enumClass() {
            return ClashPermission.class;
        }
    }
}
