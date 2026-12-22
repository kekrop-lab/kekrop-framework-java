package org.kekrop.model.ast.field.map;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.collection.map.ReadOnlyKekropMap;

/**
 * A read-only view of a map containing class fields.
 *
 * @param <T> the type of field stored in the map
 */
public interface ReadOnlyKekropFieldMap<T extends KekropField>
        extends ReadOnlyKekropMap<String, T> {
    /**
     * Returns an unmodifiable empty {@link ReadOnlyKekropFieldMap}.
     *
     * @param <T> the type of field
     * @return an empty read-only field map
     */
    @NotNull
    static <T extends KekropField> ReadOnlyKekropFieldMap<T> empty() {
        return KekropFieldMap.empty();
    }
}
