package org.kekrop.database;

/**
 * The closed set of operator classes a {@link IndexMethod#GIN GIN} index can use: the two {@link
 * ColumnType#JSONB} classes and the trigram class for text columns ({@code DATABASE-ANNOTATION-18}).
 *
 * <p>It takes effect only on a {@code GIN} index; the build-time rule for a mismatch is
 * {@code DATABASE-HANDLER-INDEXES-10}.
 */
public enum GinOperatorClass {

    /** The default {@code jsonb_ops} class; rendered with no explicit operator class. */
    JSONB_OPS,

    /** The {@code jsonb_path_ops} class, rendered explicitly. */
    JSONB_PATH_OPS,

    /**
     * The {@code gin_trgm_ops} trigram class of the {@code pg_trgm} extension, for substring search over
     * {@link ColumnType#STRING} and {@link ColumnType#TEXT} columns; rendered explicitly.
     */
    TRGM_OPS
}
