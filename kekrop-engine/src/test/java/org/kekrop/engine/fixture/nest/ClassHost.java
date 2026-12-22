package org.kekrop.engine.fixture.nest;

/** A compiled class host of a nest: a private static method, a member class and a public method. */
public class ClassHost {

    private static int secret() {
        return 7;
    }

    public static int visible() {
        return new Member().reach();
    }

    /** A member the compiler already listed in the host's nest. */
    public static class Member {
        int reach() {
            return secret();
        }
    }
}
