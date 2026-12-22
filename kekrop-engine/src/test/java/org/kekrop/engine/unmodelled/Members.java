package org.kekrop.engine.unmodelled;

/**
 * Fixture types: each nested type is staged on its own into the engine's input folder. Never loaded or
 * instantiated; only the compiled bytes are read.
 */
public final class Members {

    private Members() {}

    /** An interface with a static method carrying a trigger. */
    public interface StaticTrigger {
        @MethodTrigger
        @SuppressWarnings(
                "EmptyMethod") // intentional: bytecode-only fixture, never called; the empty
        // body is the point, only the annotated member shape is read by the engine
        static void job() {}
    }

    /** An interface with a default method carrying a trigger. */
    public interface DefaultTrigger {
        @MethodTrigger
        @SuppressWarnings(
                "EmptyMethod") // intentional: bytecode-only fixture, never called; the empty
        // body is the point, only the annotated member shape is read by the engine
        default void job() {}
    }

    /** An enum with a method carrying a trigger. */
    public enum EnumMethodTrigger {
        ONE;

        @MethodTrigger
        @SuppressWarnings({
            "EmptyMethod",
            "unused"
        }) // intentional: bytecode-only fixture, never called;
        // the empty body is the point, only the annotated member shape is read by the engine
        void job() {}
    }

    /** An enum with a constructor carrying a trigger. */
    public enum EnumConstructorTrigger {
        ONE;

        @MethodTrigger
        EnumConstructorTrigger() {}
    }

    /** An interface whose static method carries only an ordinary annotation. */
    public interface NonTrigger {
        @MethodMarker
        @SuppressWarnings(
                "EmptyMethod") // intentional: bytecode-only fixture, never called; the empty
        // body is the point, only the annotated member shape is read by the engine
        static void job() {}
    }

    /** An interface whose abstract method carries a trigger: modelled, so not covered by the rule. */
    public interface AbstractTrigger {
        @MethodTrigger
        void job();
    }

    /** A plain class whose method carries a trigger: modelled, so not covered by the rule. */
    public static class PlainTrigger {
        @MethodTrigger
        @SuppressWarnings(
                "EmptyMethod") // intentional: bytecode-only fixture, never called; the empty
        // body is the point, only the annotated member shape is read by the engine
        public void job() {}
    }

    /** A record whose method carries a trigger: modelled, so not covered by the rule. */
    public record RecordTrigger(int value) {
        @MethodTrigger
        @SuppressWarnings({
            "EmptyMethod",
            "unused"
        }) // intentional: bytecode-only fixture, never called;
        // the empty body is the point, only the annotated member shape is read by the engine
        void job() {}
    }
}
