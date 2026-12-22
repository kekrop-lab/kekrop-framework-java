package org.kekrop.database.handler.fixture;

import java.math.BigDecimal;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * A {@link Table @Table} entity exercising every {@code TableMeta} baking path a bare {@link
 * MappingEntity} does NOT cover: an explicit {@link Table#name}, a
 * unique {@link Index @Index} over two columns, a {@code references} attribute onto a second, distinct
 * {@code @Table} entity ({@link RichMappingReferencedEntity}), an {@code @Attribute} with an explicit
 * {@code length}, an unspecified-{@code length} attribute (resolving to {@link ColumnType#STRING}'s
 * framework default), a {@code DECIMAL} attribute with explicit {@code precision}/{@code scale}, and
 * {@code notNull = true}. Used by {@code TableHandlerMappingGlueEngineIntegrationTest} to assert the
 * FULL content of the baked {@code TableMeta} via {@code EntityRegistry.metaOf(...)} after a real
 * engine run — the codegen branches building {@code IndexMeta} with non-empty columns, a non-null
 * {@code referenceTable} string literal, and a resolved framework default were previously never linked
 * or executed by any oracle.
 */
@Table(
        name = "rich_entity",
        indexes = {
            @Index(
                    columns = {"code", "owner_id"},
                    unique = true)
        })
public class RichMappingEntity implements KekropEntity {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING, name = "code", length = 64, notNull = true)
    private String code;

    // No explicit length: must bake to ColumnType.STRING.defaultLength() (255).
    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.STRING)
    private String bio;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.DECIMAL, precision = 12, scale = 3)
    private BigDecimal amount;

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.LONG, references = RichMappingReferencedEntity.class)
    private Long ownerId;
}
