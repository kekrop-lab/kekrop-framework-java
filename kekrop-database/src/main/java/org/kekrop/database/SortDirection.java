package org.kekrop.database;

/**
 * The sort direction for one {@link KekropQuery#sortedBy} key ({@code
 * DATABASE-QUERY-5}): {@code NULL}s always sort last regardless of direction. Rendering that
 * guarantee in SQL text is the dialect's concern, never this enum's.
 */
public enum SortDirection {
    /** Ascending order; {@code NULL}s still sort last (see the class-level documentation). */
    ASC,
    /** Descending order; {@code NULL}s still sort last (see the class-level documentation). */
    DESC
}
