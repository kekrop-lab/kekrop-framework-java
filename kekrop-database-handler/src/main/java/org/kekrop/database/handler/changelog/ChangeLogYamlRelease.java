package org.kekrop.database.handler.changelog;

import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * One parsed {@code v<version>.yaml} sealed release file: its own
 * {@code id} (the version string embedded in the file name — opaque, never parsed, fact
 * DATABASE-HANDLER-YAML-11),
 * its {@code after} parent id(s), its own entries, its recorded {@code checksum}, and the embedded
 * {@code snapshot} the build-time validation walks. {@code snapshot} is deliberately
 * build-time-only bookkeeping: the baked runtime {@code ChangeLogRelease} carries no
 * snapshot field of its own — {@code id}/{@code after}/{@code entries}/{@code checksum} only.
 * <p>
 * <b>{@code snapshot}'s value type widened to {@link SnapshotTable}
 * </b> — full column shapes (+ indexes/FKs), never only column names (the original, narrower
 * format): a column carried forward untouched by any change-log entry needs its full shape recorded
 * SOMEWHERE for's own forgotten-entry oracle to detect a type/shape mismatch on it; the embedded
 * snapshot is that somewhere, since the change log's own entries never restate an untouched column's
 * shape at all.
 *
 * @param id       this release's own id (its file name, minus {@code .yaml}) — an opaque string, never
 *                 parsed or compared as a version number
 * @param after    the parent release id(s) this release declares, in file order — empty for a root
 *                 release
 * @param entries  this release's own entries, in file order
 * @param checksum the release's own recorded {@code checksum} field, verified by {@link
 *                 SchemaChangeLogParser} against a freshly computed one over the release's canonical
 *                 content ({@code after}+{@code entries}+{@code snapshot}, {@link CanonicalJson})
 * @param snapshot the embedded schema snapshot: physical table name &rarr; its full shape once this
 *                 release's own entries have applied on top of its parent(s)
 */
record ChangeLogYamlRelease(
        @NotNull String id,
        @NotNull List<@NotNull String> after,
        @NotNull List<@NotNull ChangeLogYamlEntry> entries,
        @NotNull String checksum,
        @NotNull Map<@NotNull String, @NotNull SnapshotTable> snapshot) {}
