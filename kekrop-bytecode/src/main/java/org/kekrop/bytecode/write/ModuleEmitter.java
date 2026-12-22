package org.kekrop.bytecode.write;

import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ModuleAttribute;
import java.lang.classfile.attribute.RuntimeInvisibleAnnotationsAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ModuleDesc;
import java.lang.constant.PackageDesc;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptor;
import org.kekrop.model.ast.module.export.KekropExport;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.module.opening.KekropOpening;
import org.kekrop.model.ast.module.provision.KekropProvision;
import org.kekrop.model.ast.module.requirement.KekropRequirement;
import org.kekrop.model.collection.list.ReadOnlyKekropList;

/**
 * Write entry for a {@code module-info.class}: turns a {@link KekropModule} into bytecode through the Class-File
 * API. The write half of the module facade path (BYTECODE-MODULES-1), separate from {@code ClassEmitter} because a
 * module descriptor is not a {@code KekropClass}.
 * <p>
 * Emits the {@code module-info} class shell ({@code ACC_MODULE}, no super), the module name, the {@code open}
 * flag, the {@code requires} directives ({@code static} → {@code ACC_STATIC_PHASE}, {@code transitive} →
 * {@code ACC_TRANSITIVE}), {@code exports}, {@code opens}, {@code uses}, {@code provides} and the module
 * annotations. The module {@code version} is not modeled (BYTECODE-MODULES-1) and is not written; the
 * mandated/synthetic flags are not reconstructed. The class is written at major version 69, like every class
 * created without original bytes (BYTECODE-VERSION-1).
 * <p>
 * <strong>Not part of the published API</strong> — driven by {@link org.kekrop.bytecode.BytecodeMapper}.
 */
public final class ModuleEmitter {

    private static final ClassDesc MODULE_INFO = ClassDesc.ofInternalName("module-info");

    /**
     * Regenerates one {@code module-info.class} from the model. See
     * {@link org.kekrop.bytecode.BytecodeMapper#writeModule(KekropModule)} for the full contract.
     *
     * @param module the module model to emit
     * @return the bytes of the regenerated {@code module-info.class}
     * @throws BytecodeException if the model cannot be emitted to valid bytecode
     */
    public byte @NotNull [] emit(@NotNull KekropModule module) {
        try {
            KekropModuleDescriptor descriptor = module.getDescriptor();
            ModuleAttribute moduleAttribute =
                    ModuleAttribute.of(
                            ModuleDesc.of(module.getName()),
                            builder -> {
                                // `open` is the only modeled module-level flag; the version is not
                                // modeled (BYTECODE-MODULES-1).
                                builder.moduleFlags(descriptor.isOpen() ? ClassFile.ACC_OPEN : 0);
                                for (KekropRequirement requirement : descriptor.getRequires()) {
                                    int requireAccess =
                                            (requirement.isStatic()
                                                            ? ClassFile.ACC_STATIC_PHASE
                                                            : 0)
                                                    | (requirement.isTransitive()
                                                            ? ClassFile.ACC_TRANSITIVE
                                                            : 0);
                                    // The requires `version` is not modeled (BYTECODE-MODULES-1);
                                    // mandated/synthetic are not
                                    // reconstructed, so java.base is emitted as an ordinary
                                    // requires (the JVM does not need the
                                    // mandated bit for validity, only for exact byte fidelity).
                                    builder.requires(
                                            ModuleDesc.of(requirement.getModuleName()),
                                            requireAccess,
                                            null);
                                }
                                for (KekropExport export : descriptor.getExports()) {
                                    // An unqualified export carries no target modules; access
                                    // (mandated/synthetic) is not set.
                                    builder.exports(
                                            PackageDesc.of(export.getPackageName()),
                                            0,
                                            targets(export.getToModules()));
                                }
                                for (KekropOpening opening : descriptor.getOpens()) {
                                    builder.opens(
                                            PackageDesc.of(opening.getPackageName()),
                                            0,
                                            targets(opening.getToModules()));
                                }
                                for (String service : descriptor.getUses()) {
                                    builder.uses(ClassDesc.of(service));
                                }
                                for (KekropProvision provision : descriptor.getProvides()) {
                                    builder.provides(
                                            ClassDesc.of(provision.getServiceName()),
                                            classDescs(provision.getImplementations()));
                                }
                            });
            // A module-info is a class file with the ACC_MODULE pseudo-access and no
            // super/interfaces. It is a
            // created class, so it is written at major version 69 whatever the running JDK's latest
            // version is.
            return ClassFile.of()
                    .build(
                            MODULE_INFO,
                            classBuilder -> {
                                classBuilder.withVersion(ClassFile.JAVA_25_VERSION, 0);
                                classBuilder.withFlags(ClassFile.ACC_MODULE);
                                classBuilder.with(moduleAttribute);
                                // Module annotations are class-level annotations on module-info,
                                // emitted after the Module
                                // attribute via the reusable annotation emitter
                                // (BYTECODE-MODULES-1/BYTECODE-ANNOTATIONS-1).
                                emitModuleAnnotations(module, classBuilder);
                            });
        } catch (BytecodeException e) {
            throw e;
        } catch (RuntimeException e) {
            // Surface any lower-level failure as the facade's single failure type; nothing partial
            // escapes because the byte array is only returned once, fully built.
            throw new BytecodeException(
                    "Failed to emit module '"
                            + module.getName()
                            + "' to bytecode: "
                            + e.getMessage(),
                    e);
        }
    }

    /**
     * Emits the module's class-level annotations via the reusable {@link AnnotationEmitter},
     * exactly as {@code ClassEmitter} does for a class — a module's annotations are stored as
     * annotations on the {@code module-info} class.
     */
    private void emitModuleAnnotations(
            @NotNull KekropModule module, @NotNull ClassBuilder classBuilder) {
        AnnotationEmitter annotationEmitter = new AnnotationEmitter();
        RuntimeVisibleAnnotationsAttribute visible =
                annotationEmitter.visibleAttribute(module.getAnnotationMap());
        if (visible != null) {
            classBuilder.with(visible);
        }
        RuntimeInvisibleAnnotationsAttribute invisible =
                annotationEmitter.invisibleAttribute(module.getAnnotationMap());
        if (invisible != null) {
            classBuilder.with(invisible);
        }
    }

    /** The given dotted class names as class descriptors (e.g. provides implementations). */
    private static ClassDesc @NotNull [] classDescs(@NotNull ReadOnlyKekropList<String> names) {
        List<ClassDesc> descs = new ArrayList<>();
        for (String name : names) {
            descs.add(ClassDesc.of(name));
        }
        return descs.toArray(ClassDesc[]::new);
    }

    /**
     * The target modules of a qualified export/opens, or none for an unqualified one (an empty array is the
     * canonical unqualified form).
     */
    private static ModuleDesc @NotNull [] targets(@NotNull ReadOnlyKekropList<String> toModules) {
        List<ModuleDesc> modules = new ArrayList<>();
        for (String module : toModules) {
            modules.add(ModuleDesc.of(module));
        }
        return modules.toArray(ModuleDesc[]::new);
    }
}
