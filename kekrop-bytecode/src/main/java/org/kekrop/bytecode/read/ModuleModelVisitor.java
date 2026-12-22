package org.kekrop.bytecode.read;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.attribute.ModuleAttribute;
import java.lang.classfile.attribute.ModuleExportInfo;
import java.lang.classfile.attribute.ModuleOpenInfo;
import java.lang.classfile.attribute.ModuleProvideInfo;
import java.lang.classfile.attribute.ModuleRequireInfo;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.ModuleEntry;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptorBuilder;
import org.kekrop.model.ast.module.export.KekropExportBuilder;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.module.module.KekropModuleBuilder;
import org.kekrop.model.ast.module.opening.KekropOpeningBuilder;
import org.kekrop.model.ast.module.provision.KekropProvisionBuilder;
import org.kekrop.model.ast.module.requirement.KekropRequirementBuilder;

/**
 * Read entry for a {@code module-info.class}: reads the {@code ModuleAttribute} of a parsed
 * {@link ClassModel} into a {@link KekropModule}, then exposes the built model via {@link #getResult()}.
 * This is the read half of the module facade path (BYTECODE-MODULES-1), separate from
 * {@code ClassModelVisitor} because a module descriptor is not a {@code KekropClass}.
 * <p>
 * The module name, the {@code open} flag ({@code ACC_OPEN}), the {@code requires} directives
 * ({@code ACC_STATIC_PHASE} → {@code static}, {@code ACC_TRANSITIVE} → {@code transitive}), the
 * {@code exports}/{@code opens} directives, the {@code uses}/{@code provides} directives and the module
 * annotations are read. The module {@code version}, a main class and the {@code mandated}/{@code synthetic}
 * flags have no model slot and are dropped (BYTECODE-MODULES-1).
 * <p>
 * <strong>Not part of the published API</strong> — driven by {@link org.kekrop.bytecode.BytecodeMapper}.
 */
public final class ModuleModelVisitor {

    @NotNull
    private final KekropModuleDescriptorBuilder descriptorBuilder =
            new KekropModuleDescriptorBuilder();

    /**
     * Module annotations. A module's annotations live as class-level annotations on {@code module-info}, so
     * they are read with the reusable annotation reader and applied to the module builder in
     * {@link #getResult()} (BYTECODE-MODULES-1).
     */
    @NotNull private final List<AnnotationModelVisitor> annotations;

    private final String moduleName;
    private final boolean hasModule;

    /**
     * Reads the module descriptor (name, flags and directives) and the module annotations of the parsed class.
     * A class without a {@code Module} attribute is accepted here; {@link #getResult()} then refuses it.
     *
     * @param model the parsed {@code module-info.class}
     */
    public ModuleModelVisitor(@NotNull ClassModel model) {
        ModuleAttribute module = model.findAttribute(Attributes.module()).orElse(null);
        this.hasModule = module != null;
        this.annotations = AnnotationModelVisitor.readAll(model);
        if (module == null) {
            this.moduleName = "";
            return;
        }
        // The module header. `version` is not modeled (BYTECODE-MODULES-1) and is dropped; `open`
        // is the only modeled
        // module-level flag. The mandated/synthetic module flags likewise have no model slot.
        this.moduleName = module.moduleName().name().stringValue();
        if ((module.moduleFlagsMask() & ClassFile.ACC_OPEN) != 0) {
            descriptorBuilder.withOpen(true);
        }
        for (ModuleRequireInfo require : module.requires()) {
            readRequire(require);
        }
        for (ModuleExportInfo export : module.exports()) {
            readExport(export);
        }
        for (ModuleOpenInfo open : module.opens()) {
            readOpen(open);
        }
        for (ClassEntry use : module.uses()) {
            // A used service is a class reference (internal/slash form); store the dotted
            // service name (BYTECODE-MODULES-1).
            descriptorBuilder.withUse(toDotted(use.asInternalName()));
        }
        for (ModuleProvideInfo provide : module.provides()) {
            readProvide(provide);
        }
    }

