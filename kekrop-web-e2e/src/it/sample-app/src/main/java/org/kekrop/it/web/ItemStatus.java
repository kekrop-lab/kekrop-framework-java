package org.kekrop.it.web;

/**
 * A plain enum bound from a query value — the fixture behind the scenario "an unknown enum
 * constant in a query value answers {@code 422 UNKNOWN_VALUE} listing the allowed constants" (the exact
 * case dnd-helper-back filed: {@code ?status=abc}). Declaration order is part of the contract the
 * test asserts: {@code allowed} lists the constants in the order declared here.
 */
public enum ItemStatus {
    ACTIVE,
    BLOCKED,
    DELETED
}
