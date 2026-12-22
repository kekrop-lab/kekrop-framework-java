package org.kekrop.bytecode.read;

import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.RecordAttribute;
import java.lang.classfile.attribute.RecordComponentInfo;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.modifier.AccessContext;
import org.kekrop.bytecode.modifier.ModifierMapper;
import org.kekrop.bytecode.read.SignatureModelReader.ClassSignature;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.KekropClassBuilder;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClassBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnumBuilder;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstantBuilder;
import org.kekrop.model.ast.class_.interface_.KekropInterfaceBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.class_.record.KekropRecordBuilder;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.char_.CharLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.double_.DoubleLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.float_.FloatLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameterBuilder;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponentBuilder;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethod;
import org.kekrop.model.ast.method.annotationmethod.KekropAnnotationMethodBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;

/**
 * Top of the read side: walks a parsed Class-File API {@link ClassModel} (header, fields, methods, record
 * components and the class-level attributes) and accumulates a class model, then exposes the built
 * {@link KekropClass} via {@link #getResult()}.
 * <p>
 * <strong>Traversal.</strong> The constructor reads the header — the class kind (chosen from the access
 * flags), qualified name, superclass, interfaces and modifiers — the generic {@code Signature} attribute,
 * the class annotations, the {@code PermittedSubclasses}, {@code NestHost} and {@code InnerClasses}
 * attributes, and then every {@code FieldModel}, {@code MethodModel} and record component, each through its
 * own per-entity reader. The model itself is built lazily in {@link #getResult()}, once the whole class
 * has been read, because several parts need the class scope. See
 * the header contract in BYTECODE-HEADER-1 to BYTECODE-HEADER-7 and BYTECODE-MODIFIERS-5.
 * <p>
 * <strong>Not part of the published API</strong> — driven by {@link org.kekrop.bytecode.BytecodeMapper}.
 */
public final class ClassModelVisitor {

    /** The implicit superclass for plain classes; the model carries {@code null} for it (BYTECODE-HEADER-1). */
    private static final String OBJECT_INTERNAL_NAME = "java/lang/Object";

    private final int access;
    @NotNull private final String name;
    @Nullable private final String superName;
    @Nullable private final String signature;
    private final List<String> interfaces;

    /** Whether the class carries a {@code Record} attribute, the only marker of a record. */
    private final boolean record;

    /**
     * Class-level annotations. They are applied to the subtype's builder in {@link #build()} because the
     * model is built lazily in {@link #getResult()}, once the whole class has been read.
     */
    @NotNull private final List<AnnotationModelVisitor> annotations;

    /**
     * Fields, in classfile declaration order. Each reader wraps a builder already primed
     * with the field signature and collects that field's annotations; they are materialized in
     * {@link #build()} (BYTECODE-FIELDS-1), the same lazy deferral the class annotations use. A plain class
     * carries every one of them; a record splits them at build time between a component's
     * implicit backing field (already represented via {@link #recordComponents}, so it is dropped here)
     * and a genuinely extra {@code static} field (JLS §8.10.3); for every other kind the list
     * stays unused.
     */
    @NotNull private final List<FieldModelVisitor> fields = new ArrayList<>();

    /**
     * Record components of the {@code Record} attribute. Each reader
     * wraps a builder already primed with the component's signature and collects its annotations; they
     * are materialized in {@link #buildRecord}, the same lazy deferral {@link #fields} uses. Only a
     * {@code KekropRecord} carrier consumes them; for other kinds the list stays empty (a
     * non-record class has no {@code Record} attribute).
     */
    @NotNull private final List<RecordComponentModelVisitor> recordComponents = new ArrayList<>();

    /**
     * Methods, in classfile declaration order. Each reader wraps a builder already primed
     * with the method signature and collects that method's own and parameter annotations; they are
     * materialized in {@link #build()} (BYTECODE-METHODS-1), once a stand-in owner is available. Only the
     * carriers — {@code KekropInterface} and an abstract {@code KekropPlainClass} — consume them;
     * for other kinds the list stays unused.
     */
    @NotNull private final List<MethodModelVisitor> methods = new ArrayList<>();

    /**
     * Annotation-element methods of an annotation type. Each
     * reader wraps a builder already primed with the element signature and collects the element's own
     * annotations and its default value; they are materialized in {@link #build()} (BYTECODE-METHODS-4), once a
     * stand-in owner is available. Only the {@code KekropAnnotationClass} carrier consumes them; for other
     * kinds the list stays empty.
     */
    @NotNull private final List<AnnotationMethodModelVisitor> annotationMethods = new ArrayList<>();

    /**
     * Constructors ({@code <init>}) read with an opaque body, captured from the method's
     * header alone — a concrete constructor's body is carried verbatim by the
     * translator on write, so its body is not read into the model. Its annotations are read through
     * {@link AnnotationModelVisitor#readAll} and attached to the {@link KekropConstructor}. Materialized as {@link KekropConstructor}s with a single {@code UnparsedStatement} body in
     * {@link #buildPlain}. Only a plain class is the carrier.
     */
    @NotNull private final List<PendingOpaqueConstructor> opaqueConstructors = new ArrayList<>();

    /**
     * Whether the class declares a static initializer ({@code <clinit>}) with an opaque body.
     * A {@code <clinit>} is parameterless, throws-free and implicitly static, so its only modeled content
     * is its presence; it is materialized as a {@link KekropStaticInitializer} with a single
     * {@code UnparsedStatement} body in {@link #buildPlain}.
     */
    private boolean hasOpaqueStaticInitializer;

    /**
     * Permitted-subclass internal names of the {@code PermittedSubclasses} attribute. They are
     * the sole bytecode source of the {@code SEALED} modifier (BYTECODE-SEALING-2): neither {@code SEALED} nor
     * {@code NON_SEALED} has an {@code access} bit, so a sealed type is marked only by the presence of the
     * {@code PermittedSubclasses} attribute. Applied — together with the derived {@code SEALED} modifier —
     * in the plain/interface build paths (the only kinds the model lets be sealed).
     */
    @NotNull private final List<String> permittedSubclasses = new ArrayList<>();

    /**
     * Internal names of this class's OWN declared nested classes (BYTECODE-NESTING-2), accumulated from
     * {@code InnerClasses} entries whose outer is this class. Referenced-only inner classes (whose outer
     * is some other class) are never members and never land here — the declared-only round-trip.
     * Materialized as shallow qName-only stubs in the build paths.
     */
    @NotNull private final List<String> nestedMemberInternalNames = new ArrayList<>();

