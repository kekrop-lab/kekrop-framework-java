package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity declared PACKAGE-PRIVATE on purpose (per-entity registrar): the generated {@code
 * <Entity>KekropRegistrar} — {@code PackagePrivateTableEntityKekropRegistrar}, co-located in THIS
 * entity's own package — names this entity's {@code Class} directly. Historically, a shared,
 * fixed-package registrar's class literal would fail the JVM's link-time access check against a
 * package-private type declared in a foreign package; the per-entity registrar's own package always
 * matches its entity's, so this fixture now pins that as a structural guarantee rather than a
 * workaround (see {@code TableHandlerPackagePrivateRegistrarEngineIntegrationTest}). One
 * {@code @Attribute} field is enough — the point under test is the class's own access modifier, not
 * its mapping richness (that is already covered by {@link MappingEntity}).
 */
@Table
class PackagePrivateTableEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String name;
}
