package org.kekrop.model.ast.module;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.export.list.ReadOnlyKekropExportList;
import org.kekrop.model.ast.module.list.ReadOnlyKekropModuleUseList;
import org.kekrop.model.ast.module.opening.list.ReadOnlyKekropOpeningList;
import org.kekrop.model.ast.module.provision.list.ReadOnlyKekropProvisionList;
import org.kekrop.model.ast.module.requirement.list.ReadOnlyKekropRequirementList;

/**
 * Read-only interface for a Java module descriptor.
 */
public interface ReadOnlyKekropModuleDescriptor {
    /**
     * Checks if the module is open.
     *
     * @return {@code true} if open, {@code false} otherwise
     */
    boolean isOpen();

    /**
     * Returns the list of module requirements.
     *
     * @return the requirement list
     */
    @NotNull
    ReadOnlyKekropRequirementList getRequires();

    /**
     * Returns the list of exported packages.
     *
     * @return the export list
     */
    @NotNull
    ReadOnlyKekropExportList getExports();

    /**
     * Returns the list of opened packages.
     *
     * @return the open list
     */
    @NotNull
    ReadOnlyKekropOpeningList getOpens();

    /**
     * Returns the list of used services.
     *
     * @return the use list
     */
    @NotNull
    ReadOnlyKekropModuleUseList getUses();

    /**
     * Returns the list of provided services.
     *
     * @return the service list
     */
    @NotNull
    ReadOnlyKekropProvisionList getProvides();
}