    /**
     * Internal name of this class's declaring (enclosing) class, from the self {@code InnerClasses} entry
     * and only then from {@code NestHost} (BYTECODE-NESTING-3); {@code null} for a top-level class. Materialized as a
     * shallow qName-only stub.
     */
    @Nullable private String declaringClassInternalName;

    /**
     * Whether the class has its own {@code InnerClasses} entry, so is a member, local or anonymous class whose
     * signatures may name a variable of an enclosing declaration (BYTECODE-GENERICS-3).
     */
    private boolean enclosed;

    /**
     * Reads the header, the class-level attributes and every member of the parsed class. The model itself
     * is built later, in {@link #getResult()}.
     *
     * @param model the parsed class file
     */
    public ClassModelVisitor(@NotNull ClassModel model) {
        // The header plus the generic `Signature` attribute (decoded lazily in build()
        // for plain classes and interfaces; BYTECODE-GENERICS-1). Members are read by per-node
        // readers.
        this.access = model.flags().flagsMask();
        this.name = model.thisClass().asInternalName();
        this.superName = model.superclass().map(ClassEntry::asInternalName).orElse(null);
        this.signature = signatureOf(model);
        List<String> interfaceNames = new ArrayList<>();
        for (ClassEntry itf : model.interfaces()) {
            interfaceNames.add(itf.asInternalName());
        }
        this.interfaces = interfaceNames;
        // The presence of the Record attribute is what marks a record (BYTECODE-RECORDS-1): a
        // record has
        // no access-flag bit of its own.
        this.record = model.findAttribute(Attributes.record()).isPresent();
        // One reusable annotation reader per class annotation (BYTECODE-ANNOTATIONS-1). The built
        // node is
        // applied to the class builder in build().
        this.annotations = AnnotationModelVisitor.readAll(model);

        // (BYTECODE-SEALING-2): the permitted-subclass internal names. The presence of this
        // attribute is what derives the SEALED modifier; the names and the modifier are applied
        // together
        // in the plain/interface build paths, since the model couples them.
        model.findAttribute(Attributes.permittedSubclasses())
                .ifPresent(attribute -> {
                    for (ClassEntry permitted : attribute.permittedSubclasses()) {
                        permittedSubclasses.add(permitted.asInternalName());
                    }
                });
        // The nest host stands in for the declaring class until a self entry names one.
        model.findAttribute(Attributes.nestHost())
                .ifPresent(attribute ->
                        declaringClassInternalName = attribute.nestHost().asInternalName());
        model.findAttribute(Attributes.innerClasses())
                .ifPresent(attribute -> {
                    for (InnerClassInfo entry : attribute.classes()) {
                        readInnerClass(entry);
                    }
                });
        for (RecordComponentInfo component :
                model.findAttribute(Attributes.record())
                        .map(RecordAttribute::components)
                        .orElse(List.of())) {
            readRecordComponent(component);
        }
        for (FieldModel field : model.fields()) {
            readField(field);
        }
        for (MethodModel method : model.methods()) {
            readMethod(method);
        }
    }

    /** The class's or member's generic {@code Signature} attribute, or {@code null} when it has none. */
    @Nullable
    static String signatureOf(@NotNull AttributedElement element) {
        return element.findAttribute(Attributes.signature())
                .map(attribute -> attribute.signature().stringValue())
                .orElse(null);
    }

    private void readField(@NotNull FieldModel field) {
        // — field signature only (BYTECODE-FIELDS-1): name verbatim, type via TypeMapper, and
        // modifiers via the FIELD context (the overloaded 0x0040 bit decodes as VOLATILE here, not
        // the
        // method-level BRIDGE; BYTECODE-MODIFIERS-2). The generic `Signature` attribute is decoded
        // later in
        // build(); the ConstantValue (BYTECODE-FIELDS-2) is decoded here into the field's initial
        // value.
        // The builder is primed here with the decoded signature; the reader only accumulates the
        // field
        // annotations, and the field is materialized in build() (the same lazy deferral as
        // annotations).
        int fieldAccess = field.flags().flagsMask();
        String descriptor = field.fieldType().stringValue();
        ReadOnlyKekropModifierList modifiers =
                ModifierMapper.fromAccessFlags(fieldAccess, AccessContext.FIELD);
        KekropClassFieldBuilder fieldBuilder =
                new KekropClassFieldBuilder(field.fieldName().stringValue())
                        .withType(TypeMapper.fromDescriptor(descriptor))
                        .withAccessLevel(modifiers.getAccessLevel())
                        .withModifiers(modifiers);
        // BYTECODE-FIELDS-2: a static-final field's ConstantValue is an Integer for every
        // int-shaped kind
        // (Z/B/C/S/I), else a Long/Float/Double/String. Decode it against the field descriptor into
        // the
        // matching literal and prime the initial value. A field with no ConstantValue keeps the
        // builder's
        // NullExpression default: a general initializer lives in an opaque <init>/<clinit> body
        // (BYTECODE-OPACITY-1) and is never recovered here.
        field.findAttribute(Attributes.constantValue())
                .ifPresent(attribute ->
                        fieldBuilder.withInitialValue(
                                decodeConstantValue(
                                        descriptor, attribute.constant().constantValue())));
        // (BYTECODE-GENERICS-1): the generic `Signature` is decoded later, in build(), once the
        // class scope is
        // known; here the builder is primed with the erased descriptor type as the fallback.
        // The raw access bitset rides along too — buildEnum reads ACC_ENUM/ACC_SYNTHETIC
        // straight off it (ModifierMapper drops both), while every other carrier ignores it.
        fields.add(new FieldModelVisitor(fieldBuilder, signatureOf(field), fieldAccess, field));
    }

