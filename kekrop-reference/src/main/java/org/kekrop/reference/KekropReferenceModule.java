package org.kekrop.reference;

import org.jetbrains.annotations.NotNull;
import org.kekrop.lifecycle.KekropModule;
import org.kekrop.lifecycle.KekropModuleRegistry;

/**
 * The reference-data feature's lifecycle participant (REFERENCE-MODULE-1): {@link #init} forces
 * {@link References}' one-time load, so a broken registration aborts application startup
 * (REFERENCE-MODULE-2, REFERENCE-MODULE-3). It declares no {@link #after()} constraint
 * (REFERENCE-MODULE-4).
 */
public final class KekropReferenceModule implements KekropModule {

    /** This module's identity, as it appears in startup logs and failure messages. */
    public static final @NotNull String ID = "kekrop-reference";

    /** Creates the module; public because {@link java.util.ServiceLoader} instantiates it. */
    public KekropReferenceModule() {
        // Stateless: the loaded collections live in References.
    }

    /**
     * Returns {@link #ID}.
     *
     * @return this module's identity, never {@code null}
     */
    @Override
    public @NotNull String id() {
        return ID;
    }

    /**
     * Forces {@link References}' one-time load so a broken registration aborts startup here.
     *
     * @param registry the lifecycle registry; unused, since this module reads no configuration
     * @throws KekropReferenceException if loading the collections fails (e.g. a duplicate key)
     */
    @Override
    public void init(@NotNull KekropModuleRegistry registry) {
        References.ensureLoaded();
    }
}
