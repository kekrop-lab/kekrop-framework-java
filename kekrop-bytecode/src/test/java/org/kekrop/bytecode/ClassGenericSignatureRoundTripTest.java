package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.variable.KekropTypeVariable;
import org.kekrop.model.ast.type.variable.KekropTypeVariableBuilder;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardType.BoundType;
import org.kekrop.model.ast.type.wildcard.KekropWildcardTypeBuilder;
import org.kekrop.model.ast.typearg.KekropTypeArgument;
import org.kekrop.model.ast.typearg.KekropTypeArgumentBuilder;
import org.kekrop.model.ast.typearg.list.KekropTypeArgumentList;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

/**
 * Specification (BYTECODE-GENERICS-1) for the <em>class generic-signature</em> round-trip through
 * the {@link BytecodeMapper} facade: a class's formal type parameters
 * ({@code getTypeParameterList()}) and its generic supertypes (a parameterized superclass / interfaces,
 * carrying type variables and wildcards) — the {@code Signature} attribute of a class — survive
 * {@code read(write(model))}, and the same constructs in raw bytecode are read and re-emitted valid.
 * Scope is exactly the first slice of BYTECODE-GENERICS-1 and nothing else (field and
 * method signatures are slices 6.2 / 6.3).
 * <p>
 * <strong>Why generics are a second pass over the types.</strong> Generics live ONLY in the
 * {@code Signature} attribute; the descriptor is the erased form. {@code List<String>} is descriptor
 * {@code Ljava/util/List;} (no arguments — what the erased path builds) PLUS signature
 * {@code Ljava/util/List<Ljava/lang/String;>;}. When a node carries a {@code signature} it is
 * authoritative for the generic shape and the rich {@code KekropType} ({@code argumentList} /
 * {@code KekropTypeVariable} / {@code KekropWildcardType}) is rebuilt from it; when {@code signature}
 * is {@code null}, the erased path stands. Carriers are {@code KekropPlainClass} and
 * {@code KekropInterface} ({@code withTypeParameter} exists on both); enum / annotation / record are
 * not generic in Java.
 * <p>
 * <strong>The two read rules (BYTECODE-GENERICS-1) this suite pins.</strong>
 * <ul>
 *   <li><strong>Two-phase type-variable scope resolution.</strong> A use of {@code T} is surfaced only
 *       as a name string, but {@code KekropTypeVariable} references the declaring
 *       {@code KekropTypeParameter}. The reader records the parameter names first, then resolves uses
 *       against them — mandatory because a bound may forward- or self-reference its own parameter
 *       ({@code <T extends Comparable<T>>}).</li>
 *   <li><strong>Name-only use-site type parameters.</strong> Because {@code KekropTypeVariable.equals}
 *       compares the WHOLE {@code KekropTypeParameter} including its {@code bounds}, a use of {@code T}
 *       carries a <em>name-only</em> {@code KekropTypeParameter} (no bounds); the bounds live only on
 *       the declaration in {@code getTypeParameterList()}. This keeps {@code <T extends Comparable<T>>}
 *       finite. Hand-built fixtures here therefore build every use-site {@code KekropTypeVariable} from
 *       a name-only parameter ({@link #typeVar(String)}), or model equality after round-trip would not
 *       hold.</li>
 * </ul>
 * <p>
 * <strong>The implicit {@code java.lang.Object} class bound is dropped.</strong> An unbounded
 * {@code <T>} is {@code <T:Ljava/lang/Object;>} in bytecode; the single implicit {@code Object} class
 * bound is a kind artifact (parallel to the implied-flag drops of BYTECODE-MODIFIERS-5) and maps to an
 * <em>empty</em> bound list, so a read-built {@code <T>} equals a hand-built name-only parameter.
 * The model does not distinguish a class bound from an interface bound — both collapse into the
 * {@code bounds} list — so the byte-level colon placement is not part of the oracle (model equality is).
 * <p>
 * <strong>The oracle is asserted field-by-field, per BYTECODE-GENERICS-1.</strong> {@code getTypeParameterList()}
 * (declarations, bounds included), the generic {@code getSuperClassType()} and {@code getInterfaceList()}
 * — compared by model equality, which for these nodes is real: {@code KekropComplexType.equals} compares
 * {@code argumentList}, {@code KekropTypeParameter.equals} compares {@code bounds},
 * {@code KekropWildcardType.equals} compares {@code boundType + bound}. The class header itself stays
 * field-by-field ({@code KekropClass.equals} is qName-only — header-test caveat). Every emitted {@code byte[]}
 * passes the {@link BytecodeAssertions} JVM verifier ({@code AGENTS.md} Part 2 §1).
 */
class ClassGenericSignatureRoundTripTest {

    private static final String OBJECT = "java/lang/Object";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built generic model, verify the bytes, read it back
    // ---------

    @Nested
    class EmitThenRead {

        // BYTECODE-GENERICS-2
        @Test
        void plainClassWithSingleTypeParameter_roundTripsTheParameter() throws Exception {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Box")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withTypeParameter(param("T"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            // <T> is <T:Ljava/lang/Object;> in bytecode; the implicit Object bound is dropped →
            // empty bounds.
            assertThat(result.getTypeParameterList()).containsExactly(param("T"));
        }

