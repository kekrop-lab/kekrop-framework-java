package org.kekrop.model.ast.module.descriptor;

import org.jetbrains.annotations.NotNull;
import org.kekrop.model.ast.module.export.KekropExport;
import org.kekrop.model.ast.module.export.list.KekropExportList;
import org.kekrop.model.ast.module.list.KekropModuleUseList;
import org.kekrop.model.ast.module.opening.KekropOpening;
import org.kekrop.model.ast.module.opening.list.KekropOpeningList;
import org.kekrop.model.ast.module.provision.KekropProvision;
import org.kekrop.model.ast.module.provision.list.KekropProvisionList;
import org.kekrop.model.ast.module.requirement.KekropRequirement;
import org.kekrop.model.ast.module.requirement.list.KekropRequirementList;

/**
 * Builder class for creating {@link KekropModuleDescriptor} instances.
 */
public final class KekropModuleDescriptorBuilder {
    private boolean isOpen;
    private KekropRequirementList requires = KekropRequirementList.empty();
    private KekropExportList exports = KekropExportList.empty();
    private KekropOpeningList opens = KekropOpeningList.empty();
    private KekropModuleUseList uses = KekropModuleUseList.empty();
    private KekropProvisionList provides = KekropProvisionList.empty();

    public KekropModuleDescriptorBuilder() {}

    /**
     * Constructs a builder initialized with the state of an existing descriptor.
     *
     * @param descriptor the descriptor to copy properties from
     */
    public KekropModuleDescriptorBuilder(@NotNull KekropModuleDescriptor descriptor) {
        this.isOpen = descriptor.isOpen();
        this.requires =
                descriptor.getRequires().isEmpty()
                        ? KekropRequirementList.empty()
                        : KekropRequirementList.copyOf(descriptor.getRequires());
        this.exports =
                descriptor.getExports().isEmpty()
                        ? KekropExportList.empty()
                        : KekropExportList.copyOf(descriptor.getExports());
        this.opens =
                descriptor.getOpens().isEmpty()
                        ? KekropOpeningList.empty()
                        : KekropOpeningList.copyOf(descriptor.getOpens());
        this.uses =
                descriptor.getUses().isEmpty()
                        ? KekropModuleUseList.empty()
                        : KekropModuleUseList.copyOf(descriptor.getUses());
        this.provides =
                descriptor.getProvides().isEmpty()
                        ? KekropProvisionList.empty()
                        : KekropProvisionList.copyOf(descriptor.getProvides());
    }

    @NotNull
    public KekropModuleDescriptorBuilder withOpen(boolean open) {
        isOpen = open;
        return this;
    }

    @NotNull
    public KekropModuleDescriptorBuilder withRequire(@NotNull KekropRequirement kekropRequirement) {
        if (this.requires.isReadOnly()) {
            this.requires = KekropRequirementList.of();
        }
        requires.add(kekropRequirement);
        return this;
    }

    @NotNull
    public KekropModuleDescriptorBuilder withExport(@NotNull KekropExport kekropExport) {
        if (this.exports.isReadOnly()) {
            this.exports = KekropExportList.of();
        }
        exports.add(kekropExport);
        return this;
    }

    @NotNull
    public KekropModuleDescriptorBuilder withOpening(@NotNull KekropOpening kekropOpening) {
        if (this.opens.isReadOnly()) {
            this.opens = KekropOpeningList.of();
        }
        opens.add(kekropOpening);
        return this;
    }

    @NotNull
    public KekropModuleDescriptorBuilder withUse(@NotNull String serviceName) {
        if (this.uses.isReadOnly()) {
            this.uses = KekropModuleUseList.of();
        }
        uses.add(serviceName);
        return this;
    }

    @NotNull
    public KekropModuleDescriptorBuilder withProvision(@NotNull KekropProvision kekropProvision) {
        if (this.provides.isReadOnly()) {
            this.provides = KekropProvisionList.of();
        }
        provides.add(kekropProvision);
        return this;
    }

    @NotNull
    public KekropModuleDescriptor build() {
        return new KekropModuleDescriptor(
                isOpen,
                KekropRequirementList.copyOf(requires),
                KekropExportList.copyOf(exports),
                KekropOpeningList.copyOf(opens),
                KekropModuleUseList.copyOf(uses),
                KekropProvisionList.copyOf(provides));
    }
}
