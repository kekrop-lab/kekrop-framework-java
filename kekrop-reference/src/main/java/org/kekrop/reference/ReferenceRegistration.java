package org.kekrop.reference;

import org.jetbrains.annotations.NotNull;

/**
 * The registration contract between the build-time handler and {@link References}: one implementation
 * names exactly one {@link ReferenceData @ReferenceData} enum class, and is discovered through
 * {@link java.util.ServiceLoader} (REFERENCE-CONTRACT-6). Generated, never hand-written; public only
 * because {@code ServiceLoader} must instantiate classes generated into the consumer's own packages.
 */
public interface ReferenceRegistration {

    /**
     * Returns the enum class this registration contributes.
     *
     * @return the {@link ReferenceData @ReferenceData} enum class, never {@code null}
     */
    @NotNull
    Class<? extends Enum<?>> enumClass();
}