        // BYTECODE-GENERICS-2
        @Test
        void plainClassWithTwoTypeParameters_roundTripsBothInOrder() throws Exception {

            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Pair")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withTypeParameter(param("K"))
                            .withTypeParameter(param("V"))
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getTypeParameterList()).containsExactly(param("K"), param("V"));
        }

        // BYTECODE-GENERICS-2
        @Test
        void typeParameterWithClassBound_roundTripsTheBound() throws Exception {

            KekropTypeParameter bounded = param("T", type("java.lang.Number"));
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.NumberBox")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withTypeParameter(bounded)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getTypeParameterList()).containsExactly(bounded);
        }

        // BYTECODE-GENERICS-3
        @Test
        void selfReferentialTypeParameter_roundTripsWithNameOnlyUseSite() throws Exception {

            // <T extends Comparable<T>>: the use of T inside its own bound is a name-only type
            // variable
            // (BYTECODE-GENERICS-4, rule 2). Two-phase resolution (rule 1) is what lets T resolve
            // inside its
            // own bound. The declaration carries the bound; the use carries only the name.
            KekropTypeParameter selfBounded =
                    param("T", complex("java.lang.Comparable", arg(typeVar("T"))));
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Node")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withTypeParameter(selfBounded)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getTypeParameterList()).containsExactly(selfBounded);
        }

        // BYTECODE-GENERICS-1
        @Test
        void genericSuperclass_roundTripsItsTypeArgument() throws Exception {

            KekropComplexType arrayListOfString =
                    complex("java.util.ArrayList", arg(type("java.lang.String")));
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.StringList")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withSuperClass(arrayListOfString)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            // Without the signature layer the superclass round-trips erased (ArrayList, no args);
            // the
            // oracle (KekropComplexType.equals compares argumentList) requires the argument to
            // survive.
            assertThat(result.getSuperClassType()).isEqualTo(arrayListOfString);
        }

