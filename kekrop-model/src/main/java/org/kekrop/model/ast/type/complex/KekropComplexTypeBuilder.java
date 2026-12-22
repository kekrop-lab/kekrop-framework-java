package org.kekrop.model.ast.type.complex;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.annotation.map.KekropAnnotationMap;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typearg.list.ReadOnlyKekropTypeArgumentList;
import org.kekrop.model.utils.KekropIdentifierUtils;

/**
 * Builder for {@link KekropComplexType}.
 */
public final class KekropComplexTypeBuilder {
    /**
     * Constructs a new {@code KekropComplexTypeBuilder}.
     */
    public KekropComplexTypeBuilder() {}

    private String qName;
    private ReadOnlyKekropTypeArgumentList argumentList = KekropTypeArgumentList.empty();
    private ReadOnlyKekropAnnotationMap annotationMap = KekropAnnotationMap.empty();

    @NotNull
    public KekropComplexTypeBuilder withQName(@NotNull String qName) {
        this.qName = qName;
        return this;
    }

    @NotNull
    public KekropComplexTypeBuilder withArgumentList(
            @NotNull ReadOnlyKekropTypeArgumentList argumentList) {
        this.argumentList = argumentList;
        return this;
    }

    @NotNull
    public KekropComplexTypeBuilder withAnnotationMap(
            @NotNull ReadOnlyKekropAnnotationMap annotationMap) {
        this.annotationMap = annotationMap;
        return this;
    }

    @NotNull
    public KekropComplexType build() throws KekropStructureException {
        Objects.requireNonNull(qName, "Qualified name must not be null");
        // Mirror KekropClassBuilder.withQName: reject names that are not valid qualified
        // identifiers (JLS §3.8). This also closes the bypass via
        // KekropClassBuilder.withPermittedSubclass(String), which routes raw strings here.
        // A blank name is reported through the same KekropStructureException path
        // (isValidQualifiedIdentifier already returns false for blank input), so callers can
        // catch a single framework exception type for any malformed type name.
        if (!KekropIdentifierUtils.isValidQualifiedIdentifier(qName)) {
            throw new KekropStructureException("Invalid qualified name: " + qName);
        }
        return new KekropComplexType(qName, argumentList, annotationMap);
    }
}
