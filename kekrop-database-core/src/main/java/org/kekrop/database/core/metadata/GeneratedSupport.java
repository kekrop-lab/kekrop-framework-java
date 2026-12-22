package org.kekrop.database.core.metadata;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropDatabaseException;

/**
 * A tiny hand-written indirection layer the generated bodies call instead of two ordinary JDK
 * calls — {@link String#equals(Object)} and {@link Arrays#asList(Object[])} — that a handler-generated
 * body cannot call directly on the JDK's own classes on every build JDK.
 *
 * <p><b>Why this indirection exists.</b> A generated body references an external method via its owner
 * type + name + descriptor; at write time {@code kekrop-engine}'s {@code ClasspathExternalCallResolver}
 * reads that owner's compiled {@code .class} off the build JDK to confirm the method and derive the
 * invoke opcode. On some build JDKs {@code java.lang.String} declares a covariant-return bridge pair for
 * {@code resolveConstantDesc} (added by the {@code Constable} interface) that the model's method equality
 * collapses into a false "duplicate method" during that read, and {@code java.util.Arrays} is not always
 * resolvable for {@code asList}. Routing every generated call through this simple, ordinary-{@code javac}
 * class instead of {@code String}/{@code Arrays} sidesteps the read: {@code kekropAttributeValue}'s
 * dispatch and the registrar's baked {@code List}s call {@link #stringEquals}/{@link #listOf} here, and
 * this class's body does the real {@code String.equals}/{@code Arrays.asList} call.
 *
 * <p>Public only because a handler-generated class in the entity's own package must call it across
 * packages; it is internal machinery, hence no {@code Kekrop} name prefix (like {@link JdbcValues},
 * {@code CrudExecutor} and {@code ConnectionPool}). Not instantiable — every member is static.
 */
public final class GeneratedSupport {

    private GeneratedSupport() {}

    /**
     * {@code a.equals(b)} — the string-equality primitive {@code kekropAttributeValue}'s generated
     * dispatch chain calls, addressed by the requested attribute name against each attribute's baked
     * logical name.
     *
     * @param a the first string
     * @param b the second string
     * @return {@code true} if {@code a} and {@code b} are equal, per {@link String#equals(Object)}
     */
    public static boolean stringEquals(@NotNull String a, @NotNull String b) {
        return a.equals(b);
    }

    /**
     * {@code Arrays.asList(elements)} — builds the {@code List} view the generated registrar bakes into
     * {@code TableMeta}/{@code AttributeMeta}/{@code IndexMeta} constructor arguments. {@code elements}
     * may be a more specific array type than {@code Object[]} (e.g. {@code AttributeMeta[]}) — reference
     * arrays are covariant, so this compiles and behaves identically to calling {@code Arrays.asList}
     * directly.
     *
     * @param elements the elements to view as a {@link List}
     * @return a fixed-size {@link List} view over {@code elements}
     */
    public static @NotNull List<@Nullable Object> listOf(Object @NotNull [] elements) {
        return Arrays.asList(elements);
    }

    /**
     * Builds the {@code Map<String, String>} the generated registrar bakes into {@code
     * EntityRegistry.registerFieldNames(...)}: a generated body has no {@code Map}-literal AST node, so
     * the registrar emits two parallel {@code String[]} array initializers — Java field names and their
     * baked column names, in matching positions — and calls this method, as it calls {@link #listOf}.
     *
     * @param keys   the Java field names, one per entry, never {@code null}
     * @param values the corresponding column names, same length and order as {@code keys}, never
     *               {@code null}
     * @return the assembled {@code Java field name -> column name} map, in the order of {@code keys}; a
     *         repeated key keeps its last value
     * @throws KekropDatabaseException if the two arrays differ in length — a generated-registrar bug,
     *                                 never a user-facing input
     */
    public static @NotNull Map<@NotNull String, @NotNull String> mapOf(
            String @NotNull [] keys, String @NotNull [] values) {
        if (keys.length != values.length) {
            throw new KekropDatabaseException(
                    "GeneratedSupport.mapOf(keys, values): length mismatch ("
                            + keys.length
                            + " vs "
                            + values.length
                            + ") — this indicates a generated-registrar defect.");
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < keys.length; i++) {
            map.put(keys[i], values[i]);
        }
        return map;
    }
}