    /**
     * Decodes a field {@code ConstantValue} (BYTECODE-FIELDS-2) into the matching literal expression. Every
     * int-shaped constant ({@code Z B C S I}) is stored as an {@link Integer}, so the field
     * descriptor — not the runtime type of {@code value} — disambiguates them: {@code Z} to a
     * {@link org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpression} (0/1 ⇒ false/true),
     * {@code C} to a {@link org.kekrop.model.ast.expression.literal.char_.CharLiteralExpression}, and
     * {@code B}/{@code S}/{@code I} to an {@link IntLiteralExpression} (there is no Byte/Short literal —
     * the byte-/short-ness is carried by the field type). The remaining kinds map directly:
     * {@code Long}/{@code Float}/{@code Double}/{@code String}.
     *
     * @param descriptor the field descriptor (its first character selects the int-shaped decode)
     * @param value      the non-null ConstantValue object
     * @return the literal expression the constant decodes to
     */
    @NotNull
    private static KekropExpression decodeConstantValue(
            @NotNull String descriptor, @NotNull Object value) {
        return switch (descriptor.charAt(0)) {
            case 'Z' ->
                    new BooleanLiteralExpressionBuilder().withValue((Integer) value != 0).build();
            case 'C' ->
                    new CharLiteralExpressionBuilder()
                            .withValue((char) (int) (Integer) value)
                            .build();
            case 'B', 'S', 'I' ->
                    new IntLiteralExpressionBuilder().withValue((Integer) value).build();
            case 'J' -> new LongLiteralExpressionBuilder().withValue((Long) value).build();
            case 'F' -> new FloatLiteralExpressionBuilder().withValue((Float) value).build();
            case 'D' -> new DoubleLiteralExpressionBuilder().withValue((Double) value).build();
            // JVMS §4.7.2 permits only the primitives above and String; String is the sole
            // reference-typed case (descriptor Ljava/lang/String;).
            default -> new StringLiteralExpressionBuilder().withValue((String) value).build();
        };
    }

    private void readMethod(@NotNull MethodModel method) {
        int methodAccess = method.flags().flagsMask();
        // A compiler-generated bridge method is skipped outright, before it ever
        // reaches a builder — the model has no home for ACC_BRIDGE (BYTECODE-MODIFIERS-7), and a
        // bridge/its
        // erasure-bridged counterpart collide in KekropClassBuilder#withMethod's duplicate check,
        // which
        // compares name and parameter list only (KekropPlainMethod#equals ignores the return type).
        // ACC_SYNTHETIC is deliberately NOT the test here: every real bridge carries it too, but so
        // do
        // lambda-desugared methods, private-access accessors and enum helpers — real callable
        // members
        // that must survive. A skipped bridge is re-emitted verbatim from the
        // original class bytes on write (ClassEmitter#collectBridgeSources); a newly generated
        // class has
        // no source bytes and no bridges, so nothing is lost there.
        if ((methodAccess & ClassFile.ACC_BRIDGE) != 0) {
            return;
        }
        // A method that is neither ABSTRACT nor NATIVE carries a Code attribute (JVMS §4.7.3) — a
        // concrete
        // body. (BYTECODE-OPACITY-1): such a body is opaque (read + verbatim write-back, no
        // decompiler).
        if ((methodAccess & (ClassFile.ACC_ABSTRACT | ClassFile.ACC_NATIVE)) != 0) {
            readBodylessMethod(method, methodAccess);
            return;
        }
        // carrier is the plain class and the record. A concrete member of an
        // interface (default/static), enum or annotation stays out of scope and is skipped.
        if (isSet(ClassFile.ACC_ANNOTATION)
                || isSet(ClassFile.ACC_INTERFACE)
                || isSet(ClassFile.ACC_ENUM)) {
            return;
        }
        readConcreteMember(method, methodAccess);
    }

    /** The erased parameter types of a method, by position, decoded from its descriptor. */
    @NotNull
    private static List<KekropType> parameterTypes(@NotNull MethodTypeDesc descriptor) {
        List<KekropType> parameterTypes = new ArrayList<>();
        for (var parameter : descriptor.parameterList()) {
            parameterTypes.add(TypeMapper.fromDescriptor(parameter.descriptorString()));
        }
        return parameterTypes;
    }

    /** The {@code Exceptions} attribute of a method as internal names, empty when it declares none. */
    @NotNull
    private static List<String> exceptionNames(@NotNull MethodModel method) {
        List<String> names = new ArrayList<>();
        method.findAttribute(Attributes.exceptions())
                .map(ExceptionsAttribute::exceptions)
                .ifPresent(exceptions -> {
                    for (ClassEntry exception : exceptions) {
                        names.add(exception.asInternalName());
                    }
                });
        return names;
    }

    /**
     * Reads a concrete (Code-bearing) member of a plain class or a record as an opaque body
     * A regular method (an explicit one, or a compiler-generated accessor — the latter is not
     * {@code ACC_SYNTHETIC} and carries no marker distinguishing it, so it is read exactly like any other
     * method), a constructor ({@code <init>}, always present on a record) or the static initializer
     * ({@code <clinit>}). The body is never decoded — it is carried verbatim by the translator on write
     * (BYTECODE-OPACITY-5); the model only marks the member opaque with a single {@code UnparsedStatement}. A regular
     * method reuses the BYTECODE-METHODS-3 plain-method
     * machinery (so its own and parameter annotations are still read for model faithfulness); a constructor
     * is captured from the method header plus its own annotations (read through the same
     * {@link AnnotationModelVisitor#readAll} path a method uses) and its parameter annotations; the static
     * initializer from the header alone.
     */
    private void readConcreteMember(@NotNull MethodModel method, int methodAccess) {
        String methodName = method.methodName().stringValue();
        MethodTypeDesc descriptor = method.methodTypeSymbol();
        ReadOnlyKekropModifierList modifiers =
                ModifierMapper.fromAccessFlags(methodAccess, AccessContext.METHOD);
        List<KekropType> parameterTypes = parameterTypes(descriptor);
        List<String> exceptions = exceptionNames(method);
        if (methodName.equals("<clinit>")) {
            hasOpaqueStaticInitializer = true;
            return;
        }
        if (methodName.equals("<init>")) {
            List<KekropComplexType> throwsTypes = new ArrayList<>();
            for (String exception : exceptions) {
                throwsTypes.add(TypeMapper.fromInternalName(exception));
            }
            opaqueConstructors.add(
                    new PendingOpaqueConstructor(
                            modifiers,
                            parameterTypes,
                            throwsTypes,
                            signatureOf(method),
                            AnnotationModelVisitor.readAll(method),
                            AnnotationModelVisitor.readConstructorParameterAnnotations(
                                    method, parameterTypes.size())));
            return;
        }
        // The Class-File API parses a Code attribute lazily, so a malformed body would go unnoticed
        // here.
        // A regular method's body has always been decoded (and rejected when malformed) by the
        // read, so keep
        // that fail-fast behaviour: force the decode, discard the result (the body stays opaque).
        method.code().ifPresent(CodeModel::elementList);
        KekropType returnType =
                TypeMapper.fromDescriptor(descriptor.returnType().descriptorString());
        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder(methodName)
                        .withReturnType(returnType)
                        .withAccessLevel(modifiers.getAccessLevel())
                        .withModifiers(modifiers);
        for (String exception : exceptions) {
            methodBuilder.withThrowable(TypeMapper.fromInternalName(exception));
        }
        // opaque = true: getResult() adds the UnparsedStatement body. Generic signature, parameter
        // and
        // method annotations are handled exactly as for an abstract method (BYTECODE-METHODS-3 /
        // BYTECODE-GENERICS-7).
        methods.add(
                new MethodModelVisitor(
                        methodBuilder, parameterTypes, signatureOf(method), true, method));
    }

