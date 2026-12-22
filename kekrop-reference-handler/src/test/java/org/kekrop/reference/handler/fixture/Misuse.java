package org.kekrop.reference.handler.fixture;

import org.jetbrains.annotations.NotNull;
import org.kekrop.reference.KekropReference;
import org.kekrop.reference.ReferenceData;

/**
 * Every wrong placement of {@code @ReferenceData} the handler must reject. Nested so one file holds the
 * whole set; the build error names each type by its binary name ({@code ...Misuse$NotAnEnumClass}).
 */
public final class Misuse {

    private Misuse() {}

    /** {@code @ReferenceData} on a plain class. */
    @ReferenceData
    public static final class NotAnEnumClass {}

    /** {@code @ReferenceData} on an interface. */
    @ReferenceData
    public interface NotAnEnumInterface extends Permission {}

    /** {@code @ReferenceData} on an annotation type. */
    @ReferenceData
    public @interface NotAnEnumAnnotation {}

    /** {@code @ReferenceData} on a record. */
    @ReferenceData
    public record NotAnEnumRecord(String code) implements Permission {}

    /** An enum implementing no interface at all. */
    @ReferenceData
    public enum EnumWithoutInterface {
        ONE
    }

    /** An enum implementing only an interface with no {@code KekropReference} anywhere above it. */
    @ReferenceData
    public enum EnumWithUnrelatedInterface implements Runnable {
        ONE;

        @Override
        public void run() {
            // Intentionally empty: the fixture only needs an unrelated interface in its hierarchy.
        }
    }

    /** An enum implementing the bare contract: no application interface identifies a collection. */
    @ReferenceData
    public enum EnumBareReference implements KekropReference<String> {
        ONE;

        @Override
        public @NotNull String key() {
            return name();
        }
    }
}
