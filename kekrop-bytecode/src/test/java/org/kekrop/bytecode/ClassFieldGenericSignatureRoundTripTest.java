package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.array.KekropArrayType;
import org.kekrop.model.ast.type.array.KekropArrayTypeBuilder;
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
 * Specification (BYTECODE-GENERICS-1) for the <em>generic field-type</em> round-trip through the
 * {@link BytecodeMapper} facade: a field's generic type — carried by the field's {@code Signature}
 * attribute, not its (erased) descriptor — survives {@code read(write(model))}, and the same field in
 * raw bytecode is read and re-emitted valid. Scope is exactly the second slice of
 * BYTECODE-GENERICS-1 (the 6.1 signature pair applied to a field type) and nothing else.
 * <p>
 * <strong>Why this slice reuses 6.1.</strong> A field's generic type is a single {@code FieldTypeSignature}
 * (e.g. {@code Ljava/util/List<Ljava/lang/String;>;}); its descriptor is the erased {@code Ljava/util/List;}.
 * So the rich {@code KekropType} ({@code argumentList} / {@code KekropTypeVariable} /
 * {@code KekropWildcardType}) must be rebuilt from the signature with the same machinery 6.1 built for the
 * class header — only the entry differs (a single type signature via {@code SignatureReader.acceptType},
 * not a whole class signature).
 * <p>
 * <strong>The load-bearing 6.2 wrinkle: a field type resolves type variables against the ENCLOSING class
 * scope.</strong> A field declares no type parameters of its own, yet {@code class Box<T> { T value; }}
 * gives the field {@code value} the signature {@code TT;}. The read side must therefore decode the field
 * signature <em>in the scope of the enclosing class's</em> formal type parameters (here {@code T}); a
 * type variable absent from that scope is malformed. The fixtures below that use a type-variable field
 * ({@link EmitThenRead#fieldTypedAsEnclosingClassTypeVariable_roundTrips},
 * {@link ReadThenEmit#fieldTypeVariable_fromRawBytecode_resolvesAgainstEnclosingClassScope}) declare the
 * host class with that {@code T} (the 6.1 carrier) and build the use-site variable from a name-only
 * parameter (BYTECODE-GENERICS-4, rule 2), consistent with the class-level case.
 * <p>
 * <strong>Type-variable descriptor erasure (write side).</strong> A field typed as a bare type variable
 * erases to its bound's erasure — {@code java.lang.Object} for an unbounded {@code T}. Because a use-site
 * variable is name-only (no bounds, by BYTECODE-GENERICS-4 rule 2), the write direction erases such a field's descriptor
 * to {@code Ljava/lang/Object;} while the {@code TT;} signature carries the real type. These fixtures use
 * only <em>unbounded</em> {@code T}, for which {@code Object} is the exact erasure, so the bytecode stays
 * correct and the model round-trips.
 * <p>
 * <strong>The oracle is field-signature model equality.</strong> {@code KekropClassField} inherits
 * {@code KekropVariable.equals} (type + name + modifiers + annotations); the field <em>type</em> equality
 * is real for generics ({@code KekropComplexType.equals} compares {@code argumentList},
 * {@code KekropTypeVariable.equals} the referenced parameter, {@code KekropWildcardType.equals}
 * {@code boundType + bound}). Every emitted {@code byte[]} passes the {@link BytecodeAssertions} JVM verifier.
 * <p>
 * <strong>Fields are exercised on a {@link KekropPlainClass} only</strong> (the
 * {@code withField}-confirmed carrier, BYTECODE-FIELDS-1).
 */
class ClassFieldGenericSignatureRoundTripTest {

    private static final String HOST_QNAME = "com.example.Host";
    private static final String HOST_INTERNAL_NAME = "com/example/Host";
    private static final String STRING = "java.lang.String";

    private final BytecodeMapper mapper = new BytecodeMapper();

    // --- read(write(model)): emit a hand-built generic field, verify the bytes, read it back
    // ---------

    @Nested
    class EmitThenRead {

        @Test
        void genericTypedField_roundTripsItsTypeArgument() throws Exception {

            KekropType listOfString = complex("java.util.List", arg(type(STRING)));
            KekropClassField items = field("items", listOfString);
            KekropPlainClass model = host(items);

            KekropClassField result = readField(emitReadBack(model), "items");

            // Without the field-signature layer the type round-trips erased (List, no args); the
            // oracle
            // (KekropComplexType.equals compares argumentList) requires the argument to survive.
            assertThat(result).isEqualTo(items);
            assertThat(result.getType()).isEqualTo(listOfString);
        }

        @Test
        void fieldWithTwoTypeArguments_roundTrips() throws Exception {

            KekropType mapOfStringInteger =
                    complex("java.util.Map", arg(type(STRING)), arg(type("java.lang.Integer")));
            KekropClassField map = field("map", mapOfStringInteger);
            KekropPlainClass model = host(map);

            KekropClassField result = readField(emitReadBack(model), "map");

            assertThat(result.getType()).isEqualTo(mapOfStringInteger);
        }

        // BYTECODE-GENERICS-6
        @Test
        void fieldTypedAsEnclosingClassTypeVariable_roundTrips() throws Exception {

            // class Box<T> { T value; } — the field's type is the enclosing class's type variable.
            // The
            // host must declare T (the 6.1 carrier); the field signature is TT;, descriptor erases
            // to Object.
            KekropClassField value = field("value", typeVar("T"));
            KekropPlainClass model = genericHost(param("T"), value);

            KekropClassField result = readField(emitReadBack(model), "value");

            assertThat(result).isEqualTo(value);
            assertThat(result.getType()).isEqualTo(typeVar("T"));
        }

        // BYTECODE-GENERICS-6
        @Test
        void fieldParameterizedByEnclosingTypeVariable_roundTrips() throws Exception {

            // class Box<T> { List<T> items; } — the type argument is the enclosing class's type
            // variable.
            KekropType listOfT = complex("java.util.List", arg(typeVar("T")));
            KekropClassField items = field("items", listOfT);
            KekropPlainClass model = genericHost(param("T"), items);

            KekropClassField result = readField(emitReadBack(model), "items");

            assertThat(result.getType()).isEqualTo(listOfT);
        }

        @Test
        void wildcardExtendsFieldType_roundTrips() throws Exception {

            KekropType listOfWild =
                    complex(
                            "java.util.List",
                            arg(wildcard(BoundType.EXTENDS, type("java.lang.Number"))));
            KekropClassField nums = field("nums", listOfWild);
            KekropPlainClass model = host(nums);

            KekropClassField result = readField(emitReadBack(model), "nums");

            assertThat(result.getType()).isEqualTo(listOfWild);
        }

        @Test
        void nestedGenericFieldType_roundTrips() throws Exception {

            KekropType mapOfStringListOfInteger =
                    complex(
                            "java.util.Map",
                            arg(type(STRING)),
                            arg(complex("java.util.List", arg(type("java.lang.Integer")))));
            KekropClassField index = field("index", mapOfStringListOfInteger);
            KekropPlainClass model = host(index);

            KekropClassField result = readField(emitReadBack(model), "index");

            assertThat(result.getType()).isEqualTo(mapOfStringListOfInteger);
        }

        @Test
        void arrayOfGenericFieldType_roundTrips() throws Exception {

            // List<String>[] — a generic array; the field signature is
            // [Ljava/util/List<Ljava/lang/String;>;.
            KekropType arrayOfListOfString = arrayOf(complex("java.util.List", arg(type(STRING))));
            KekropClassField arrays = field("arrays", arrayOfListOfString);
            KekropPlainClass model = host(arrays);

            KekropClassField result = readField(emitReadBack(model), "arrays");

            // CAVEAT: KekropArrayType.equals is name-only — it does NOT deep-compare its component,
            // so
            // List<String>[] and List[] compare equal (the array name erases the component's
            // generic
            // args). A plain isEqualTo on the array would be a vacuous oracle here, so drill into
            // the
            // component and compare it (KekropComplexType.equals does compare argumentList).
            assertThat(result.getType()).isInstanceOf(KekropArrayType.class);
            KekropType component = ((KekropArrayType) result.getType()).getType();
            assertThat(component).isEqualTo(complex("java.util.List", arg(type(STRING))));
        }

        private KekropClass<?> emitReadBack(KekropClass<?> model) {
            byte[] bytes = mapper.write(model);
            BytecodeAssertions.assertValid(bytes);
            return mapper.read(bytes);
        }
    }

    // --- write(read(bytes)): read javac-shaped field signatures, verify the model and re-emitted
    // bytes -

    @Nested
    class ReadThenEmit {

        @Test
        void genericFieldType_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawHostField(
                            null,
                            ClassFile.ACC_PRIVATE,
                            "items",
                            "Ljava/util/List;",
                            "Ljava/util/List<Ljava/lang/String;>;");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField items = model.getFieldMap().get("items");
            assertThat(items).isNotNull();
            assertThat(items.getType()).isEqualTo(complex("java.util.List", arg(type(STRING))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-GENERICS-6
        @Test
        void fieldTypeVariable_fromRawBytecode_resolvesAgainstEnclosingClassScope() {

            // class Box<T> { T value; } — the field signature TT; is resolved against the class's
            // scope.
            byte[] bytes =
                    rawHostField(
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;",
                            ClassFile.ACC_PRIVATE,
                            "value",
                            "Ljava/lang/Object;",
                            "TT;");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField value = model.getFieldMap().get("value");
            assertThat(value).isNotNull();
            assertThat(value.getType()).isEqualTo(typeVar("T"));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        // BYTECODE-GENERICS-3
        @Test
        void fieldTypeVariableAbsentFromTheClassScope_fromRawBytecode_isMalformedAndFailsFast() {

            // class Box<T> { U value; } — U is declared nowhere in the scope, so the signature is
            // malformed.
            byte[] bytes =
                    rawHostField(
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;",
                            ClassFile.ACC_PRIVATE,
                            "value",
                            "Ljava/lang/Object;",
                            "TU;");

            assertThatThrownBy(() -> mapper.read(bytes)).isInstanceOf(BytecodeException.class);
        }

        @Test
        void fieldParameterizedByTypeVariable_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawHostField(
                            "<T:Ljava/lang/Object;>Ljava/lang/Object;",
                            ClassFile.ACC_PRIVATE,
                            "items",
                            "Ljava/util/List;",
                            "Ljava/util/List<TT;>;");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField items = model.getFieldMap().get("items");
            assertThat(items).isNotNull();
            assertThat(items.getType()).isEqualTo(complex("java.util.List", arg(typeVar("T"))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void wildcardSuperFieldType_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawHostField(
                            null,
                            ClassFile.ACC_PRIVATE,
                            "sink",
                            "Ljava/util/List;",
                            "Ljava/util/List<-Ljava/lang/Integer;>;");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField sink = model.getFieldMap().get("sink");
            assertThat(sink).isNotNull();
            assertThat(sink.getType())
                    .isEqualTo(
                            complex(
                                    "java.util.List",
                                    arg(wildcard(BoundType.SUPER, type("java.lang.Integer")))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }

        @Test
        void nestedGenericFieldType_fromRawBytecode_isRead() {

            byte[] bytes =
                    rawHostField(
                            null,
                            ClassFile.ACC_PRIVATE,
                            "index",
                            "Ljava/util/Map;",
                            "Ljava/util/Map<Ljava/lang/String;Ljava/util/List<Ljava/lang/Integer;>;>;");

            KekropPlainClass model = (KekropPlainClass) mapper.read(bytes);

            KekropClassField index = model.getFieldMap().get("index");
            assertThat(index).isNotNull();
            assertThat(index.getType())
                    .isEqualTo(
                            complex(
                                    "java.util.Map",
                                    arg(type(STRING)),
                                    arg(
                                            complex(
                                                    "java.util.List",
                                                    arg(type("java.lang.Integer"))))));
            BytecodeAssertions.assertValid(mapper.write(model));
        }
    }

    // --- the translator holds no state between calls (cross-cutting contract)
    // ------------------------

    @Nested
    class Statelessness {

        @Test
        void sameInstance_readsTwoClassesWithDifferentGenericFieldsIndependently() {

            byte[] firstBytes =
                    rawNamedHostField(
                            "com/example/First",
                            ClassFile.ACC_PRIVATE,
                            "alpha",
                            "Ljava/util/List;",
                            "Ljava/util/List<Ljava/lang/String;>;");
            byte[] secondBytes =
                    rawNamedHostField(
                            "com/example/Second",
                            ClassFile.ACC_PRIVATE,
                            "beta",
                            "Ljava/util/Set;",
                            "Ljava/util/Set<Ljava/lang/Integer;>;");

            KekropPlainClass first = (KekropPlainClass) mapper.read(firstBytes);
            KekropPlainClass second = (KekropPlainClass) mapper.read(secondBytes);

            // No bleed-through: each class carries only its own single generic field.
            KekropClassField alpha = first.getFieldMap().get("alpha");
            assertThat(alpha).isNotNull();
            assertThat(alpha.getType()).isEqualTo(complex("java.util.List", arg(type(STRING))));
            assertThat(first.getFieldMap().get("beta")).isNull();
            KekropClassField beta = second.getFieldMap().get("beta");
            assertThat(beta).isNotNull();
            assertThat(beta.getType())
                    .isEqualTo(complex("java.util.Set", arg(type("java.lang.Integer"))));
            assertThat(second.getFieldMap().get("alpha")).isNull();
        }
    }

    // === fixtures: model builders
    // =====================================================================

    private static KekropClassField field(String name, KekropType type) throws Exception {
        return new KekropClassFieldBuilder(name, type).withAccessLevel(AccessLevel.PRIVATE).build();
    }

    private static KekropPlainClass host(KekropClassField... fields) throws Exception {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(HOST_QNAME).withAccessLevel(AccessLevel.PUBLIC);
        for (KekropClassField field : fields) {
            builder.withField(field);
        }
        return builder.build();
    }

    private static KekropPlainClass genericHost(
            KekropTypeParameter typeParameter, KekropClassField... fields) throws Exception {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder(HOST_QNAME)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withTypeParameter(typeParameter);
        for (KekropClassField field : fields) {
            builder.withField(field);
        }
        return builder.build();
    }

    private static KekropClassField readField(KekropClass<?> clazz, String name) {
        return ((KekropPlainClass) clazz).getFieldMap().get(name);
    }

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

    private static KekropTypeParameter param(String name) {
        return new KekropTypeParameterBuilder(name).build();
    }

    /** A use of a type variable, carrying a NAME-ONLY parameter per BYTECODE-GENERICS-4 rule 2. */
    private static KekropTypeVariable typeVar(String name) {
        return new KekropTypeVariableBuilder().withParameter(param(name)).build();
    }

    private static KekropWildcardType wildcard(BoundType boundType, KekropType bound) {
        return new KekropWildcardTypeBuilder()
                .withBoundType(boundType)
                .withBound(arg(bound))
                .build();
    }

    private static KekropType arrayOf(KekropType element) {
        return new KekropArrayTypeBuilder().withType(element).build();
    }

    // === fixtures: raw, javac-shaped bytecode (independent of our own emitter)
    // ========================

    /** A host class (optionally generic) declaring one field with the given descriptor + signature. */
    private static byte[] rawHostField(
            String classSignature,
            int access,
            String fieldName,
            String descriptor,
            String fieldSignature) {
        return rawNamedHostField(
                HOST_INTERNAL_NAME, classSignature, access, fieldName, descriptor, fieldSignature);
    }

    /** A non-generic host class declaring one field with the given descriptor + signature. */
    private static byte[] rawNamedHostField(
            String internalName,
            int access,
            String fieldName,
            String descriptor,
            String fieldSignature) {
        return rawNamedHostField(internalName, null, access, fieldName, descriptor, fieldSignature);
    }

    private static byte[] rawNamedHostField(
            String internalName,
            String classSignature,
            int access,
            String fieldName,
            String descriptor,
            String fieldSignature) {
        return ClassFile.of()
                .build(
                        ClassDesc.ofInternalName(internalName),
                        clb -> {
                            clb.withVersion(ClassFile.JAVA_21_VERSION, 0);
                            clb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_SUPER);
                            clb.withSuperclass(ConstantDescs.CD_Object);
                            if (classSignature != null) {
                                clb.with(
                                        SignatureAttribute.of(
                                                clb.constantPool().utf8Entry(classSignature)));
                            }
                            clb.withField(
                                    fieldName,
                                    ClassDesc.ofDescriptor(descriptor),
                                    fb -> {
                                        fb.withFlags(access);
                                        if (fieldSignature != null) {
                                            fb.with(
                                                    SignatureAttribute.of(
                                                            fb.constantPool()
                                                                    .utf8Entry(fieldSignature)));
                                        }
                                    });
                        });
    }

    // === helpers
    // ======================================================================================
}
