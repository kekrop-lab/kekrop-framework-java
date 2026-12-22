package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.bytecode.write.ConstructorResolver;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

/**
 * {@link ConstructorResolver} — the write-side SPI seam checking that a
 * {@code new} expression's synthesised constructor descriptor actually names a constructor that exists,
 * before anything is emitted (BYTECODE-CREATION-1).
 * <p>
 * {@link org.kekrop.model.ast.expression.new_.NewExpression} carries no reference to the constructor it
 * invokes; the write side synthesises the {@code invokespecial} descriptor from each argument's own
 * <em>declared</em> type. When that declared type is more specific than the real constructor's formal
 * parameter, the synthesised descriptor names a constructor that does not exist — the original
 * defect, hit twice independently the same day: a local declared {@code java.util.HashMap} handed to a
 * constructor declaring {@code java.util.Map}.
 */
@DisplayName("ConstructorResolver checks a new expression's synthesised descriptor before emitting")
class GeneratedBodyNewExpressionConstructorCheckTest {

    // BYTECODE-CREATION-1, BYTECODE-CREATION-5
    @Test
    @DisplayName(
            "a HashMap-declared local handed to a Map-declaring constructor "
                    + "is rejected at write time, before anything is emitted")
    void constructorMismatchIsRejectedAtWriteTime() {
        // The target type's real (and only) constructor takes java.util.Map — never
        // java.util.HashMap. The
        // fake resolver below states exactly that: "(Ljava/util/Map;)V" exists,
        // "(Ljava/util/HashMap;)V" does
        // not, mirroring what a real classpath-backed resolver would report for such a type.
        String targetInternalName = "org/example/generated/MapConsumer";
        KekropLocalVariable hashMapLocal =
                new KekropLocalVariableBuilder("h", complexType("java.util.HashMap")).build();
        KekropStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(hashMapLocal)
                        .withInitializer(nullExpression())
                        .build();
        KekropExpression creation =
                newObject("org.example.generated.MapConsumer", reference(hashMapLocal));
        KekropPlainClass model =
                classReturning(
                        "mismatch",
                        complexType("org.example.generated.MapConsumer"),
                        defineLocal,
                        returnOf(creation));

        ConstructorResolver declaresOnlyMapConstructor =
                resolverDeclaring(targetInternalName, "(Ljava/util/Map;)V");

        assertThatThrownBy(() ->
                        new BytecodeMapper()
                                .write(
                                        model,
                                        WriteOptions.defaults()
                                                .withConstructorResolver(
                                                        declaresOnlyMapConstructor)))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining(targetInternalName)
                .hasMessageContaining("(Ljava/util/HashMap;)V");
    }

    // BYTECODE-CREATION-6
    @Test
    @DisplayName(
            "a legitimate exact-match construction still emits byte-for-byte unchanged when the "
                    + "resolver confirms the constructor exists")
    void exactMatchEmitsUnchanged() throws Exception {
        KekropExpression creation = newObject("java.util.ArrayList", intLiteral(10));
        KekropPlainClass model =
                classReturning("exact", complexType("java.util.ArrayList"), returnOf(creation));

        // The baseline: no resolver supplied at all (the plain write(model) path), i.e. the
        // pre-resolver
        // behaviour — ConstructorResolver.PERMISSIVE, threaded by default (see that overload's own
        // javadoc).
        byte[] baseline = new BytecodeMapper().write(model);

        // The same class, written through the resolver-aware overload with a resolver that CONFIRMS
        // the
        // real constructor java.util.ArrayList(int) exists.
        ConstructorResolver confirmsRealConstructor =
                resolverDeclaring("java/util/ArrayList", "(I)V");
        byte[] checked =
                new BytecodeMapper()
                        .write(
                                model,
                                WriteOptions.defaults()
                                        .withConstructorResolver(confirmsRealConstructor));

        // A confirming resolver never changes a single emitted byte — the check is a pure gate, not
        // a
        // rewrite (this is the "no partial output on failure" sibling: on success, no output
        // differs either).
        assertThat(checked).isEqualTo(baseline);
        BytecodeAssertions.assertValid(checked);

        Object result =
                invokeStatic("org.kekrop.bytecode.generated.NewCtorCheck_exact", "exact", checked);
        assertThat(result).isInstanceOf(ArrayList.class);
        assertThat((List<?>) result).isEmpty();
    }

