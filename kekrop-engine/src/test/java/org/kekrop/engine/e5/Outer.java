package org.kekrop.engine.e5;

/**
 * A neighbor fixture for the on-demand neighbor-loader oracles. It exists only to be compiled so that
 * its nested types produce real {@code Outer$Inner.class}, {@code Outer$Inner$Deep.class} and
 * {@code Outer$Inner$Sibling.class} artifacts on disk, exercising the loader's qualified-name &rarr; file
 * mapping for nested classes at increasing depth ({@code pkg.Outer$Inner} maps to
 * {@code classesDir/pkg/Outer$Inner.class}, {@code pkg.Outer$Inner$Deep} to
 * {@code classesDir/pkg/Outer$Inner$Deep.class}, and so on).
 * <p>
 * Every type is top-level/public and {@code static} so each compiled {@code .class} is self-contained
 * (it carries the implicit public no-arg constructor as a real opaque method body), and each is reachable
 * as {@code Outer.Inner.class} / {@code Outer.Inner.Deep.class} / {@code Outer.Inner.Sibling.class} whose
 * {@code getName()} is the {@code $}-form binary name.
 */
public class Outer {

    /**
     * The nested type whose compiled artifact is {@code Outer$Inner.class}; the loader must resolve the
     * binary qualified name {@code org.kekrop.engine.e5.Outer$Inner} to that exact file. It is itself an
     * enclosing type for the deep-nesting oracle, carrying {@link Deep} and {@link Sibling}.
     */
    public static class Inner {

        /**
         * The third-level nested type whose compiled artifact is {@code Outer$Inner$Deep.class}; the loader
         * must resolve the binary qualified name {@code org.kekrop.engine.e5.Outer$Inner$Deep} to that exact
         * file. It is the <b>deep neighbor</b> the execution oracle reaches and edits, proving the flat
         * on-demand loader resolves arbitrary nesting depth with no extra recursion.
         */
        public static class Deep {}

        /**
         * A sibling of {@link Deep} under the same enclosing {@link Inner}, with the compiled artifact
         * {@code Outer$Inner$Sibling.class}. The oracle leaves it byte-for-byte untouched, proving a
         * deep edit writes back only the edited neighbor and never disturbs its siblings or parents.
         */
        public static class Sibling {}
    }
}
