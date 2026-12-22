package org.kekrop.web.handler.route.fixture;

/**
 * A minimal, genuinely compiled enum fixture — {@code GroupImplementationGenerator}'s
 * own tests need a REAL loadable enum, both to read as a {@code KekropEnum} model (its own build-time
 * default-validation input) and to classload at invocation time ({@code Enum.valueOf}), which a hand-built
 * model enum cannot cheaply stand in for (no synthetic {@code values()}/{@code valueOf(String)}, no
 * {@code $VALUES} array). Kept deliberately tiny: three constants, nothing else.
 */
public enum Color {
    RED,
    GREEN,
    BLUE
}
