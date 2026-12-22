package org.kekrop.reference;

import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;

/**
 * Hand-written stand-ins for what the build-time handler will generate: application-owned element
 * interfaces, enums, and the {@link ReferenceRegistration}s listed in this module's test
 * {@code META-INF/services}. The registrations are listed in REVERSE key order on purpose — the merged
 * order must come from the keys, never from discovery order.
 */
public final class Fixtures {

    private Fixtures() {}

    // -- Permission collection: two "modules" (Auth, Billing) plus enums landing in several
    // collections.

    public interface Permission extends KekropReference<String> {
        @NotNull
        String code();

        @Override
        default @NotNull String key() {
            return code();
        }
    }

    public interface SpecialPermission extends Permission {}

    public interface Tagged extends KekropReference<String> {}

    @ReferenceData
    public enum AuthPermission implements Permission {
        USER_WRITE("user.write"),
        USER_READ("user.read");

        private final String code;

        AuthPermission(String code) {
            this.code = code;
        }

        @Override
        public @NotNull String code() {
            return code;
        }
    }

    @ReferenceData
    public enum BillingPermission implements Permission {
        INVOICE_READ("billing.invoice.read"),
        ZZ_LAST("zz.last");

        private final String code;

        BillingPermission(String code) {
            this.code = code;
        }

        @Override
        public @NotNull String code() {
            return code;
        }
    }

    /** Implements two reference interfaces: lands in both the Permission and the Tagged collections. */
    @ReferenceData
    public enum DualReference implements Permission, Tagged {
        DUAL_ONE("dual.one");

        private final String code;

        DualReference(String code) {
            this.code = code;
        }

        @Override
        public @NotNull String code() {
            return code;
        }
    }

    /** Implements a sub-interface of Permission: lands in SpecialPermission AND Permission. */
    @ReferenceData
    public enum SuperPermission implements SpecialPermission {
        ROOT("special.root");

        private final String code;

        SuperPermission(String code) {
            this.code = code;
        }

        @Override
        public @NotNull String code() {
            return code;
        }
    }

    // -- Integer keys: natural ordering, not string ordering (2 < 10).

    public interface Level extends KekropReference<Integer> {}

    @ReferenceData
    public enum LevelEnum implements Level {
        TEN(10),
        TWO(2),
        ONE(1);

        private final int value;

        LevelEnum(int value) {
            this.value = value;
        }

        @Override
        public @NotNull Integer key() {
            return value;
        }
    }

    // -- Concurrent-load probe: key() runs once per constant per build, so the counter equals the
    // -- constant count iff the catalog was built exactly once.

    public static final AtomicInteger COUNTED_KEY_CALLS = new AtomicInteger();

    public interface Counted extends KekropReference<String> {}

    @ReferenceData
    public enum CountedEnum implements Counted {
        A,
        B,
        C;

        @Override
        public @NotNull String key() {
            COUNTED_KEY_CALLS.incrementAndGet();
            return name();
        }
    }

    // -- Nothing registers this interface: an unknown type must be an empty collection.

    public interface Unregistered extends KekropReference<String> {}

    // -- Registrations (what the handler will generate), listed in reverse order in
    // META-INF/services.

    public static final class RegisterAuth implements ReferenceRegistration {
        @Override
        public @NotNull Class<? extends Enum<?>> enumClass() {
            return AuthPermission.class;
        }
    }

    public static final class RegisterBilling implements ReferenceRegistration {
        @Override
        public @NotNull Class<? extends Enum<?>> enumClass() {
            return BillingPermission.class;
        }
    }

    public static final class RegisterDual implements ReferenceRegistration {
        @Override
        public @NotNull Class<? extends Enum<?>> enumClass() {
            return DualReference.class;
        }
    }

    public static final class RegisterSuper implements ReferenceRegistration {
        @Override
        public @NotNull Class<? extends Enum<?>> enumClass() {
            return SuperPermission.class;
        }
    }

    public static final class RegisterLevel implements ReferenceRegistration {
        @Override
        public @NotNull Class<? extends Enum<?>> enumClass() {
            return LevelEnum.class;
        }
    }

    public static final class RegisterCounted implements ReferenceRegistration {
        @Override
        public @NotNull Class<? extends Enum<?>> enumClass() {
            return CountedEnum.class;
        }
    }
}
