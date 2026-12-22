package org.kekrop.it;

import org.kekrop.logger.Loggable;

/**
 * An application whose outer class, member class, local class and anonymous class use each other's
 * private members. The {@code @Loggable} methods make the plugin rewrite the outer class and the member.
 */
public class Target {

    // No initializer: the plugin cannot weave a class that already has a static initializer.
    private static int staticSecret;
    private int secret = 2;

    private Target() {}

    private String whisper() {
        return "w";
    }

    /** A member class, itself rewritten. */
    public static class Member {
        private int memberSecret = 3;

        private Member() {}

        private String memberWhisper() {
            return "m";
        }

        @Loggable
        String reachOuter() {
            Target target = new Target();
            return target.whisper() + target.secret + staticSecret;
        }
    }

    @Loggable
    static String run() {
        class Local {
            private int localSecret = 4;

            private String reachOuter() {
                return new Target().whisper() + staticSecret;
            }
        }
        var anonymous =
                new Object() {
                    private int anonymousSecret = 5;

                    private String reachOuter() {
                        return new Target().whisper() + staticSecret;
                    }
                };
        Member member = new Member();
        Local local = new Local();
        return member.memberSecret
                + member.memberWhisper()
                + member.reachOuter()
                + local.localSecret
                + local.reachOuter()
                + anonymous.anonymousSecret
                + anonymous.reachOuter()
                + "|"
                + Local.class.getEnclosingMethod().getName()
                + "|"
                + anonymous.getClass().getEnclosingMethod().getName();
    }

    public static void main(String[] args) {
        staticSecret = 1;
        System.out.println("RESULT=" + run());
    }
}