    // BYTECODE-CREATION-6
    @Test
    @DisplayName(
            "write() without an explicit ConstructorResolver defaults to PERMISSIVE: an otherwise-"
                    + "mismatched constructor still emits (the earlier behaviour is unaffected)")
    void writeWithoutResolverStaysPermissive() {
        // The exact mismatched shape from the first test, but written through the plain
        // write(model, bytes)
        // overload — no ConstructorResolver at all. PERMISSIVE must let it through unchanged: the
        // check is
        // additive and opt-in (ConstructorResolver's own class javadoc), unlike
        // ExternalCallResolver's
        // fail-fast default.
        KekropLocalVariable hashMapLocal =
                new KekropLocalVariableBuilder("h", complexType("java.util.HashMap")).build();
        KekropStatement defineLocal =
                new VariableDefinitionStatementBuilder()
                        .withLocalVariable(hashMapLocal)
                        .withInitializer(nullExpression())
                        .build();
        KekropExpression creation =
                newObject("org.example.generated.MapConsumer", reference(hashMapLocal));
        KekropPlainClass model =
                classReturning(
                        "permissive",
                        complexType("org.example.generated.MapConsumer"),
                        defineLocal,
                        returnOf(creation));

        // No resolver argument at all: must not throw.
        byte[] bytes = new BytecodeMapper().write(model);
        assertThat(bytes).isNotEmpty();
    }

    // --- Fixture helpers -------------------------------------------------------------------------

    /** A fake resolver: {@code ownerInternalName} declares exactly the given descriptors, nothing else. */
    private static ConstructorResolver resolverDeclaring(
            String ownerInternalName, String... declaredDescriptors) {
        Set<String> declared = Set.of(declaredDescriptors);
        return (newExpression, actualOwner, descriptor) ->
                actualOwner.equals(ownerInternalName) && declared.contains(descriptor);
    }

    /** A static method {@code <returnType> name() { <body...> }}, wrapped in its own class. */
    private static KekropPlainClass classReturning(
            String name, KekropType returnType, KekropStatement... body) {
        String binaryName = "org.kekrop.bytecode.generated.NewCtorCheck_" + name;
        KekropPlainMethodBuilder methodBuilder =
                new KekropPlainMethodBuilder(name, returnType(returnType))
                        .withOwnClass(owner(binaryName))
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC);
        for (KekropStatement statement : body) {
            methodBuilder.withStatement(statement);
        }
        KekropPlainMethod method = methodBuilder.build();
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withMethod(method)
                .build();
    }

    private static Object invokeStatic(String binaryName, String methodName, byte[] bytes)
            throws Exception {
        Method loaded =
                new BytesClassLoader().define(binaryName, bytes).getDeclaredMethod(methodName);
        return loaded.invoke(null);
    }

    private static KekropExpression newObject(String qName, KekropExpression... arguments) {
        NewExpressionBuilder builder = new NewExpressionBuilder().withType(complexType(qName));
        for (KekropExpression argument : arguments) {
            builder.withArgument(argument);
        }
        return builder.build();
    }

    private static KekropExpression reference(KekropLocalVariable local) {
        return new LocalVariableReferenceExpressionBuilder().withLocalVariable(local).build();
    }

    private static KekropExpression nullExpression() {
        return new NullExpressionBuilder().build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropClass<?> owner(String qName) {
        return new KekropPlainClassBuilder().withQName(qName).build();
    }

    private static KekropComplexType complexType(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }

    private static KekropReturnType returnType(KekropType type) {
        return new KekropReturnTypeBuilder(type).build();
    }

    /** A minimal class loader that defines a class from a byte array. */
    private static final class BytesClassLoader extends ClassLoader {
        Class<?> define(String binaryName, byte[] bytes) {
            return defineClass(binaryName, bytes, 0, bytes.length);
        }
    }
}