    private void readRequire(@NotNull ModuleRequireInfo require) {
        // Requires name + the two modeled flags. ACC_TRANSITIVE/ACC_STATIC_PHASE are
        // overloaded onto the same bits as ACC_OPEN/0x0040 at the module level, but here the
        // context is a require, so they decode as transitive/static. mandated/synthetic and the
        // requires `version` are dropped (BYTECODE-MODULES-1).
        int access = require.requiresFlagsMask();
        descriptorBuilder.withRequire(
                new KekropRequirementBuilder()
                        .withModuleName(require.requires().name().stringValue())
                        .withStatic((access & ClassFile.ACC_STATIC_PHASE) != 0)
                        .withTransitive((access & ClassFile.ACC_TRANSITIVE) != 0)
                        .build());
    }

    private void readExport(@NotNull ModuleExportInfo export) {
        // Packages are in internal (slash) form in the Module attribute; the model is
        // source-level, so the dotted package name is stored (BYTECODE-MODULES-1). The target
        // modules are already
        // dotted names; an empty list is an unqualified export (to all). access dropped.
        KekropExportBuilder builder =
                new KekropExportBuilder()
                        .withPackageName(toDotted(export.exportedPackage().name().stringValue()));
        for (ModuleEntry target : export.exportsTo()) {
            builder.withToModule(target.name().stringValue());
        }
        descriptorBuilder.withExport(builder.build());
    }

    private void readOpen(@NotNull ModuleOpenInfo open) {
        // Mirror readExport for the opens directive.
        KekropOpeningBuilder builder =
                new KekropOpeningBuilder()
                        .withPackageName(toDotted(open.openedPackage().name().stringValue()));
        for (ModuleEntry target : open.opensTo()) {
            builder.withToModule(target.name().stringValue());
        }
        descriptorBuilder.withOpening(builder.build());
    }

    private void readProvide(@NotNull ModuleProvideInfo provide) {
        // Provides a service with one or more implementation classes; both the service
        // and the implementations are class references in internal form, stored dotted
        // (BYTECODE-MODULES-1).
        KekropProvisionBuilder provision =
                new KekropProvisionBuilder()
                        .withServiceName(toDotted(provide.provides().asInternalName()));
        for (ClassEntry provider : provide.providesWith()) {
            provision.withImplementation(toDotted(provider.asInternalName()));
        }
        descriptorBuilder.withProvision(provision.build());
    }

    /**
     * Returns the module model built from the {@code Module} attribute.
     *
     * @return the module model
     * @throws BytecodeException if the class carried no {@code Module} attribute, or if the model cannot
     *                           represent it
     */
    @NotNull
    public KekropModule getResult() {
        if (!hasModule) {
            throw new BytecodeException(
                    "The class has no Module attribute; there is no module-info to build");
        }
        try {
            KekropModuleBuilder builder =
                    new KekropModuleBuilder()
                            .withName(moduleName)
                            .withDescriptor(descriptorBuilder.build());
            // Module annotations are applied last: each reader's getResult() builds its node only
            // now.
            for (AnnotationModelVisitor annotation : annotations) {
                builder.withAnnotation(annotation.getResult());
            }
            return builder.build();
        } catch (KekropStructureException e) {
            // The model refused to represent this module; surface the facade's single failure type
            // and
            // keep no partial output, mirroring ClassModelVisitor.getResult().
            throw new BytecodeException(
                    "Cannot represent module '"
                            + moduleName
                            + "' in the Kekrop model: "
                            + e.getMessage(),
                    e);
        }
    }

    /** A package name in the source-level dotted form, from the Module attribute's internal (slash) form. */
    @NotNull
    private static String toDotted(@NotNull String internalPackageName) {
        return internalPackageName.replace('/', '.');
    }
}