    /**
     * Reads a body-less method — {@code ABSTRACT} or {@code NATIVE}, carrying no {@code Code} (BYTECODE-METHODS-3 /
     * BYTECODE-METHODS-4). An annotation type's members map to {@link KekropAnnotationMethod}; every other
     * carrier (interface, abstract plain class) maps to {@link KekropPlainMethod}.
     */
    private void readBodylessMethod(@NotNull MethodModel method, int methodAccess) {
        String methodName = method.methodName().stringValue();
        MethodTypeDesc descriptor = method.methodTypeSymbol();
        String methodSignature = signatureOf(method);
        // Modifiers under the METHOD context — the overloaded 0x0040/0x0080 bits decode as
        // BRIDGE/VARARGS
        // drops here, not the field-level VOLATILE/TRANSIENT (BYTECODE-MODIFIERS-2). The generic
        // `Signature`
        // is decoded later, in build(), once the class scope is known; the builder is
        // primed with the erased descriptor types as the fallback.
        ReadOnlyKekropModifierList modifiers =
                ModifierMapper.fromAccessFlags(methodAccess, AccessContext.METHOD);
        KekropType returnType =
                TypeMapper.fromDescriptor(descriptor.returnType().descriptorString());

        // An annotation type's members are KekropAnnotationMethod — parameterless, throws-free,
        // with an optional default value (BYTECODE-METHODS-4). A plain/interface abstract method
        // stays the
        // BYTECODE-METHODS-3 KekropPlainMethod path below.
        if (isSet(ClassFile.ACC_ANNOTATION)) {
            // (BYTECODE-GENERICS-1): an annotation element's only generic shape is a Class<...>
            // return
            // (with a wildcard bound) or an array thereof, carried in the method Signature
            // attribute. Its
            // scope is EMPTY — an annotation type cannot be generic (JLS §9.6) and an element
            // declares no type
            // parameters — so the signature holds no type variables and is resolved straight here,
            // with
            // no deferred class scope (unlike the field/method slices
            // BYTECODE-GENERICS-6/BYTECODE-GENERICS-7). A method's
            // Signature
            // attribute is a MethodTypeSignature ('()Result'), so its return type is taken from the
            // shared
            // method-signature reader; when there is no Signature the erased descriptor type
            // already suffices.
            KekropType elementReturnType = returnType;
            if (methodSignature != null) {
                elementReturnType =
                        SignatureModelReader.readMethodSignature(methodSignature, List.of())
                                .returnType();
            }
            KekropAnnotationMethodBuilder elementBuilder =
                    new KekropAnnotationMethodBuilder()
                            .withName(methodName)
                            .withReturnType(elementReturnType)
                            .withAccessLevel(modifiers.getAccessLevel())
                            .withModifiers(modifiers);
            annotationMethods.add(new AnnotationMethodModelVisitor(elementBuilder, method));
            return;
        }

        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder(methodName)
                        .withReturnType(returnType)
                        .withAccessLevel(modifiers.getAccessLevel())
                        .withModifiers(modifiers);
        // throws → the Exceptions attribute (BYTECODE-METHODS-1).
        for (String exception : exceptionNames(method)) {
            methodBuilder.withThrowable(TypeMapper.fromInternalName(exception));
        }
        // Parameter types come straight from the descriptor (BYTECODE-METHODS-1/BYTECODE-TYPES-1).
        // They are handed to the
        // reader rather than primed onto the builder because each parameter's annotations are
        // read alongside and a built KekropMethodParameter is immutable.
        // (BYTECODE-GENERICS-1): the generic `Signature` is carried for later decode in build().
        methods.add(
                new MethodModelVisitor(
                        methodBuilder, parameterTypes(descriptor), methodSignature, false, method));
    }

    private void readRecordComponent(@NotNull RecordComponentInfo component) {
        // (mapping's record node): a record component's declaration signature — name verbatim,
        // erased type via TypeMapper, plus its own declaration annotations (BYTECODE-ANNOTATIONS-1,
        // already collected
        // for AnnotationProbe the same way). The generic `Signature` is decoded later in
        // buildRecord,
        // once the enclosing record's own type-parameter scope is known (a record's own
        // formals are modeled, so this scope is not always empty) — the same lazy deferral
        // readField already uses for a field's own signature.
        KekropRecordComponentBuilder componentBuilder =
                new KekropRecordComponentBuilder(component.name().stringValue())
                        .withType(TypeMapper.fromDescriptor(component.descriptor().stringValue()));
        recordComponents.add(
                new RecordComponentModelVisitor(
                        componentBuilder, signatureOf(component), component));
    }

    private void readInnerClass(@NotNull InnerClassInfo entry) {
        // (BYTECODE-NESTING-2): classify the InnerClasses entry relative to THIS class.
        String innerName = entry.innerClass().asInternalName();
        String outerName = entry.outerClass().map(ClassEntry::asInternalName).orElse(null);
        if (innerName.equals(name)) {
            enclosed = true;
            // The self entry names the direct declaring class. It wins over NestHost, which names
            // the top-level class of the nest and speaks only for anonymous and local classes
            // (BYTECODE-NESTING-3).
            if (outerName != null) {
                declaringClassInternalName = outerName;
            }
            return;
        }
        if (name.equals(outerName)) {
            // A directly declared member: its outer is this class. Referenced-only inner classes
            // (outer is
            // a different class, or none for anonymous/local) are NOT our members and are dropped —
            // the
            // declared-only round-trip (BYTECODE-NESTING-2). NestMembers is intentionally NOT the
            // source: it also lists
            // transitive nestmates, which would over-populate the direct-members map.
            nestedMemberInternalNames.add(innerName);
        }
    }

