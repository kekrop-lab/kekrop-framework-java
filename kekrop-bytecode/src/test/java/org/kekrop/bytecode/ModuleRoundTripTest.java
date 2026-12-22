package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.Annotation;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.ModuleAttribute;
import java.lang.classfile.attribute.ModuleAttribute.ModuleAttributeBuilder;
import java.lang.classfile.attribute.ModuleMainClassAttribute;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.lang.constant.ModuleDesc;
import java.lang.constant.PackageDesc;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptorBuilder;
import org.kekrop.model.ast.module.export.KekropExport;
import org.kekrop.model.ast.module.export.KekropExportBuilder;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.module.module.KekropModuleBuilder;
import org.kekrop.model.ast.module.opening.KekropOpening;
import org.kekrop.model.ast.module.opening.KekropOpeningBuilder;
import org.kekrop.model.ast.module.provision.KekropProvision;
import org.kekrop.model.ast.module.provision.KekropProvisionBuilder;
import org.kekrop.model.ast.module.requirement.KekropRequirement;
import org.kekrop.model.ast.module.requirement.KekropRequirementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * Specification (BYTECODE-MODULES-1) for the <em>module</em> round-trip
 * through the new {@link BytecodeMapper} facade path: a {@code module-info.class}'s header (module name +
 * the {@code open} flag) and its {@code requires} directives (name, {@code static}, {@code transitive})
 * survive {@code readModule(writeModule(model))}, and the same construct in raw bytecode is read and
 * re-emitted valid.
 * <p>
 * <strong>Why a separate facade path (BYTECODE-MODULES-1).</strong> A module descriptor is NOT a {@code KekropClass}: the
 * name {@code module-info} is not a valid qualified name and {@code ACC_MODULE} has no class subtype. So
 * the module is translated through {@link BytecodeMapper#readModule(byte[])} /
 * {@link BytecodeMapper#writeModule(KekropModule)}, never through {@code read}/{@code write}.
 * <p>
 * <strong>Scope of this slice (7.3a).</strong> Module name, the {@code open} flag
 * ({@code KekropModuleDescriptor.isOpen()} ↔ {@code ACC_OPEN}), and {@code requires}
 * ({@code KekropRequirement}: {@code moduleName} + {@code static} ↔ {@code ACC_STATIC_PHASE} +
 * {@code transitive} ↔ {@code ACC_TRANSITIVE}). {@code exports}/{@code opens} are a later slice,
 * as are {@code uses}/{@code provides} + module annotations.
 * <p>
 * <strong>Model gaps pinned here (BYTECODE-MODULES-1).</strong> The module {@code version}, a main class, and the
 * {@code mandated}/{@code synthetic} flags have no model slot and are dropped on read; in particular a
 * {@code requires mandated java.base} reads back as an ordinary {@code requires java.base} (no flag).
 * Every emitted module includes {@code java.base} (every module requires it), so the read-side fixtures
 * carry it and the emit-side fixtures hand it in.
 * <p>
 * <strong>The oracle is real model equality on the parts in scope</strong> — unlike {@code KekropClass},
 * {@code KekropRequirement.equals} compares {@code moduleName + static + transitive}, so the
 * {@code requires} set round-trips by value; the header is asserted field-by-field
 * ({@code getName()}, {@code getDescriptor().isOpen()}). Every emitted {@code byte[]} passes the JDK verifier through
 * {@link BytecodeAssertions} ({@code AGENTS.md} Part 2 §1).
 */
class ModuleRoundTripTest {

    private static final String JAVA_BASE = "java.base";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- readModule(writeModule(model)): emit a hand-built module, verify the bytes, read it back
    // ----

    @Nested
    class EmitThenRead {

        // BYTECODE-MODULES-1, BYTECODE-MODULES-3
        @Test
        void namedClosedModule_roundTripsNameAndClosedFlag() {

            KekropModule model =
                    module("com.example.app", false, requires(JAVA_BASE, false, false));

            KekropModule result = emitReadBack(model);

            assertThat(result.getName()).isEqualTo("com.example.app");
            assertThat(result.getDescriptor().isOpen()).isFalse();
            assertThat(result.getDescriptor().getRequires())
                    .containsExactly(requires(JAVA_BASE, false, false));
        }

        // BYTECODE-MODULES-3
        @Test
        void openModule_roundTripsTheOpenFlag() {

            KekropModule model = module("com.example.app", true, requires(JAVA_BASE, false, false));

            KekropModule result = emitReadBack(model);

            assertThat(result.getDescriptor().isOpen()).isTrue();
        }

        // BYTECODE-MODULES-3
        @Test
        void requiresWithStaticAndTransitive_roundTripTheirFlags() {

            KekropModule model =
                    module(
                            "com.example.app",
                            false,
                            requires(JAVA_BASE, false, false),
                            requires("com.lib.optional", true, false),
                            requires("com.api.public", false, true));

            KekropModule result = emitReadBack(model);

            assertThat(result.getDescriptor().getRequires())
                    .containsExactlyInAnyOrder(
                            requires(JAVA_BASE, false, false),
                            requires("com.lib.optional", true, false),
                            requires("com.api.public", false, true));
        }

        // BYTECODE-MODULES-3
        @Test
        void unqualifiedExport_roundTrips() {

            KekropModule model =
                    moduleWith(
                            "com.example.app",
                            baseDescriptor().withExport(export("com.example.api")));

            KekropModule result = emitReadBack(model);

            assertThat(result.getDescriptor().getExports())
                    .containsExactly(export("com.example.api"));
        }

        // BYTECODE-MODULES-3
        @Test
        void qualifiedExport_roundTripsTargetModules() {

            KekropModule model =
                    moduleWith(
                            "com.example.app",
                            baseDescriptor()
                                    .withExport(
                                            export(
                                                    "com.example.internal",
                                                    "com.trusted.a",
                                                    "com.trusted.b")));

            KekropModule result = emitReadBack(model);

            assertThat(result.getDescriptor().getExports())
                    .containsExactly(
                            export("com.example.internal", "com.trusted.a", "com.trusted.b"));
        }

        // BYTECODE-MODULES-3
        @Test
        void opens_qualifiedAndUnqualified_roundTrip() {

            KekropModule model =
                    moduleWith(
                            "com.example.app",
                            baseDescriptor()
                                    .withOpening(opening("com.example.impl"))
                                    .withOpening(opening("com.example.spi", "com.framework")));

            KekropModule result = emitReadBack(model);

            assertThat(result.getDescriptor().getOpens())
                    .containsExactly(
                            opening("com.example.impl"),
                            opening("com.example.spi", "com.framework"));
        }

        // BYTECODE-MODULES-3
        @Test
        void uses_roundTrips() {

            KekropModule model =
                    moduleWith(
                            "com.example.app", baseDescriptor().withUse("com.example.spi.Service"));

            KekropModule result = emitReadBack(model);

            assertThat(result.getDescriptor().getUses()).containsExactly("com.example.spi.Service");
        }

        // BYTECODE-MODULES-3
        @Test
        void provides_roundTripsServiceAndImplementations() {

            KekropModule model =
                    moduleWith(
                            "com.example.app",
                            baseDescriptor()
                                    .withProvision(
                                            provides(
                                                    "com.example.spi.Service",
                                                    "com.example.impl.Fast",
                                                    "com.example.impl.Slow")));

            KekropModule result = emitReadBack(model);

            assertThat(result.getDescriptor().getProvides())
                    .containsExactly(
                            provides(
                                    "com.example.spi.Service",
                                    "com.example.impl.Fast",
                                    "com.example.impl.Slow"));
        }

        // BYTECODE-MODULES-3, BYTECODE-MODULES-7
        @Test
        void moduleAnnotation_roundTrips() {

            KekropModule model =
                    moduleWith(
                            "com.example.app", baseDescriptor(), annotation("com.example.Marker"));

            KekropModule result = emitReadBack(model);

            // KekropModule.equals ignores the annotation map, so it is asserted field-by-field
            // here.
            assertThat(result.getAnnotationMap().containsKey(type("com.example.Marker"))).isTrue();
        }

        /** Emits the module, asserts the bytes pass {@link BytecodeAssertions}, then reads them back. */
        private KekropModule emitReadBack(KekropModule model) {
            byte[] bytes = mapper.writeModule(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.readModule(bytes);
        }
    }

    // --- writeModule(readModule(bytes)): read javac-shaped module-info, verify model and re-emit
    // ------

    @Nested
    class ReadThenEmit {

        // BYTECODE-MODULES-1, BYTECODE-MODULES-4, BYTECODE-MODULES-5
        @Test
        void moduleInfo_fromRawBytecode_readsNameAndRequires() {

            byte[] bytes =
                    moduleInfo(
                            "com.example.app",
                            0,
                            mb -> {
                                // A real module-info always carries `requires mandated java.base`;
                                // the mandated flag has
                                // no model slot and is dropped, so it reads back as an ordinary
                                // requires (BYTECODE-MODULES-1).
                                mb.requires(ModuleDesc.of(JAVA_BASE), ClassFile.ACC_MANDATED, null);
                                mb.requires(
                                        ModuleDesc.of("com.api.public"),
                                        ClassFile.ACC_TRANSITIVE,
                                        null);
                            });

            KekropModule model = mapper.readModule(bytes);

            assertThat(model.getName()).isEqualTo("com.example.app");
            assertThat(model.getDescriptor().getRequires())
                    .containsExactlyInAnyOrder(
                            requires(JAVA_BASE, false, false),
                            requires("com.api.public", false, true));
            BytecodeAssertions.assertValid(mapper.writeModule(model));
        }

        @Test
        void openModuleInfo_fromRawBytecode_readsOpenFlag() {

            byte[] bytes =
                    moduleInfo(
                            "com.example.app",
                            ClassFile.ACC_OPEN,
                            mb ->
                                    mb.requires(
                                            ModuleDesc.of(JAVA_BASE),
                                            ClassFile.ACC_MANDATED,
                                            null));

            KekropModule model = mapper.readModule(bytes);

            assertThat(model.getDescriptor().isOpen()).isTrue();
            BytecodeAssertions.assertValid(mapper.writeModule(model));
        }

        @Test
        void staticRequire_fromRawBytecode_readsTheStaticFlag() {

            byte[] bytes =
                    moduleInfo(
                            "com.example.app",
                            0,
                            mb -> {
                                mb.requires(ModuleDesc.of(JAVA_BASE), ClassFile.ACC_MANDATED, null);
                                mb.requires(
                                        ModuleDesc.of("com.lib.optional"),
                                        ClassFile.ACC_STATIC_PHASE,
                                        null);
                            });

            KekropModule model = mapper.readModule(bytes);

            assertThat(model.getDescriptor().getRequires())
                    .contains(requires("com.lib.optional", true, false));
            BytecodeAssertions.assertValid(mapper.writeModule(model));
        }

        // BYTECODE-MODULES-4
        @Test
        void exports_fromRawBytecode_readWithDottedPackageName() {

            byte[] bytes =
                    moduleInfo(
                            "com.example.app",
                            0,
                            mb -> {
                                mb.requires(ModuleDesc.of(JAVA_BASE), ClassFile.ACC_MANDATED, null);
                                // Packages in the Module attribute are in internal (slash) form.
                                mb.exports(PackageDesc.ofInternalName("com/example/api"), 0);
                                mb.exports(
                                        PackageDesc.ofInternalName("com/example/internal"),
                                        0,
                                        ModuleDesc.of("com.trusted"));
                            });

            KekropModule model = mapper.readModule(bytes);

            // The slash-form package name reads back as a dotted, source-level package name.
            assertThat(model.getDescriptor().getExports())
                    .containsExactlyInAnyOrder(
                            export("com.example.api"),
                            export("com.example.internal", "com.trusted"));
            BytecodeAssertions.assertValid(mapper.writeModule(model));
        }

        // BYTECODE-MODULES-4
        @Test
        void opens_fromRawBytecode_readWithDottedPackageName() {

            byte[] bytes =
                    moduleInfo(
                            "com.example.app",
                            0,
                            mb -> {
                                mb.requires(ModuleDesc.of(JAVA_BASE), ClassFile.ACC_MANDATED, null);
                                mb.opens(PackageDesc.ofInternalName("com/example/impl"), 0);
                            });

            KekropModule model = mapper.readModule(bytes);

            assertThat(model.getDescriptor().getOpens())
                    .containsExactly(opening("com.example.impl"));
            BytecodeAssertions.assertValid(mapper.writeModule(model));
        }

        // BYTECODE-MODULES-4
        @Test
        void uses_fromRawBytecode_readWithDottedServiceName() {

            byte[] bytes =
                    moduleInfo(
                            "com.example.app",
                            0,
                            mb -> {
                                mb.requires(ModuleDesc.of(JAVA_BASE), ClassFile.ACC_MANDATED, null);
                                // A used service is a CONSTANT_Class in internal (slash) form.
                                mb.uses(ClassDesc.ofInternalName("com/example/spi/Service"));
                            });

            KekropModule model = mapper.readModule(bytes);

            assertThat(model.getDescriptor().getUses()).containsExactly("com.example.spi.Service");
            BytecodeAssertions.assertValid(mapper.writeModule(model));
        }

        // BYTECODE-MODULES-4
        @Test
        void provides_fromRawBytecode_readWithDottedNames() {

            byte[] bytes =
                    moduleInfo(
                            "com.example.app",
                            0,
                            mb -> {
                                mb.requires(ModuleDesc.of(JAVA_BASE), ClassFile.ACC_MANDATED, null);
                                mb.provides(
                                        ClassDesc.ofInternalName("com/example/spi/Service"),
                                        ClassDesc.ofInternalName("com/example/impl/Fast"),
                                        ClassDesc.ofInternalName("com/example/impl/Slow"));
                            });

            KekropModule model = mapper.readModule(bytes);

            assertThat(model.getDescriptor().getProvides())
                    .containsExactly(
                            provides(
                                    "com.example.spi.Service",
                                    "com.example.impl.Fast",
                                    "com.example.impl.Slow"));
            BytecodeAssertions.assertValid(mapper.writeModule(model));
        }

        // BYTECODE-MODULES-7
        @Test
        void moduleAnnotation_fromRawBytecode_read() {

            byte[] bytes = moduleInfoWithAnnotation("com.example.app", "Lcom/example/Marker;");

            KekropModule model = mapper.readModule(bytes);

            assertThat(model.getAnnotationMap().containsKey(type("com.example.Marker"))).isTrue();
            BytecodeAssertions.assertValid(mapper.writeModule(model));
        }
    }

    // BYTECODE-MODULES-5
    @Test
    void versionAndMainClass_fromRawBytecode_areDroppedOnReadAndAbsentOnWrite() {

        byte[] original =
                ClassFile.of()
                        .build(
                                MODULE_INFO,
                                clb -> {
                                    clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                                    clb.withFlags(ClassFile.ACC_MODULE);
                                    clb.with(
                                            ModuleAttribute.of(
                                                    ModuleDesc.of("com.example.app"),
                                                    mb -> {
                                                        mb.moduleVersion("1.2.3");
                                                        mb.requires(
                                                                ModuleDesc.of(JAVA_BASE),
                                                                ClassFile.ACC_MANDATED,
                                                                null);
                                                        mb.exports(
                                                                PackageDesc.ofInternalName(
                                                                        "com/example/app"),
                                                                0);
                                                    }));
                                    clb.with(
                                            ModuleMainClassAttribute.of(
                                                    ClassDesc.ofInternalName(
                                                            "com/example/app/Main")));
                                });

        byte[] rewritten = mapper.writeModule(mapper.readModule(original));

        var rewrittenModel = ClassFile.of().parse(rewritten);
        String[] version = {
            rewrittenModel
                    .findAttribute(Attributes.module())
                    .orElseThrow()
                    .moduleVersion()
                    .map(Utf8Entry::stringValue)
                    .orElse(null)
        };
        String[] mainClass = {
            rewrittenModel
                    .findAttribute(Attributes.moduleMainClass())
                    .map(attribute -> attribute.mainClass().asInternalName())
                    .orElse(null)
        };
        assertThat(version[0]).as("module version on write").isNull();
        assertThat(mainClass[0]).as("ModuleMainClass on write").isNull();
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsTwoModulesIndependently() {

            byte[] firstBytes =
                    moduleInfo(
                            "com.example.first",
                            0,
                            mb ->
                                    mb.requires(
                                            ModuleDesc.of(JAVA_BASE),
                                            ClassFile.ACC_MANDATED,
                                            null));
            byte[] secondBytes =
                    moduleInfo(
                            "com.example.second",
                            ClassFile.ACC_OPEN,
                            mb ->
                                    mb.requires(
                                            ModuleDesc.of(JAVA_BASE),
                                            ClassFile.ACC_MANDATED,
                                            null));

            KekropModule first = mapper.readModule(firstBytes);
            KekropModule second = mapper.readModule(secondBytes);

            // No bleed-through: each module carries only its own name and open flag.
            assertThat(first.getName()).isEqualTo("com.example.first");
            assertThat(first.getDescriptor().isOpen()).isFalse();
            assertThat(second.getName()).isEqualTo("com.example.second");
            assertThat(second.getDescriptor().isOpen()).isTrue();
        }
    }

    // === fixtures: model builders
    // =====================================================================

    private static KekropModule module(String name, boolean open, KekropRequirement... requires) {
        KekropModuleDescriptorBuilder descriptor =
                new KekropModuleDescriptorBuilder().withOpen(open);
        for (KekropRequirement requirement : requires) {
            descriptor.withRequire(requirement);
        }
        return new KekropModuleBuilder().withName(name).withDescriptor(descriptor.build()).build();
    }

    private static KekropRequirement requires(
            String moduleName, boolean isStatic, boolean isTransitive) {
        return new KekropRequirementBuilder()
                .withModuleName(moduleName)
                .withStatic(isStatic)
                .withTransitive(isTransitive)
                .build();
    }

    private static KekropModule moduleWith(
            String name,
            KekropModuleDescriptorBuilder descriptor,
            KekropAnnotation... annotations) {
        KekropModuleBuilder builder =
                new KekropModuleBuilder().withName(name).withDescriptor(descriptor.build());
        for (KekropAnnotation annotation : annotations) {
            builder.withAnnotation(annotation);
        }
        return builder.build();
    }

    private static KekropProvision provides(String serviceName, String... implementations) {
        KekropProvisionBuilder builder = new KekropProvisionBuilder().withServiceName(serviceName);
        for (String implementation : implementations) {
            builder.withImplementation(implementation);
        }
        return builder.build();
    }

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropAnnotation annotation(String qName) {
        return new KekropAnnotationBuilder(type(qName)).withVisible(true).build();
    }

    /** A descriptor pre-seeded with the mandatory {@code requires java.base}, so export/opens stay valid. */
    private static KekropModuleDescriptorBuilder baseDescriptor() {
        return new KekropModuleDescriptorBuilder().withRequire(requires(JAVA_BASE, false, false));
    }

    private static KekropExport export(String packageName, String... toModules) {
        KekropExportBuilder builder = new KekropExportBuilder().withPackageName(packageName);
        for (String module : toModules) {
            builder.withToModule(module);
        }
        return builder.build();
    }

    private static KekropOpening opening(String packageName, String... toModules) {
        KekropOpeningBuilder builder = new KekropOpeningBuilder().withPackageName(packageName);
        for (String module : toModules) {
            builder.withToModule(module);
        }
        return builder.build();
    }

    // === fixtures: raw, javac-shaped bytecode (independent of our own emitter)
    // ========================

    private static final ClassDesc MODULE_INFO = ClassDesc.of("module-info");

    /** A {@code module-info.class} carrying the {@code Module} attribute, built with the raw Class-File API. */
    private static byte[] moduleInfo(
            String moduleName,
            int moduleAccess,
            java.util.function.Consumer<ModuleAttributeBuilder> body) {
        return ClassFile.of()
                .build(
                        MODULE_INFO,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_MODULE);
                            clb.with(
                                    ModuleAttribute.of(
                                            ModuleDesc.of(moduleName),
                                            mb -> {
                                                mb.moduleFlags(moduleAccess);
                                                body.accept(mb);
                                            }));
                        });
    }

    /** A {@code module-info.class} carrying a class-level annotation (module annotations live there). */
    private static byte[] moduleInfoWithAnnotation(String moduleName, String annotationDescriptor) {
        return ClassFile.of()
                .build(
                        MODULE_INFO,
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_MODULE);
                            clb.with(
                                    ModuleAttribute.of(
                                            ModuleDesc.of(moduleName),
                                            mb ->
                                                    mb.requires(
                                                            ModuleDesc.of(JAVA_BASE),
                                                            ClassFile.ACC_MANDATED,
                                                            null)));
                            clb.with(
                                    RuntimeVisibleAnnotationsAttribute.of(
                                            Annotation.of(
                                                    ClassDesc.ofDescriptor(annotationDescriptor))));
                        });
    }

    // === helpers
    // ======================================================================================
}
