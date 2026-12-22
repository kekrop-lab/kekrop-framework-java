package org.kekrop.engine.fixture.nest;

import org.kekrop.engine.relocate.RelocateFeature;

/**
 * A method body that declares a local and an anonymous class using private members, and uses their
 * private members itself; {@code m()} returns 20.
 */
@RelocateFeature
public class RelocatedNestTarget {

    // Not final: a constant would be inlined, and no access to the member would be left.
    @SuppressWarnings("CanBeFinal")
    private static int secret = 5;

    public int m() {
        class Local {
            // Not final: a constant would be inlined, and no access to the member would be left.
            @SuppressWarnings("CanBeFinal")
            private int field = 1;

            private int own() {
                return 2;
            }

            int reach() {
                return secret + field;
            }
        }
        var anonymous =
                new Object() {
                    // Not final: a constant would be inlined, and no access to the member would be
                    // left.
                    @SuppressWarnings("CanBeFinal")
                    private int field = 3;

                    int reach() {
                        return secret + field;
                    }
                };
        Local local = new Local();
        return local.reach() + local.own() + local.field + anonymous.reach() + anonymous.field;
    }
}
