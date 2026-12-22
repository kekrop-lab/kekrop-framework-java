package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * Regression fixture (mirroring {@code DonorCreatedAtNameCollisionEntity}): a
 * {@code @Table(externalId = true)} entity whose IMMEDIATE {@code @TableSuperclass} donor, {@link
 * ExternalIdAttributeDonorBase}, ALREADY declares its own {@code @Attribute} field that resolves to the
 * logical name {@code external_id} ({@code String externalId}, default naming). The reserved-name
 * ban must reach this donor-contributed name, not only this entity's own declared fields — otherwise
 * {@code TableMeta.attributes} would silently end up with two {@code AttributeMeta} entries both named
 * {@code external_id}.
 */
@Table(externalId = true)
public class DonorExternalIdNameCollisionEntity extends ExternalIdAttributeDonorBase
        implements KekropEntity {}
