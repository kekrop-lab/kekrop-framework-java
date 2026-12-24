package org.kekrop.engine.relocate;

/**
 * Handled targets whose single method must be refused by relocation: a type variable, or an array of
 * one, as a parameter or as the return type, declared by the class or by the method. Each nested class
 * is staged on its own.
 */
public final class RelocateRefusedShapes {

    private RelocateRefusedShapes() {}

    @RelocateFeature
    public static class ClassScalarIn<Payload> {
        public int store(String label, Payload entry) {
            return label.length();
        }
    }

    @RelocateFeature
    public static class ClassArrayIn<Payload> {
        public int store(String label, Payload[] entry) {
            return label.length();
        }
    }

    @RelocateFeature
    public static class ClassScalarOut<Answer> {
        public Answer fetch(String label) {
            return null;
        }
    }

    @RelocateFeature
    public static class ClassArrayOut<Answer> {
        public Answer[] fetch(String label) {
            return null;
        }
    }

    @RelocateFeature
    public static class MethodScalarIn {
        public <Payload> int store(String label, Payload entry) {
            return label.length();
        }
    }

    @RelocateFeature
    public static class MethodArrayIn {
        public <Payload> int store(String label, Payload[] entry) {
            return label.length();
        }
    }

    @RelocateFeature
    public static class MethodScalarOut {
        public <Answer> Answer fetch(String label) {
            return null;
        }
    }

    @RelocateFeature
    public static class MethodArrayOut {
        public <Answer> Answer[] fetch(String label) {
            return null;
        }
    }
}
