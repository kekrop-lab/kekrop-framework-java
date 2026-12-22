package org.kekrop.database.handler.changelog;

import org.jetbrains.annotations.NotNull;

/**
 * One parsed Entry YAML syntax mapping: its own {@code id}, the resolved body
 * ({@link ChangeLogYamlEntryBody}), and its checksum — computed by {@link SchemaChangeLogParser} from the
 * entry's own raw YAML node ({@link CanonicalJson}), never authored in the YAML file itself (unlike a
 * release file's own top-level {@code checksum} field, which IS authored/recorded, since it freezes the
 * whole release rather than identifying one entry for the runtime history table).
 *
 * @param id       this entry's own {@code id}
 * @param body     the parsed operation this entry applies
 * @param checksum this entry's own computed checksum — baked verbatim into the generated
 *                 {@code ChangeLogEntry}, read back by {@code ChangeLogRunner} at every {@code open(...)}
 *                 to detect a released entry whose own effect changed after release
 */
record ChangeLogYamlEntry(
        @NotNull String id, @NotNull ChangeLogYamlEntryBody body, @NotNull String checksum) {}
