/**
 * The PostgreSQL integration-test rig ({@code DATABASE-IT-STRUCTURE-1}): shared
 * fixtures ({@link org.kekrop.database.it.ItDatabaseSettings}, {@link
 * org.kekrop.database.it.PostgresItExtension}) plus the {@code *IT} suites for the database-controller
 * feature, run against a real PostgreSQL — locally a container this rig starts itself, in CI via the
 * pipeline's {@code postgres} service ({@code pg-rig.sh} and this module's compose files are
 * gone).
 *
 * <p>Since the fixtures run <b>on</b> the published {@code kekrop-database-testkit} artifact
 * rather than beside it: settings resolution and the schema reset come from that module, and this
 * package keeps only what is genuinely this rig's own — the {@code KEKROP_IT_*} binding table and a
 * {@code java.sql.Connection}-shaped fixture, the shape these suites take.
 */
package org.kekrop.database.it;
