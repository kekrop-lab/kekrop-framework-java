package org.kekrop.database;

/**
 * The closed set of index methods an {@link Index @Index} can declare ({@code DATABASE-ANNOTATION-18}).
 *
 * <p>Extension is additive-only: a new method is a new constant, never a repurposed one. The system
 * supports no other method (such as {@code GIST}, {@code HASH} or {@code BRIN}).
 */
public enum IndexMethod {

    /** A B-tree index: the default method. */
    BTREE,

    /**
     * A GIN index. Where it may be declared is a build-time rule
     * ({@code DATABASE-HANDLER-INDEXES-8}, {@code DATABASE-HANDLER-INDEXES-9}).
     */
    GIN
}
