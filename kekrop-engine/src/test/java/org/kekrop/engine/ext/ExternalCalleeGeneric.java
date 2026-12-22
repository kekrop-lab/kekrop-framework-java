package org.kekrop.engine.ext;

/**
 * A real compiled fixture callee carrying a <strong>generic</strong> {@code static} method, for the
 * A classfile whose method carries a {@code Signature} attribute the way
 * {@code org.kekrop.database.core.metadata.JdbcValues#enumValue} does in production. {@code genericOp}
 * is declared exactly like that real case — {@code <E extends Enum<E>> E genericOp(...)} — so reading
 * this class through {@code kekrop-bytecode}'s model (which overwrites the erased return type with the type
 * variable {@code E}, BYTECODE-GENERICS-1) reproduces the same shape a fix must resolve past. Built here,
 * inside {@code kekrop-engine}'s own test sources, rather than depending on
 * {@code kekrop-database-core}: that module sits ABOVE the engine in the dependency direction
 * ({@code model <- bytecode <- engine <- maven-plugin}), so a {@code kekrop-engine} test must never depend
 * on it.
 */
public final class ExternalCalleeGeneric {

    private ExternalCalleeGeneric() {}

    public static <E extends Enum<E>> E genericOp(Class<E> enumType, int ordinal) {
        return enumType.getEnumConstants()[ordinal];
    }
}