    /**
     * Returns the class model built from the header and members read by the constructor.
     *
     * @return the class model
     * @throws BytecodeException if the model cannot represent the class
     *                           (e.g. a non-public interface/annotation, which the model requires to
     *                           be {@code PUBLIC} — see BYTECODE-MODIFIERS-5)
     */
    @NotNull
    public KekropClass<?> getResult() {
        try {
            return build();
        } catch (KekropStructureException | KekropDuplicateException e) {
            // The source-level model refused to represent this class. Surface it as the facade's
            // single failure type instead of leaking a model-level exception, and keep no partial
            // output (nothing escapes but the wrapped exception).
            throw new BytecodeException(
                    "Cannot represent class '" + name + "' in the Kekrop model: " + e.getMessage(),
                    e);
        }
    }

    @NotNull
    private KekropClass<?> build() {
        // fromInternalName validates the name and re-wraps a malformed one as BytecodeException.
        String qName = TypeMapper.fromInternalName(name).getName();

        // Subtype is chosen from the access flags; order matters because an annotation type carries
        // BOTH ACC_ANNOTATION and ACC_INTERFACE (BYTECODE-HEADER-1/BYTECODE-MODIFIERS-5), so it
        // must be tested first.
        if (isSet(ClassFile.ACC_ANNOTATION)) {
            return buildAnnotation(qName);
        }
        if (isSet(ClassFile.ACC_INTERFACE)) {
            return buildInterface(qName);
        }
        if (isSet(ClassFile.ACC_ENUM)) {
            return buildEnum(qName);
        }
        if (record) {
            return buildRecord(qName);
        }
        return buildPlain(qName);
    }

    @NotNull
    private KekropClass<?> buildPlain(@NotNull String qName) {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder(qName);
        applyModifiers(builder, null);
        applyPermittedSubclasses(builder);
        ClassSignature classSignature = parseSignature();
        if (classSignature != null) {
            // (BYTECODE-GENERICS-1): when a generic signature is present it is authoritative for
            // the type
            // parameters and the generic super/interfaces, superseding the erased
            // superName/interfaces[].
            for (KekropTypeParameter typeParameter : classSignature.typeParameters()) {
                builder.withTypeParameter(typeParameter);
            }
            KekropComplexType genericSuper = classSignature.superClass();
            // The implicit java.lang.Object superclass is carried as null (BYTECODE-HEADER-1), as
            // in the erased path.
            if (genericSuper != null && !isObjectType(genericSuper)) {
                builder.withSuperClass(genericSuper);
            }
            for (KekropComplexType genericInterface : classSignature.interfaces()) {
                builder.withInterface(genericInterface);
            }
        } else {
            // Erased path: the model carries null for the implicit java.lang.Object
            // superclass (BYTECODE-HEADER-1); only a non-Object superclass is recorded.
            if (superName != null && !superName.equals(OBJECT_INTERNAL_NAME)) {
                builder.withSuperClass(TypeMapper.fromInternalName(superName));
            }
            for (String itf : interfaces) {
                builder.withInterface(TypeMapper.fromInternalName(itf));
            }
        }
        applyAnnotations(builder);
        applyNesting(builder);
        // (BYTECODE-GENERICS-1): a field's or method's generic type is decoded against the
        // enclosing class's
        // type-parameter scope (a member referencing T needs the class's T in scope).
        List<String> classScopeNames =
                classSignature != null ? typeParameterNames(classSignature) : List.of();
        // Only a plain class carries fields (the withField-confirmed carrier; BYTECODE-FIELDS-1
        // open-question note). Other kinds drop any accumulated field in this slice.
        for (FieldModelVisitor field : fields) {
            String fieldSignature = field.getFieldSignature();
            if (fieldSignature != null) {
                field.resolveType(
                        SignatureModelReader.readTypeSignature(
                                fieldSignature, classScopeNames, enclosed));
            }
            builder.withField(field.getResult());
        }
        // An abstract plain class carries the accumulated abstract methods (BYTECODE-METHODS-3);
        // A concrete plain class also carries its concrete methods, with opaque bodies.
        for (KekropPlainMethod method : buildMethods(qName, classScopeNames)) {
            builder.withMethod(method);
        }
        // Constructors and the static initializer, each with an opaque body (BYTECODE-OPACITY-1).
        for (KekropConstructor constructor : buildOpaqueConstructors(qName, classScopeNames)) {
            builder.withConstructor(constructor);
        }
        KekropStaticInitializer staticInitializer = buildOpaqueStaticInitializer(qName);
        if (staticInitializer != null) {
            builder.withStaticInitializer(staticInitializer);
        }
        return builder.build();
    }

