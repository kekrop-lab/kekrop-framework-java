/**
 * — build-time reading, validation and code generation for the schema-evolution
 * change log ({@code kekrop/schema-changes/<database name>/}), one package per AST-node-adjacent concern
 * convention this module already follows for its own top-level types (this package is not an AST node
 * package, but the same one-concern-per-package isolation applies).
 * <p>
 * See {@link org.kekrop.database.handler.changelog.SchemaChangeLogGenerator}'s own Javadoc for the
 * entry point and why this is dispatched from {@link org.kekrop.database.handler.TableHandler} rather
 * than a {@code Handler} of its own; facts
 * DATABASE-HANDLER-YAML-1 to DATABASE-HANDLER-YAML-12 for the full design record (YAML schema,
 * checksum convention, validation rules).
 */
package org.kekrop.database.handler.changelog;
