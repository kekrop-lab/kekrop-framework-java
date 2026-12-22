/**
 * The public raw lane ({@code DATABASE-CORE-RAW-1}, manifest): {@link
 * org.kekrop.database.core.raw.RawExecutor} — no {@code Kekrop} name prefix, internal machinery
 * (naming precedent) — runs bind-parameter-only SQL through {@link
 * org.kekrop.database.core.KekropDatabase#query}, {@link org.kekrop.database.core.KekropDatabase#queryAs}
 * and {@link org.kekrop.database.core.KekropDatabase#execute}. {@link
 * org.kekrop.database.core.raw.KekropRow} is the fully materialized, JDBC-detached row type {@code
 * query} returns.
 */
package org.kekrop.database.core.raw;