    @NotNull
    private KekropClass<?> buildInterface(@NotNull String qName) {
        KekropInterfaceBuilder builder = new KekropInterfaceBuilder(qName);
        // ACC_ABSTRACT is implied by the interface kind and dropped here (BYTECODE-MODIFIERS-5);
        // the writer
        // re-adds it. The bytecode superName (always java/lang/Object) is implied and discarded.
        applyModifiers(builder, KekropModifier.ABSTRACT);
        applyPermittedSubclasses(builder);
        ClassSignature classSignature = parseSignature();
        if (classSignature != null) {
            // (BYTECODE-GENERICS-1): type parameters plus the generic super-interfaces. An
            // interface's signature
            // superclass is the implicit java.lang.Object and is discarded (no superclass slot).
            for (KekropTypeParameter typeParameter : classSignature.typeParameters()) {
                builder.withTypeParameter(typeParameter);
            }
            for (KekropComplexType genericInterface : classSignature.interfaces()) {
                builder.withInterface(genericInterface);
            }
        } else {
            for (String itf : interfaces) {
                builder.withInterface(TypeMapper.fromInternalName(itf));
            }
        }
        applyAnnotations(builder);
        applyNesting(builder);
        // (BYTECODE-GENERICS-1): a generic method's signature resolves against the interface's
        // type-parameter scope.
        List<String> classScopeNames =
                classSignature != null ? typeParameterNames(classSignature) : List.of();
        // An interface carries the accumulated abstract methods (BYTECODE-METHODS-3).
        for (KekropPlainMethod method : buildMethods(qName, classScopeNames)) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    @NotNull
    private KekropClass<?> buildEnum(@NotNull String qName) {
        KekropEnumBuilder builder = new KekropEnumBuilder(qName);
        // ACC_FINAL must be dropped: KekropEnumBuilder forbids FINAL, yet a normal
        // (constant-body-free)
        // enum is final in bytecode (BYTECODE-MODIFIERS-5). The implied java/lang/Enum superName is
        // discarded.
        applyModifiers(builder, KekropModifier.FINAL);
        for (String itf : interfaces) {
            builder.withInterface(TypeMapper.fromInternalName(itf));
        }
        applyAnnotations(builder);
        applyNesting(builder);
        // Split the fields the visitor already collected into constants and ordinary state.
        // An enum cannot declare type parameters (JLS §8.9), so unlike buildPlain/buildInterface
        // there is
        // no class-level generic scope for a field signature to resolve against.
        for (FieldModelVisitor field : fields) {
            if (field.isEnumConstant()) {
                // The constant's constructor call (and any constant-specific class body, e.g.
                // `SOME_CONSTANT { ... }`) live in the opaque <clinit>/anonymous subclass this
                // slice does
                // not decode (BYTECODE-OPACITY-1's method-body opacity) — only the constant's
                // declared name
                // and its own annotations are recoverable from the field itself. Fields are visited
                // in
                // classfile declaration order, which is ordinal order for enum constants (JVMS
                // §4.5/§4.8),
                // so appending here preserves it.
                // The constant's own field annotations (RuntimeVisible and RuntimeInvisible) are
                // recovered
                // through the field annotation decoding (BYTECODE-ENUMS-9); an unannotated constant
                // keeps
                // an empty map.
                KekropEnumConstantBuilder constantBuilder =
                        new KekropEnumConstantBuilder().withName(field.getName());
                field.applyAnnotationsTo(constantBuilder);
                builder.withEnumConstant(constantBuilder.build());
                continue;
            }
            if (field.isSynthetic()) {
                // The compiler-generated $VALUES backing array (ACC_SYNTHETIC, no ACC_ENUM) is not
                // source
                // state and must not surface as a user-declared field — excluded by the flag, never
                // by
                // matching its compiler-chosen name.
                continue;
            }
            String fieldSignature = field.getFieldSignature();
            if (fieldSignature != null) {
                field.resolveType(
                        SignatureModelReader.readTypeSignature(
                                fieldSignature, List.of(), enclosed));
            }
            builder.withField(field.getResult());
        }
        return builder.build();
    }

    @NotNull
    private KekropClass<?> buildRecord(@NotNull String qName) {
        KekropRecordBuilder builder = new KekropRecordBuilder(qName);
        // FINAL is kept: KekropRecordBuilder forces it anyway, so a read-built record matches a
        // user-built one (BYTECODE-MODIFIERS-5). The implied java/lang/Record superName is
        // discarded.
        applyModifiers(builder, null);
        ClassSignature classSignature = parseSignature();
        if (classSignature != null) {
            // The generic signature is authoritative
            // for the type parameters and the generic interfaces once present. Its own superclass
            // part
            // is always the implicit java.lang.Record and is discarded, exactly as the erased path
            // already discards the plain `superName` below — a record has no superclass slot.
            for (KekropTypeParameter typeParameter : classSignature.typeParameters()) {
                builder.withTypeParameter(typeParameter);
            }
            for (KekropComplexType genericInterface : classSignature.interfaces()) {
                builder.withInterface(genericInterface);
            }
        } else {
            for (String itf : interfaces) {
                builder.withInterface(TypeMapper.fromInternalName(itf));
            }
        }
        applyAnnotations(builder);
        applyNesting(builder);
        // A generic record's own formals are now in scope, exactly like
        // buildPlain/buildInterface already do for their own type parameters — a component or
        // method
        // referencing the record's own T needs T in scope to resolve (previously an empty scope
        // here made
        // ANY component referencing the record's own type parameter throw, regressing a generic
        // record
        // that previously read as an empty-but-not-failing one).
        List<String> classScopeNames =
                classSignature != null ? typeParameterNames(classSignature) : List.of();
        // Record components (mapping's record node): name, type (incl. generic signature) and
        // declaration annotations, following the same lazy-deferral shape a field uses. Kept by
        // NAME-KEYED VISITOR (not yet materialized to a built KekropRecordComponent) so the field
        // loop
        // below can match a candidate backing field against it by name AND descriptor.
        Map<String, RecordComponentModelVisitor> componentsByName = new LinkedHashMap<>();
        for (RecordComponentModelVisitor component : recordComponents) {
            componentsByName.put(component.getName(), component);
            String componentSignature = component.getComponentSignature();
            if (componentSignature != null) {
                component.resolveType(
                        SignatureModelReader.readTypeSignature(
                                componentSignature, classScopeNames, enclosed));
            }
            builder.withRecordComponent(component.getResult());
        }
        // A record's own fields (the FieldModels) mix each component's implicit private-final
        // backing field
        // with any genuinely extra field. Never discriminate by
        // name alone (the enum $VALUES precedent, BYTECODE-ENUMS-3 — a name
        // match is not a safe discriminator for arbitrary, not-necessarily-javac-shaped input this
        // translator must read safely). The split is therefore, in order:
        //   1. A `static` field is NEVER a backing field, regardless of name — always kept as a
        // static
        //      field (withStaticField enforces JLS §8.10.3 on the model side, name collisions
        // included).
        //   2. An instance field is a backing field ONLY IF it matches a component by NAME AND
        //      (erased) DESCRIPTOR, AND is `private final` — the exact shape JLS §8.10.3 mandates.
        //   3. Any other instance field is invalid input for a record and fails fast with a precise
        //      BytecodeException (via getResult()'s own KekropStructureException wrapping) — never
        //      silently dropped.
        for (FieldModelVisitor field : fields) {
            if (field.isStatic()) {
                String fieldSignature = field.getFieldSignature();
                if (fieldSignature != null) {
                    field.resolveType(
                            SignatureModelReader.readTypeSignature(
                                    fieldSignature, classScopeNames, enclosed));
                }
                builder.withStaticField(field.getResult());
                continue;
            }
            RecordComponentModelVisitor component = componentsByName.get(field.getName());
            if (component == null) {
                throw new KekropStructureException(
                        "Record '"
                                + qName
                                + "' declares an instance field '"
                                + field.getName()
                                + "' that does not correspond to any record component;"
                                + " JLS 8.10.3 forbids a record from declaring an extra instance field beyond its"
                                + " components' own backing fields.");
            }
            if (!field.getErasedType().equals(component.getErasedType())) {
                throw new KekropStructureException(
                        "Record '"
                                + qName
                                + "' declares an instance field '"
                                + field.getName()
                                + "' whose type does not match the record component of the same"
                                + " name — a component's backing field must share its exact (erased) type.");
            }
            if (!field.isPrivateFinal()) {
                throw new KekropStructureException(
                        "Record '"
                                + qName
                                + "' declares an instance field '"
                                + field.getName()
                                + "' matching a record component by name and type, but it is not"
                                + " `private final` — a record component's backing field must be exactly"
                                + " `private final` (JLS 8.10.3).");
            }
            // A genuine backing field: already represented via the component read above, dropped
            // here
            // rather than added a second time.
        }
        // (widens the carrier to a record): a record's methods — accessor methods
        // (compiler-generated, but neither ACC_SYNTHETIC nor otherwise distinguished, so read
        // exactly like
        // any other method) and any explicit method — with opaque bodies (BYTECODE-OPACITY-1).
        for (KekropPlainMethod method : buildMethods(qName, classScopeNames)) {
            builder.withMethod(method);
        }
        // The constructor(s) every compiled record carries (the canonical/compact constructor,
        // or an explicit overload) and, when present, the static initializer — both with opaque
        // bodies,
        // mirroring buildPlain.
        for (KekropConstructor constructor : buildOpaqueConstructors(qName, classScopeNames)) {
            builder.withConstructor(constructor);
        }
        KekropStaticInitializer staticInitializer = buildOpaqueStaticInitializer(qName);
        if (staticInitializer != null) {
            builder.withStaticInitializer(staticInitializer);
        }
        return builder.build();
    }

    @NotNull
    private KekropClass<?> buildAnnotation(@NotNull String qName) {
        KekropAnnotationClassBuilder builder = new KekropAnnotationClassBuilder(qName);
        // ACC_ABSTRACT is implied by the annotation kind and dropped (BYTECODE-MODIFIERS-5). The
        // implicit
        // java/lang/annotation/Annotation super-interface has no model slot, so the interfaces are
        // not carried; an empty annotation lists no other interfaces in.
        applyModifiers(builder, KekropModifier.ABSTRACT);
        applyAnnotations(builder);
        applyNesting(builder);
        // An annotation type carries its member methods (BYTECODE-METHODS-4).
        for (KekropAnnotationMethod method : buildAnnotationMethods(qName)) {
            builder.withMethod(method);
        }
        return builder.build();
    }

    /**
     * Decodes the {@code access} bitset into the builder's access level and modifiers, optionally
     * dropping one kind-implied modifier (BYTECODE-MODIFIERS-5). The decode is rebuilt onto the builder rather
     * than mutated in place because {@link ModifierMapper#fromAccessFlags} returns a sealed list.
     */
    private void applyModifiers(
            @NotNull KekropClassBuilder<?, ?, ?> builder, @Nullable KekropModifier dropped) {
        ReadOnlyKekropModifierList decoded =
                ModifierMapper.fromAccessFlags(access, AccessContext.TYPE);
        builder.withAccessLevel(decoded.getAccessLevel());
        for (KekropModifier modifier : decoded) {
            if (modifier == dropped) {
                continue;
            }
            builder.withModifier(modifier);
        }
    }

    /**
     * Derives the {@code SEALED} modifier and applies the accumulated permitted subclasses (BYTECODE-SEALING-2).
     * The two are coupled in the model — {@code KekropClassBuilder.validate()} rejects {@code SEALED} with
     * an empty permits list and a non-empty list without {@code SEALED} — so they are added together. A
     * class with no {@code PermittedSubclasses} attribute is left untouched (no spurious {@code SEALED}).
     * Called only from the plain/interface paths, the only kinds the model permits to be sealed.
     */
    private void applyPermittedSubclasses(@NotNull KekropClassBuilder<?, ?, ?> builder) {
        if (permittedSubclasses.isEmpty()) {
            return;
        }
        builder.withModifier(KekropModifier.SEALED);
        for (String permitted : permittedSubclasses) {
            builder.withPermittedSubclass(TypeMapper.fromInternalName(permitted));
        }
    }

    /**
     * Applies the shallow nesting model (BYTECODE-NESTING-2): the declaring class and the class's own declared
     * nested classes, each as a header-only qName-only stub. Only the qualified name is recoverable from
     * a single class file — a nested class's bytes live in its own file — so the engine stitches deep
     * neighbors on demand; the qName-only {@code KekropClass.equals} makes the stub a faithful round-trip
     * node. Called from every build path, since nesting is kind-agnostic.
     */
    private void applyNesting(@NotNull KekropClassBuilder<?, ?, ?> builder) {
        if (declaringClassInternalName != null) {
            builder.withDeclaringClass(nestingStub(declaringClassInternalName));
        }
        for (String nested : nestedMemberInternalNames) {
            builder.withNestedClass(nestingStub(nested));
        }
    }

    /** A header-only plain-class stub carrying only the qualified name (the shallow nesting node, BYTECODE-NESTING-2). */
    @NotNull
    private static KekropClass<?> nestingStub(@NotNull String internalName) {
        return new KekropPlainClassBuilder(TypeMapper.fromInternalName(internalName).getName())
                .build();
    }

    /**
     * Applies the accumulated class-level annotations to the builder. Called from each subtype's
     * build path because the model is built lazily, once the whole class has been read; each
     * reader's {@code getResult()} builds the node only now that its values are complete.
     */
    private void applyAnnotations(@NotNull KekropClassBuilder<?, ?, ?> builder) {
        for (AnnotationModelVisitor annotation : annotations) {
            builder.withAnnotation(annotation.getResult());
        }
    }

    /**
     * Materializes the accumulated abstract methods (BYTECODE-METHODS-3). The model requires every method to
     * carry an owning class, but the class under construction is immutable and is not built until after
     * its methods — so a throwaway plain-class stand-in with the same qualified name is built once here
     * and attached to each method. {@code ownClass} is not part of the round-trip oracle, so the
     * stand-in's kind is irrelevant. Returns an empty list when no abstract method was visited.
     * <p>
     * (BYTECODE-GENERICS-1): a generic method's signature is decoded here, against the enclosing class's
     * type-parameter scope plus the method's own formals; the decoded type parameters, parameter types and
     * return type override the erased ones the host primed onto the builder.
     *
     * @param qName the class qualified name (the owner stand-in's name)
     * @param classScopeNames the enclosing class's formal type-parameter names — the scope a method
     * signature resolves against
     */
    @NotNull
    private List<KekropPlainMethod> buildMethods(
            @NotNull String qName, @NotNull List<String> classScopeNames) {
        if (methods.isEmpty()) {
            return List.of();
        }
        KekropClass<?> ownerStandIn = new KekropPlainClassBuilder(qName).build();
        List<KekropPlainMethod> result = new ArrayList<>();
        for (MethodModelVisitor method : methods) {
            String methodSignature = method.getMethodSignature();
            if (methodSignature != null) {
                SignatureModelReader.MethodSignature decoded =
                        SignatureModelReader.readMethodSignature(
                                methodSignature, classScopeNames, enclosed);
                method.resolveSignature(
                        decoded.typeParameters(), decoded.parameterTypes(), decoded.returnType());
            }
            result.add(method.getResult(ownerStandIn));
        }
        return result;
    }

    /**
     * Materializes the accumulated annotation-element methods (BYTECODE-METHODS-4), parallel to
     * {@link #buildMethods(String, List)}: a throwaway plain-class stand-in with the same qualified name is the
     * owner for each element (not part of the round-trip oracle). Returns an empty list when no element
     * was visited.
     */
    @NotNull
    private List<KekropAnnotationMethod> buildAnnotationMethods(@NotNull String qName) {
        if (annotationMethods.isEmpty()) {
            return List.of();
        }
        KekropClass<?> ownerStandIn = new KekropPlainClassBuilder(qName).build();
        List<KekropAnnotationMethod> result = new ArrayList<>();
        for (AnnotationMethodModelVisitor method : annotationMethods) {
            result.add(method.getResult(ownerStandIn));
        }
        return result;
    }

    /**
     * Materializes the accumulated opaque constructors: each is a {@link KekropConstructor}
     * whose body is a single {@code UnparsedStatement} (the body is carried verbatim on write, BYTECODE-OPACITY-5).
     * Parameters carry synthetic positional names ({@code arg0}, {@code arg1}, …) — not part of the
     * round-trip oracle — and their declared types, decoded from the descriptor. As in
     * {@link #buildMethods}, a throwaway plain-class stand-in with the same qualified name is the owner.
     */
    @NotNull
    private List<KekropConstructor> buildOpaqueConstructors(
            @NotNull String qName, @NotNull List<String> classScopeNames) {
        if (opaqueConstructors.isEmpty()) {
            return List.of();
        }
        KekropClass<?> ownerStandIn = new KekropPlainClassBuilder(qName).build();
        List<KekropConstructor> result = new ArrayList<>();
        for (PendingOpaqueConstructor pending : opaqueConstructors) {
            KekropConstructorBuilder builder = new KekropConstructorBuilder();
            builder.withAccessLevel(pending.modifiers().getAccessLevel());
            for (KekropModifier modifier : pending.modifiers()) {
                builder.withModifier(modifier);
            }
            int position = 0;
            List<KekropType> parameterTypes =
                    pending.signature() == null
                            ? pending.parameterTypes()
                            : SignatureModelReader.readConstructorParameterTypes(
                                    pending.signature(), classScopeNames, pending.parameterTypes());
            for (KekropType parameterType : parameterTypes) {
                KekropMethodParameterBuilder parameter =
                        new KekropMethodParameterBuilder("arg" + position, parameterType);
                for (AnnotationModelVisitor annotation :
                        pending.parameterAnnotations().getOrDefault(position, List.of())) {
                    parameter.withAnnotation(annotation.getResult());
                }
                builder.withParameter(parameter.build());
                position++;
            }
            for (KekropComplexType throwsType : pending.throwsTypes()) {
                builder.withThrowable(throwsType);
            }
            for (AnnotationModelVisitor annotation : pending.annotations()) {
                builder.withAnnotation(annotation.getResult());
            }
            builder.withStatement(new UnparsedStatementBuilder().build());
            builder.withOwnClass(ownerStandIn);
            result.add(builder.build());
        }
        return result;
    }

    /**
     * Materializes the opaque static initializer, or {@code null} when the class declares no
     * {@code <clinit>}. A static initializer is parameterless, throws-free and implicitly static, so its
     * only content is the single {@code UnparsedStatement} opaque body; the owner is a throwaway stand-in
     * as in {@link #buildMethods}.
     */
    @Nullable
    private KekropStaticInitializer buildOpaqueStaticInitializer(@NotNull String qName) {
        if (!hasOpaqueStaticInitializer) {
            return null;
        }
        // The model requires a <clinit> builder to be PUBLIC (it mirrors the implicit
        // access of a static initializer); the bytecode flag is irrelevant to the verbatim body
        // copy.
        return new KekropStaticInitializerBuilder()
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(new UnparsedStatementBuilder().build())
                .withOwnClass(new KekropPlainClassBuilder(qName).build())
                .build();
    }

    /**
     * A constructor read with an opaque body, captured from the {@code MethodModel} header:
     * its modifiers, its declared parameter types (by position, from the descriptor) and its {@code throws}
     * list. The body is opaque (carried verbatim on write) and is not part of this holder.
     */
    private record PendingOpaqueConstructor(
            @NotNull ReadOnlyKekropModifierList modifiers,
            @NotNull List<KekropType> parameterTypes,
            @NotNull List<KekropComplexType> throwsTypes,
            @Nullable String signature,
            @NotNull List<AnnotationModelVisitor> annotations,
            @NotNull Map<Integer, List<AnnotationModelVisitor>> parameterAnnotations) {}

    private boolean isSet(int flag) {
        return (access & flag) != 0;
    }

    /**
     * Decodes the class {@code Signature} attribute into its generic parts, or returns {@code null} when
     * the class carries no signature (the erased path). When present, the signature is
     * authoritative for type parameters and the generic super/interfaces (BYTECODE-GENERICS-1).
     */
    @Nullable
    private ClassSignature parseSignature() {
        return signature == null
                ? null
                : SignatureModelReader.readClassSignature(signature, enclosed);
    }

    /** Whether {@code type} is the raw {@code java.lang.Object} (the implicit superclass; BYTECODE-HEADER-1). */
    private static boolean isObjectType(@NotNull KekropComplexType type) {
        return type.getName().equals("java.lang.Object") && type.getArgumentList().isEmpty();
    }

    /** The enclosing class's formal type-parameter names — the scope a field signature resolves against. */
    @NotNull
    private static List<String> typeParameterNames(@NotNull ClassSignature classSignature) {
        List<String> names = new ArrayList<>();
        for (KekropTypeParameter typeParameter : classSignature.typeParameters()) {
            names.add(typeParameter.getName());
        }
        return names;
    }
}
