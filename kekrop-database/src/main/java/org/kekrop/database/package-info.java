/**
 * The {@code database-controller} feature's user-facing api module ({@code
 * DATABASE-STRUCTURE-1}): the structural annotations {@link
 * org.kekrop.database.Table @Table}/{@link org.kekrop.database.Attribute @Attribute}/{@link
 * org.kekrop.database.Index @Index}, the closed {@link org.kekrop.database.ColumnType} logical-type
 * set, and the entity/lookup contract interfaces {@link org.kekrop.database.KekropEntity}/{@link
 * org.kekrop.database.KekropTableController} an entity class implements or obtains.
 *
 * <p>No SQL, no heavy dependency, and this module's own compile classpath stays the user's app compile
 * classpath: everything a user writes against lives here, and {@code kekrop-database-handler}
 * generates the {@link org.kekrop.database.KekropEntity} overrides against it at build time.
 * "Controller", not "repository" — see {@link org.kekrop.database.KekropTableController}'s own Javadoc
 * for why that name was chosen.
 */
package org.kekrop.database;
