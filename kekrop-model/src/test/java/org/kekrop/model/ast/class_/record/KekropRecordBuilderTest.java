package org.kekrop.model.ast.class_.record;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.exception.KekropDuplicateException;
import org.kekrop.model.ast.exception.KekropStructureException;
import org.kekrop.model.ast.field.classfield.KekropClassField;
import org.kekrop.model.ast.field.classfield.KekropClassFieldBuilder;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponent;
import org.kekrop.model.ast.field.recordcomponent.KekropRecordComponentBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructor;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializer;
import org.kekrop.model.ast.method.staticinit.KekropStaticInitializerBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.statement.unparsed.UnparsedStatementBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

@DisplayName("KekropRecordBuilder Tests")
class KekropRecordBuilderTest {

    // Pins MODEL-MODIFIERS-1
    @Test
    @DisplayName("Should build a record and make it implicitly final")
    void shouldBuildImplicitlyFinal() {
        KekropRecord record = new KekropRecordBuilder("com.example.Point").build();

        assertThat(record.getType().getName()).isEqualTo("com.example.Point");
        assertThat(record.getModifierList().contains(KekropModifier.FINAL)).isTrue();
    }

    @Test
    @DisplayName("Should build a record implementing an interface")
    void shouldBuildWithInterface() {
        KekropRecord record =
                new KekropRecordBuilder("com.example.Point")
                        .withInterface(
                                new KekropComplexTypeBuilder()
                                        .withQName("java.io.Serializable")
                                        .build())
                        .build();

        assertThat(record.getInterfaceList().size()).isEqualTo(1);
    }

    @Test
    @DisplayName("Should throw when the qualified name is never set")
    void shouldRejectMissingQName() {
        assertThatThrownBy(() -> new KekropRecordBuilder().build())
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("Record must have a qname");
    }

    // --- Constructor / static initializer / static field ---------------------------------

    private static KekropClass<?> owner() {
        return new KekropPlainClassBuilder().withQName("com.example.Point").build();
    }

    private static KekropConstructor opaqueConstructor() {
        return new KekropConstructorBuilder()
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(new UnparsedStatementBuilder().build())
                .withOwnClass(owner())
                .build();
    }

    // Pins MODEL-RECORDS-3
    @Test
    @DisplayName("Should build a record carrying its canonical constructor")
    void shouldBuildWithConstructor() {
        KekropRecord record =
                new KekropRecordBuilder("com.example.Point")
                        .withConstructor(opaqueConstructor())
                        .build();

        assertThat(record.getConstructorList()).hasSize(1);
    }

    // Pins MODEL-RECORDS-3
    @Test
    @DisplayName("withConstructor rejects a duplicate constructor")
    void withConstructorRejectsDuplicate() {
        KekropRecordBuilder builder =
                new KekropRecordBuilder("com.example.Point").withConstructor(opaqueConstructor());

        assertThatThrownBy(() -> builder.withConstructor(opaqueConstructor()))
                .isInstanceOf(KekropDuplicateException.class);
    }

    // Pins MODEL-RECORDS-3
    @Test
    @DisplayName("Should build a record carrying a static initializer")
    void shouldBuildWithStaticInitializer() {
        KekropStaticInitializer staticInitializer =
                new KekropStaticInitializerBuilder()
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new UnparsedStatementBuilder().build())
                        .withOwnClass(owner())
                        .build();

        KekropRecord record =
                new KekropRecordBuilder("com.example.Point")
                        .withStaticInitializer(staticInitializer)
                        .build();

