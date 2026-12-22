package org.kekrop.engine.fixture.nest;

import org.kekrop.engine.e4.FeatureA;

/** A pair of which a handler rewrites only the host; {@code call()} returns 3. */
@FeatureA
public class HostRewritten {

    private static int secret() {
        return 1;
    }

    public static int call() {
        return Member.secret() + new Member().reach();
    }

    /** The untouched member. */
    public static class Member {
        private static int secret() {
            return 2;
        }

        int reach() {
            return HostRewritten.secret();
        }
    }
}
