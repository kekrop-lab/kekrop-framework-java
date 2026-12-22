package org.kekrop.model.ast.class_;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.KekropAnnotationBuilder;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.module.descriptor.KekropModuleDescriptorBuilder;
import org.kekrop.model.ast.module.module.KekropModule;
import org.kekrop.model.ast.module.module.KekropModuleBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Exhaustive per-mutator coverage of {@link KekropClassBuilder}'s mutation flag: every
 * base-class mutator flips {@link KekropClassBuilder#isMutated()} from {@code false} to {@code true},
 * and no constructor — including the copy constructor from an existing {@link KekropClass} — does.
 * Exercised through the concrete {@link KekropPlainClassBuilder}, since every mutator tested here is
 * inherited verbatim, unmodified, by every concrete subclass (the subclasses' own additional mutators
 * are covered by their own test classes).
 */
@DisplayName("KekropClassBuilder mutation flag")
class KekropClassBuilderMutationFlagTest {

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

    // Pins MODEL-MUTATION-7
    @Test
    @DisplayName("A freshly constructed no-arg builder is not mutated")
    void noArgConstructorDoesNotMarkMutated() {
        assertThat(new KekropPlainClassBuilder().isMutated()).isFalse();
    }

    // Pins MODEL-MUTATION-7
    @Test
    @DisplayName("A freshly constructed qName builder is not mutated")
    void nameConstructorDoesNotMarkMutated() throws KekropStructureException {
        assertThat(new KekropPlainClassBuilder("com.example.MyClass").isMutated()).isFalse();
    }

    // Pins MODEL-MUTATION-7
    @Test
    @DisplayName("The copy constructor from an existing model does not mark mutated")
    void copyConstructorDoesNotMarkMutated() throws KekropStructureException {
        KekropPlainClass original = new KekropPlainClassBuilder("com.example.MyClass").build();

        assertThat(new KekropPlainClassBuilder(original).isMutated()).isFalse();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withQName flips the flag")
    void withQNameFlipsFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder();
        assertThat(builder.isMutated()).isFalse();

        builder.withQName("com.example.MyClass");

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withAccessLevel flips the flag")
    void withAccessLevelFlipsFlag() throws KekropStructureException {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        builder.withAccessLevel(AccessLevel.PUBLIC);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withModifier flips the flag")
    void withModifierFlipsFlag() throws Exception {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        builder.withModifier(KekropModifier.ABSTRACT);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withMethod flips the flag")
    void withMethodFlipsFlag() throws Exception {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        builder.withMethod(method("a"));

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName(
            "withoutMethod flips the flag, isolated from the withMethod call that seeded the fixture")
    void withoutMethodFlipsFlag() throws Exception {
        KekropPlainMethod a = method("a");
        KekropPlainClass withMethod =
                new KekropPlainClassBuilder("com.example.MyClass").withMethod(a).build();

        // Copy-construct from the already-built model, so isMutated() starts false — isolates
        // withoutMethod's own effect from the withMethod call that produced this fixture.
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder(withMethod);
        assertThat(builder.isMutated()).isFalse();

        builder.withoutMethod(a);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withAnnotation flips the flag")
    void withAnnotationFlipsFlag() throws Exception {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        KekropComplexType annotationType =
                new KekropComplexTypeBuilder().withQName("com.example.Ann").build();
        KekropAnnotation annotation = new KekropAnnotationBuilder(annotationType).build();
        builder.withAnnotation(annotation);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withDeclaringClass flips the flag")
    void withDeclaringClassFlipsFlag() throws Exception {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.Inner");
        assertThat(builder.isMutated()).isFalse();

        KekropPlainClass outer = new KekropPlainClassBuilder("com.example.Outer").build();
        builder.withDeclaringClass(outer);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withNestedClass flips the flag")
    void withNestedClassFlipsFlag() throws Exception {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.Outer");
        assertThat(builder.isMutated()).isFalse();

        KekropPlainClass nested = new KekropPlainClassBuilder("com.example.Outer$Inner").build();
        builder.withNestedClass(nested);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withModule flips the flag")
    void withModuleFlipsFlag() throws Exception {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.MyClass");
        assertThat(builder.isMutated()).isFalse();

        KekropModule module =
                new KekropModuleBuilder()
                        .withName("com.example")
                        .withDescriptor(new KekropModuleDescriptorBuilder().build())
                        .build();
        builder.withModule(module);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-2
    @Test
    @DisplayName("withPermittedSubclass(KekropComplexType) flips the flag")
    void withPermittedSubclassTypeFlipsFlag() throws Exception {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.SealedClass");
        assertThat(builder.isMutated()).isFalse();

        builder.withPermittedSubclass(
                new KekropComplexTypeBuilder().withQName("com.example.Sub").build());

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-6
    @Test
    @DisplayName("withPermittedSubclass(String) flips the flag via delegation")
    void withPermittedSubclassStringFlipsFlag() throws Exception {
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder("com.example.SealedClass");
        assertThat(builder.isMutated()).isFalse();

        builder.withPermittedSubclass("com.example.Sub");

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-9
    @Test
    @DisplayName(
            "calling a mutator with the value a field already held still marks mutated (deliberate — not a value-level dirty check)")
    void mutatorCallWithAlreadyHeldValueStillFlipsFlag() throws Exception {
        KekropPlainClass original =
                new KekropPlainClassBuilder("com.example.MyClass")
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .build();

        // Copy-construct from the already-built model, so isMutated() starts false, and the field
        // being
        // re-set below already holds exactly the value passed in.
        KekropPlainClassBuilder builder = new KekropPlainClassBuilder(original);
        assertThat(builder.isMutated()).isFalse();
        assertThat(builder.getModifierList().getAccessLevel()).isEqualTo(AccessLevel.PUBLIC);

        builder.withAccessLevel(AccessLevel.PUBLIC);

        assertThat(builder.isMutated())
                .as(
                        "markMutated() is unconditional — it records \"a mutator was called\", not \"a value differs\"")
                .isTrue();
    }
}