        assertThat(record.getStaticInitializerList()).hasSize(1);
    }

    // Pins MODEL-RECORDS-4
    @Test
    @DisplayName("Should build a record carrying an extra static field")
    void shouldBuildWithStaticField() {
        KekropClassField staticField =
                new KekropClassFieldBuilder("COUNT", intType())
                        .withModifier(KekropModifier.STATIC)
                        .build();

        KekropRecord record =
                new KekropRecordBuilder("com.example.Point").withStaticField(staticField).build();

        assertThat(record.getStaticFieldMap().size()).isEqualTo(1);
        assertThat(record.getStaticFieldMap().get("COUNT")).isEqualTo(staticField);
    }

    // Pins MODEL-RECORDS-7
    @Test
    @DisplayName(
            "withStaticField rejects JLS 8.10.3: a record cannot declare an extra instance field")
    void withStaticFieldRejectsInstanceField() {
        KekropClassField instanceField = new KekropClassFieldBuilder("extra", intType()).build();
        KekropRecordBuilder builder = new KekropRecordBuilder("com.example.Point");

        assertThatThrownBy(() -> builder.withStaticField(instanceField))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("instance field");
    }

    // Pins MODEL-RECORDS-4
    @Test
    @DisplayName("withStaticField rejects a duplicate static field name")
    void withStaticFieldRejectsDuplicate() {
        KekropRecordBuilder builder =
                new KekropRecordBuilder("com.example.Point")
                        .withStaticField(
                                new KekropClassFieldBuilder("COUNT", intType())
                                        .withModifier(KekropModifier.STATIC)
                                        .build());

        assertThatThrownBy(() ->
                        builder.withStaticField(
                                new KekropClassFieldBuilder("COUNT", intType())
                                        .withModifier(KekropModifier.STATIC)
                                        .build()))
                .isInstanceOf(KekropDuplicateException.class);
    }

    // --- Component/static-field name collision, both orders --

    // Pins MODEL-RECORDS-8
    @Test
    @DisplayName("withStaticField rejects a name already held by a record component")
    void withStaticFieldRejectsNameAlreadyHeldByComponent() {
        KekropRecordBuilder builder =
                new KekropRecordBuilder("com.example.Point")
                        .withRecordComponent(
                                new KekropRecordComponentBuilder("x", intType()).build());

        assertThatThrownBy(() ->
                        builder.withStaticField(
                                new KekropClassFieldBuilder("x", intType())
                                        .withModifier(KekropModifier.STATIC)
                                        .build()))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("x")
                .hasMessageContaining("component");
    }

    // Pins MODEL-RECORDS-8
    @Test
    @DisplayName("withRecordComponent rejects a name already held by a static field")
    void withRecordComponentRejectsNameAlreadyHeldByStaticField() {
        KekropRecordBuilder builder =
                new KekropRecordBuilder("com.example.Point")
                        .withStaticField(
                                new KekropClassFieldBuilder("x", intType())
                                        .withModifier(KekropModifier.STATIC)
                                        .build());

        assertThatThrownBy(() ->
                        builder.withRecordComponent(
                                new KekropRecordComponentBuilder("x", intType()).build()))
                .isInstanceOf(KekropStructureException.class)
                .hasMessageContaining("x")
                .hasMessageContaining("static field");
    }

    // --- Type parameters: mirrors KekropPlainClassBuilder ------------------

    private static org.kekrop.model.ast.typeparam.KekropTypeParameter typeParameter(String name) {
        return new org.kekrop.model.ast.typeparam.KekropTypeParameterBuilder()
                .withName(name)
                .build();
    }

    // Pins MODEL-RECORDS-5
    @Test
    @DisplayName("Should build a generic record carrying its own type parameter")
    void shouldBuildWithTypeParameter() {
        KekropRecord record =
                new KekropRecordBuilder("com.example.Box")
                        .withTypeParameter(typeParameter("T"))
                        .build();

        assertThat(record.getTypeParameterList()).hasSize(1);
        assertThat(record.getTypeParameterList().get(0).getName()).isEqualTo("T");
    }

    // Pins MODEL-RECORDS-5
    @Test
    @DisplayName("withTypeParameter rejects a duplicate name")
    void withTypeParameterRejectsDuplicate() {
        KekropRecordBuilder builder =
                new KekropRecordBuilder("com.example.Box").withTypeParameter(typeParameter("T"));

        assertThatThrownBy(() -> builder.withTypeParameter(typeParameter("T")))
                .isInstanceOf(KekropDuplicateException.class);
    }

    // --- Mutation flag: every mutator this class adds on top of KekropClassBuilder ------

    private static KekropType intType() {
        return new KekropComplexTypeBuilder().withQName("java.lang.Integer").build();
    }

    // Pins MODEL-MUTATION-7
    @Test
    @DisplayName("The copy constructor from an existing KekropRecord does not mark mutated")
    void copyConstructorDoesNotMarkMutated() throws KekropStructureException {
        KekropRecord original = new KekropRecordBuilder("com.example.Point").build();

        assertThat(new KekropRecordBuilder(original).isMutated()).isFalse();
    }

    // Pins MODEL-MUTATION-5
    @Test
    @DisplayName("withRecordComponent flips the mutation flag")
    void withRecordComponentFlipsMutationFlag() throws KekropStructureException {
        KekropRecordBuilder builder = new KekropRecordBuilder("com.example.Point");
        assertThat(builder.isMutated()).isFalse();

        KekropRecordComponent component = new KekropRecordComponentBuilder("x", intType()).build();
        builder.withRecordComponent(component);

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-5
    @Test
    @DisplayName("withInterface flips the mutation flag")
    void withInterfaceFlipsMutationFlag() throws KekropStructureException {
        KekropRecordBuilder builder = new KekropRecordBuilder("com.example.Point");
        assertThat(builder.isMutated()).isFalse();

        builder.withInterface(
                new KekropComplexTypeBuilder().withQName("java.io.Serializable").build());

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-5
    @Test
    @DisplayName("withConstructor flips the mutation flag")
    void withConstructorFlipsMutationFlag() {
        KekropRecordBuilder builder = new KekropRecordBuilder("com.example.Point");
        assertThat(builder.isMutated()).isFalse();

        builder.withConstructor(opaqueConstructor());

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-5
    @Test
    @DisplayName("withStaticInitializer flips the mutation flag")
    void withStaticInitializerFlipsMutationFlag() {
        KekropRecordBuilder builder = new KekropRecordBuilder("com.example.Point");
        assertThat(builder.isMutated()).isFalse();

        builder.withStaticInitializer(
                new KekropStaticInitializerBuilder()
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new UnparsedStatementBuilder().build())
                        .withOwnClass(owner())
                        .build());

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-5
    @Test
    @DisplayName("withStaticField flips the mutation flag")
    void withStaticFieldFlipsMutationFlag() {
        KekropRecordBuilder builder = new KekropRecordBuilder("com.example.Point");
        assertThat(builder.isMutated()).isFalse();

        builder.withStaticField(
                new KekropClassFieldBuilder("COUNT", intType())
                        .withModifier(KekropModifier.STATIC)
                        .build());

        assertThat(builder.isMutated()).isTrue();
    }

    // Pins MODEL-MUTATION-5
    @Test
    @DisplayName("withTypeParameter flips the mutation flag")
    void withTypeParameterFlipsMutationFlag() {
        KekropRecordBuilder builder = new KekropRecordBuilder("com.example.Box");
        assertThat(builder.isMutated()).isFalse();

        builder.withTypeParameter(typeParameter("T"));

        assertThat(builder.isMutated()).isTrue();
    }

    @Test
    @DisplayName(
            "MODEL-RECORDS-8: withRecordComponent rejects a duplicate component name with KekropDuplicateException")
    void withRecordComponentRejectsDuplicateComponentName() {
        KekropRecordBuilder builder =
                new KekropRecordBuilder("com.example.Point")
                        .withRecordComponent(
                                new KekropRecordComponentBuilder("x", intType()).build());

        assertThatThrownBy(() ->
                        builder.withRecordComponent(
                                new KekropRecordComponentBuilder("x", intType()).build()))
                .isInstanceOf(KekropDuplicateException.class);
    }
}
