package org.kekrop.model.ast.class_.plain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializer;
import org.kekrop.model.ast.method.instanceinit.KekropInstanceInitializerBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.KekropModifierList;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;
import org.kekrop.model.ast.typeparam.KekropTypeParameter;
import org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder;

@DisplayName("KekropPlainClassBuilder Tests")
class KekropPlainClassBuilderTest {

    @Test
    @DisplayName("Should build simple class with valid name")
    void shouldBuildSimpleClass() throws KekropStructureException {
        KekropPlainClass plainClass =
                new KekropPlainClassBuilder().withQName("com.example.MyClass").build();

        assertThat(plainClass.getQName()).isEqualTo("com.example.MyClass");
    }

    @Test
    @DisplayName("Should throw KekropStructureException for invalid class name")
    void shouldThrowExceptionForInvalidName() {
        assertThatThrownBy(() -> new KekropPlainClassBuilder().withQName("Invalid-Name").build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Invalid class name");
    }

    // Pins MODEL-MODIFIERS-1
    @Test
    @DisplayName(
            "Should throw KekropStructureException for a plain class that is both ABSTRACT and FINAL")
    void shouldRejectAbstractFinalPlainClass() {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder()
                        .withQName("com.example.AbstractFinal")
                        .withModifier(KekropModifier.ABSTRACT)
                        .withModifier(KekropModifier.FINAL);

        assertThatThrownBy(builder::build)
                .isInstanceOf(KekropStructureException.class)
                .hasMessage(
                        "Plain class com.example.AbstractFinal cannot be both ABSTRACT and FINAL");
    }

    // Pins MODEL-MODIFIERS-2
    @Test
    @DisplayName(
            "Should throw KekropStructureException when building sealed class without permitted subclasses")
    void shouldThrowExceptionForSealedWithoutPermitted() {
        assertThatThrownBy(() ->
                        new KekropPlainClassBuilder()
                                .withQName("com.example.SealedClass")
                                .withModifier(KekropModifier.SEALED)
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Sealed class must have at least one permitted subclass");
    }

    @Test
    @DisplayName("Should build sealed class with permitted subclasses")
    void shouldBuildSealedClass() throws KekropStructureException {
        KekropPlainClass plainClass =
                new KekropPlainClassBuilder()
                        .withQName("com.example.SealedClass")
                        .withModifier(KekropModifier.SEALED)
                        .withPermittedSubclass("com.example.SubClass")
                        .build();

        assertThat(plainClass.getModifierList().contains(KekropModifier.SEALED)).isTrue();
        assertThat(plainClass.getPermittedSubclassList()).isNotEmpty();
    }

    // Pins MODEL-MODIFIERS-2
    @Test
    @DisplayName("Should throw KekropStructureException for both sealed and final")
    void shouldThrowExceptionForSealedAndFinal() {
        assertThatThrownBy(() ->
                        new KekropPlainClassBuilder()
                                .withQName("com.example.InvalidClass")
                                .withModifier(KekropModifier.SEALED)
                                .withModifier(KekropModifier.FINAL)
                                .withPermittedSubclass("com.example.SubClass")
                                .build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Class cannot be both sealed and final");
    }

    @Test
    @DisplayName("Should ensure model immutability after build")
    void shouldEnsureImmutability() throws KekropStructureException {
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder().withQName("com.example.MyClass");

        KekropPlainClass class1 = builder.build();

        builder.withModifier(KekropModifier.ABSTRACT);
        KekropPlainClass class2 = builder.build();

        assertThat(class1.getModifierList().contains(KekropModifier.ABSTRACT)).isFalse();
        assertThat(class2.getModifierList().contains(KekropModifier.ABSTRACT)).isTrue();
    }

    @Test
    @DisplayName("Should seal published collections so a downcast cannot mutate a built model")
    void shouldSealPublishedCollections() throws KekropStructureException {
        KekropPlainClass plainClass =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MyClass")
                        .withModifier(KekropModifier.ABSTRACT)
                        .build();

        // The model getter is typed as a ReadOnly view, but the runtime object is the mutable
        // subclass; downcasting it must not provide a mutation path into the finished model.
        KekropModifierList modifiers = (KekropModifierList) plainClass.getModifierList();

        assertThat(modifiers.isReadOnly()).isTrue();
        assertThatThrownBy(() -> modifiers.add(KekropModifier.FINAL))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }

    private static KekropSimpleType voidType() {
        return new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();
    }

    private static KekropPlainMethod method(String name) throws KekropStructureException {
        return new KekropPlainMethodBuilder()
                .withName(name)
                .withReturnType(voidType())
                .withOwnClass(new KekropPlainClassBuilder().withQName("com.example.Owner").build())
                .build();
    }

    // Pins MODEL-BUILDERS-6
    @Test
    @DisplayName("withoutMethod should remove the matching method, leaving the rest")
    void shouldRemoveMethodStructurally() throws KekropStructureException {
        KekropPlainMethod a = method("a");
        KekropPlainMethod b = method("b");

        KekropPlainClass plainClass =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MyClass")
                        .withMethod(a)
                        .withMethod(b)
                        .withoutMethod(a)
                        .build();

        assertThat(plainClass.getDeclaredMethods()).containsExactly(b);
    }

    // Pins MODEL-BUILDERS-6
    @Test
    @DisplayName("withMethod then withoutMethod should yield the original method set (symmetry)")
    void shouldBeSymmetricWithWithMethod() throws KekropStructureException {
        KekropPlainMethod a = method("a");
        KekropPlainMethod x = method("x");

        // Snapshot the declared-method set of the original class {a}.
        KekropPlainClass original =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MyClass")
                        .withMethod(a)
                        .build();

        // Add x then remove it: an honest add-then-remove round-trip must restore the snapshot.
        KekropPlainClass roundTripped =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MyClass")
                        .withMethod(a)
                        .withMethod(x)
                        .withoutMethod(x)
                        .build();

        assertThat(roundTripped.getDeclaredMethods()).isEqualTo(original.getDeclaredMethods());
    }

    // Pins MODEL-BUILDERS-6
    @Test
    @DisplayName("withoutMethod of an absent method should fail fast with KekropStructureException")
    void shouldThrowWhenMethodNotFound() throws KekropStructureException {
        KekropPlainMethod a = method("a");
        KekropPlainMethod absent = method("absent");

        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder().withQName("com.example.MyClass").withMethod(a);

        assertThatThrownBy(() -> builder.withoutMethod(absent))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining(
                        "no such method absent to remove in class com.example.MyClass");
    }

    // Pins MODEL-BUILDERS-6
    @Test
    @DisplayName("A failed withoutMethod must leave the builder's method set unchanged")
    void shouldNotMutateBuilderStateWhenMethodNotFound() throws KekropStructureException {
        KekropPlainMethod a = method("a");
        KekropPlainMethod absent = method("absent");

        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder().withQName("com.example.MyClass").withMethod(a);

        // A not-found removal must fail fast WITHOUT touching the method list: the throw happens
        // before any swap-in of the rebuilt list (Reviewer finding-1). Swallow the exception and
        // assert the builder still builds the original set {a}.
        try {
            builder.withoutMethod(absent);
        } catch (KekropStructureException expected) {
            // expected: the builder state must survive intact.
        }

        assertThat(builder.build().getDeclaredMethods()).containsExactly(a);
    }

    @Test
    @DisplayName("Should handle superclass and interfaces")
    void shouldHandleHierarchy() throws KekropStructureException {
        KekropPlainClass plainClass =
                new KekropPlainClassBuilder()
                        .withQName("com.example.MyClass")
                        .withSuperClass(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.BaseClass")
                                        .build())
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("com.example.MyInterface")
                                        .build())
                        .build();

        Assertions.assertNotNull(plainClass.getSuperClassType());
        assertThat(plainClass.getSuperClassType().getName()).isEqualTo("com.example.BaseClass");
        assertThat(plainClass.getInterfaceList()).isNotEmpty();
        assertThat(plainClass.getInterfaceList().get(0).getName())
                .isEqualTo("com.example.MyInterface");
    }

    // --- Mutation flag: every mutator this class adds on top of KekropClassBuilder ------

    // Pins MODEL-MUTATION-7
    @Test
    @DisplayName("The copy constructor from an existing KekropPlainClass does not mark mutated")
    void copyConstructorDoesNotMarkMutated() throws KekropStructureException {
        KekropPlainClass original =
                new KekropPlainClassBuilder().withQName("com.example.MyClass").build();

        assertThat(new KekropPlainClassBuilder(original).isMutated()).isFalse();
    }

    // Pins MODEL-MUTATION-3
    @Test
    @DisplayName("withField flips the mutation flag")
    void withFieldFlipsMutationFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        KekropSimpleType intType =
                new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
        KekropClassField field = new KekropClassFieldBuilder("count", intType).build();
        builder.withField(field);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-3
    @Test
    @DisplayName("withConstructor flips the mutation flag")
    void withConstructorFlipsMutationFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        KekropClass<?> owner = new KekropPlainClassBuilder().withQName("com.example.Owner").build();
        KekropConstructor constructor = new KekropConstructorBuilder().withOwnClass(owner).build();
        builder.withConstructor(constructor);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-3
    @Test
    @DisplayName("withStaticInitializer flips the mutation flag")
    void withStaticInitializerFlipsMutationFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        KekropClass<?> owner = new KekropPlainClassBuilder().withQName("com.example.Owner").build();
        KekropStaticInitializer initializer =
                new KekropStaticInitializerBuilder()
                        .withOwnClass(owner)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();
        builder.withStaticInitializer(initializer);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-3
    @Test
    @DisplayName("withInstanceInitializer flips the mutation flag")
    void withInstanceInitializerFlipsMutationFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        KekropClass<?> owner = new KekropPlainClassBuilder().withQName("com.example.Owner").build();
        KekropInstanceInitializer initializer =
                new KekropInstanceInitializerBuilder().withOwnClass(owner).build();
        builder.withInstanceInitializer(initializer);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-3
    @Test
    @DisplayName("withTypeParameter flips the mutation flag")
    void withTypeParameterFlipsMutationFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        KekropTypeParameter typeParameter = new KekropTypeParameterBuilder().withName("T").build();
        builder.withTypeParameter(typeParameter);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-3
    @Test
    @DisplayName("withSuperClass flips the mutation flag")
    void withSuperClassFlipsMutationFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        builder.withSuperClass(
                new KekropComplexTypeBuilder().withQName("com.example.BaseClass").build());

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-3
    @Test
    @DisplayName("withInterface flips the mutation flag")
    void withInterfaceFlipsMutationFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        KekropComplexType interfaceType =
                new KekropComplexTypeBuilder().withQName("com.example.MyInterface").build();
        builder.withInterface(interfaceType);

        assertThat(builder.isMutated()).isTrue();
    }

    @Test
    @DisplayName("MODEL-BUILDERS-5: withMethod rejects a method equal to one already in the class")
    void withMethodRejectsDuplicate() throws KekropStructureException {
        KekropPlainMethod a = method("a");
        KekropPlainClassBuilder builder =
                new KekropPlainClassBuilder().withQName("com.example.MyClass").withMethod(a);

        assertThatThrownBy(() -> builder.withMethod(a))
                .isInstanceOf(org.kekrop.model.ast.exception.KekropDuplicateException.class)
                .hasMessageContaining("duplicate method a in class com.example.MyClass");
    }

    @Test
    @DisplayName("MODEL-COLLECTIONS-8: a builder mutation never touches the shared empty singleton")
    void builderMutationLeavesSharedEmptySingletonUntouched() throws KekropStructureException {
        new KekropPlainClassBuilder().withQName("com.example.First").withMethod(method("a"));

        KekropPlainClass untouched =
                new KekropPlainClassBuilder().withQName("com.example.Second").build();

        assertThat(untouched.getDeclaredMethods()).isEmpty();
        assertThat(org.kekrop.model.ast.method.list.KekropMethodList.empty()).isEmpty();
    }
}
