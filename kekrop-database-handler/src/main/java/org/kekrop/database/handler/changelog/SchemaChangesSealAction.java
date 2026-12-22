package org.kekrop.database.handler.changelog;

import com.google.auto.service.AutoService;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.ReleaseAction;
import org.kekrop.engine.ReleaseActionContext;

/**
 * The database logic's own contribution to the release-action extension point:
 * one {@code ChangeLogRegistrar}-style database's {@code current.yaml} sealed into a new
 * {@code v<version>.yaml} release, per {@code kekrop/schema-changes/<database name>/} directory found under
 * the consumer project's own resources tree.
 * <p>
 * Discovered by {@code kekrop-maven-plugin}'s {@code seal-schema-changes} goal <b>the identical way a
 * {@link org.kekrop.engine.Handler} already is</b> — {@code @AutoService}-generated
 * {@code META-INF/services/org.kekrop.engine.ReleaseAction}, found via {@code ServiceLoader} over the
 * plugin's own resolved handler layer — so a consumer's existing single dependency on the light
 * {@code kekrop-database} already pulls this action in, with nothing new to declare. This class is a bare
 * dispatcher on purpose: every actual rule lives in {@link SchemaChangesSealer}, kept a plain, directly
 * unit-testable (no {@code ServiceLoader}, no plugin) class of its own.
 *
 * @see SchemaChangesSealer
 */
@AutoService(ReleaseAction.class)
public final class SchemaChangesSealAction implements ReleaseAction {

    @Override
    public void run(@NotNull ReleaseActionContext context) {
        SchemaChangesSealer.seal(context);
    }
}