        // BYTECODE-GENERICS-2
        @Test
        void genericInterface_roundTripsItsTypeArgument() throws Exception {

            KekropComplexType supplierOfT =
                    complex("java.util.function.Supplier", arg(typeVar("T")));
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.Holder")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withTypeParameter(param("T"))
                            .withInterface(supplierOfT)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getTypeParameterList()).containsExactly(param("T"));
            assertThat(result.getInterfaceList()).containsExactly(supplierOfT);
        }

        // BYTECODE-GENERICS-2
        @Test
        void wildcardExtendsInSupertype_roundTrips() throws Exception {

            // ArrayList<? extends Number> as a supertype argument exercises the EXTENDS wildcard
            // path.
            KekropComplexType arrayListOfWild =
                    complex(
                            "java.util.ArrayList",
                            arg(wildcard(BoundType.EXTENDS, type("java.lang.Number"))));
            KekropPlainClass model =
                    new KekropPlainClassBuilder("com.example.WildUpper")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withSuperClass(arrayListOfWild)
                            .build();

            KekropPlainClass result = (KekropPlainClass) emitReadBack(model);

            assertThat(result.getSuperClassType()).isEqualTo(arrayListOfWild);
        }

        // BYTECODE-GENERICS-2
        @Test
        void interfaceWithTypeParameter_roundTripsTheParameter() throws Exception {

            KekropInterface model =
                    new KekropInterfaceBuilder("com.example.Repository")
                            .withAccessLevel(AccessLevel.PUBLIC)
                            .withTypeParameter(param("T"))
                            .build();

            KekropInterface result = (KekropInterface) emitReadBack(model);

            assertThat(result.getTypeParameterList()).containsExactly(param("T"));
        }

        /** Emits the model, asserts the bytes pass {@link BytecodeAssertions}, then reads them back. */
        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped signatures, verify the model and the re-emitted
    // bytes -

    @Nested
    class ReadThenEmit {

        @Test
        void classTypeParameter_fromRawSignature_isRead() {

            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/Box",
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;",
                            OBJECT);

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getTypeParameterList()).containsExactly(param("T"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void classBound_fromRawSignature_isRead() {

            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/NumberBox",
                            "<T:Ljava/lang/Number;>Ljava/lang/Object;",
                            OBJECT);

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getTypeParameterList())
                    .containsExactly(param("T", type("java.lang.Number")));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-GENERICS-3
        @Test
        void selfReferentialBound_fromRawSignature_isReadNameOnly() {

            // javac emits an interface bound with an empty class bound — the double colon `T::...`.
            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/Node",
                            "<T::Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;",
                            OBJECT);

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            // The use of T inside the bound is name-only (BYTECODE-GENERICS-4, rule 2); the
            // declaration carries it.
            assertThat(model.getTypeParameterList())
                    .containsExactly(
                            param("T", complex("java.lang.Comparable", arg(typeVar("T")))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void genericSuperclass_fromRawSignature_isRead() {

            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/StringList",
                            "Ljava/util/ArrayList<Ljava/lang/String;>;",
                            "java/util/ArrayList");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getSuperClassType())
                    .isEqualTo(complex("java.util.ArrayList", arg(type("java.lang.String"))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void genericInterface_fromRawSignature_isRead() {

            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/Holder",
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/util/function/Supplier<TT;>;",
                            OBJECT,
                            "java/util/function/Supplier");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getTypeParameterList()).containsExactly(param("T"));
            assertThat(model.getInterfaceList())
                    .containsExactly(complex("java.util.function.Supplier", arg(typeVar("T"))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void interfaceGenericSuperInterface_fromRawSignature_isRead() {

            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_INTERFACE | ClassFile.ACC_ABSTRACT,
                            "com/example/Sub",
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/lang/Comparable<TT;>;",
                            OBJECT,
                            "java/lang/Comparable");

            KekropInterface model = (KekropInterface) mapper.read(bytes);

            assertThat(model.getTypeParameterList()).containsExactly(param("T"));
            assertThat(model.getInterfaceList())
                    .containsExactly(complex("java.lang.Comparable", arg(typeVar("T"))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void wildcardExtends_fromRawSignature_isRead() {

            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/WildUpper",
                            "Ljava/util/ArrayList<+Ljava/lang/Number;>;",
                            "java/util/ArrayList");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getSuperClassType())
                    .isEqualTo(
                            complex(
                                    "java.util.ArrayList",
                                    arg(wildcard(BoundType.EXTENDS, type("java.lang.Number")))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void wildcardSuper_fromRawSignature_isRead() {

            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/WildLower",
                            "Ljava/util/ArrayList<-Ljava/lang/Number;>;",
                            "java/util/ArrayList");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getSuperClassType())
                    .isEqualTo(
                            complex(
                                    "java.util.ArrayList",
                                    arg(wildcard(BoundType.SUPER, type("java.lang.Number")))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void wildcardUnbounded_fromRawSignature_isRead() {

            byte[] bytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/WildAny",
                            "Ljava/util/ArrayList<*>;",
                            "java/util/ArrayList");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            assertThat(model.getSuperClassType())
                    .isEqualTo(
                            complex(
                                    "java.util.ArrayList",
                                    arg(wildcard(BoundType.UNBOUNDED, null))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsTwoGenericClassesIndependently() {

            byte[] boxBytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/Box",
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;",
                            OBJECT);
            byte[] pairBytes =
                    rawGenericClass(
                            ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER,
                            "com/example/Pair",
                            "<K:Ljava/lang/Object;V:Ljava/lang/Object;>Ljava/lang/Object;",
                            OBJECT);

            KekropPlainClass box = (KekropPlainClass) mapper.read(boxBytes);
            KekropPlainClass pair = (KekropPlainClass) mapper.read(pairBytes);

            // No bleed-through: each class carries only its own formal type parameters.
            assertThat(box.getTypeParameterList()).containsExactly(param("T"));
            assertThat(pair.getTypeParameterList()).containsExactly(param("K"), param("V"));
        }
    }

    // === fixtures: model builders
    // =====================================================================

    private static KekropComplexType type(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropComplexType complex(String qName, KekropTypeArgument... args) {
        return new KekropComplexTypeBuilder()
                .withQName(qName)
                .withArgumentList(KekropTypeArgumentList.of(args))
                .build();
    }

    private static KekropTypeArgument arg(KekropType type) {
        return new KekropTypeArgumentBuilder(type).build();
    }

    /** A type-parameter declaration with the given name and (optional) bounds. */
    private static KekropTypeParameter param(String name, KekropType... bounds) {
        KekropTypeParameterBuilder builder = new KekropTypeParameterBuilder(name);
        for (KekropType bound : bounds) {
            builder.withBound(arg(bound));
        }
        return builder.build();
    }

    /** A use of a type variable, carrying a NAME-ONLY parameter per BYTECODE-GENERICS-4 rule 2. */
    private static KekropTypeVariable typeVar(String name) {
        return new KekropTypeVariableBuilder().withParameter(param(name)).build();
    }

    private static KekropWildcardType wildcard(BoundType boundType, KekropType bound) {
        KekropWildcardTypeBuilder builder =
                new KekropWildcardTypeBuilder().withBoundType(boundType);
        if (bound != null) {
            builder.withBound(arg(bound));
        }
        return builder.build();
    }

    // === fixtures: raw, javac-shaped bytecode (independent of our own emitter)
    // ========================

    /** A header-only class carrying a {@code Signature} attribute, built with the raw Class-File API. */
    private static byte[] rawGenericClass(
            int access,
            String internalName,
            String signature,
            String superName,
            String... interfaces) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(access);
                            clb.withSuperclass(ClassDesc.ofInternalName(superName));
                            List<ClassDesc> implemented = new ArrayList<>();
                            for (String name : interfaces) {
                                implemented.add(ClassDesc.ofInternalName(name));
                            }
                            clb.withInterfaceSymbols(implemented);
                            clb.with(
                                    SignatureAttribute.of(clb.constantPool().utf8Entry(signature)));
                        });
    }

    // === helpers
    // ======================================================================================
}
