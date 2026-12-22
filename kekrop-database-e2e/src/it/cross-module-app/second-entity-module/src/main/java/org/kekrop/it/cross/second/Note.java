package org.kekrop.it.cross.second;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.Index;
import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * cross-module e2e fixture — the SECOND, entirely independent entity-declaring
 * module on {@code cross-module-app}'s combined classpath (the actual regression oracle is
 * {@code app.AppAssemblyIT}, not this class). Unlike {@code entity-module}'s {@code Player}/{@code
 * Monster}/{@code Beacon}/{@code Vault}, {@code Note} extends nothing from any {@code
 * @TableSuperclass} donor and shares no package with any of them — its ONLY connection to the rest of
 * the sandbox is being woven onto the SAME classpath as {@code entity-module} inside the sibling {@code
 * app} reactor child.
 *
 * <p>Before fix, every entity-declaring module's codegen emitted the identical fixed name
 * {@code org.kekrop.database.generated.KekropRegistrar}, resolved through a single {@code
 * Class.forName} invoked at most once per JVM: with {@code entity-module}'s own generated registrar
 * already on the classpath, only whichever one the classloader found first would ever load, so {@code
 * Note}'s own table and registration would have silently never happened — no error, no warning, no
 * diagnostic. {@link #slug} carries its own unique {@link Index}, so this fixture's own schema
 * reconciliation (not merely its table's existence) is exercised too.
 */
@Table(indexes = {
        @Index(columns = "slug", unique = true)
})
public class Note implements KekropEntity {

    @Attribute(type = ColumnType.STRING, length = 80, notNull = true)
    private String slug;

    @Attribute(type = ColumnType.STRING, length = 500)
    private @Nullable String body;

    /**
     * The no-arg constructor {@code kekropFromRow} instantiates through when hydrating a
     * row read back from the database.
     */
    public Note() {
    }

    public Note(@NotNull String slug, @Nullable String body) {
        this.slug = slug;
        this.body = body;
    }

    public @Nullable String getSlug() {
        return slug;
    }

    public void setSlug(@Nullable String slug) {
        this.slug = slug;
    }

    public @Nullable String getBody() {
        return body;
    }

    public void setBody(@Nullable String body) {
        this.body = body;
    }
}
