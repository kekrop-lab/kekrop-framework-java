package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassHierarchyResolver;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.write.ConstructorResolver;
import org.kekrop.bytecode.write.ExternalCallResolver;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;

/**
 * {@link WriteOptions}: the single record of the optional inputs of {@code write(model, WriteOptions)}
 * (BYTECODE-FACADE-7).
 */
@DisplayName("WriteOptions carries the optional write inputs with their documented defaults")
class WriteOptionsTest {

    // Pins BYTECODE-FACADE-7.
    @Test
    @DisplayName(
            "defaults: no bytes, empty remap, fail-fast calls, permissive constructors, no hierarchy resolver")
    void defaultsAreTheDocumentedOnes() {
        WriteOptions options = WriteOptions.defaults();

        assertThat(options.originalBytes()).isNull();
        assertThat(options.opaqueSourceRemap()).isEmpty();
        assertThat(options.externalCallResolver()).isSameAs(ExternalCallResolver.FAIL_FAST);
        assertThat(options.constructorResolver()).isSameAs(ConstructorResolver.PERMISSIVE);
        assertThat(options.hierarchyResolver()).as("no fallback resolver is invented").isNull();
    }

    // Pins BYTECODE-FACADE-7.
    @Test
    @DisplayName("withers set one input and keep the rest; the remap is copied")
    void withersKeepTheRest() {
        byte[] bytes = {1, 2, 3};
        Map<String, String> remap = new HashMap<>(Map.of("a()V", "b()V"));
        ClassHierarchyResolver hierarchy = ClassHierarchyResolver.defaultResolver();

        WriteOptions options =
                WriteOptions.ofOriginalBytes(bytes)
                        .withOpaqueSourceRemap(remap)
                        .withHierarchyResolver(hierarchy);
        remap.clear();

        assertThat(options.originalBytes()).isSameAs(bytes);
        assertThat(options.opaqueSourceRemap()).containsEntry("a()V", "b()V");
        assertThat(options.hierarchyResolver()).isSameAs(hierarchy);
        assertThat(options.externalCallResolver()).isSameAs(ExternalCallResolver.FAIL_FAST);
    }

    // Pins BYTECODE-FACADE-7.
    @Test
    @DisplayName("a null remap or resolver is rejected at construction")
    void nullsAreRejected() {
        // The nulls come from suppliers on purpose: the contract under test is the runtime
        // rejection of a null
        // that the @NotNull parameters forbid, so the null must not be a compile-time-visible
        // literal.
        Supplier<Map<String, String>> missingRemap = () -> null;
        Supplier<ExternalCallResolver> missingResolver = () -> null;
        assertThatThrownBy(() ->
                        new WriteOptions(
                                null,
                                missingRemap.get(),
                                ExternalCallResolver.FAIL_FAST,
                                ConstructorResolver.PERMISSIVE,
                                null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() ->
                        WriteOptions.defaults().withExternalCallResolver(missingResolver.get()))
                .isInstanceOf(NullPointerException.class);
    }

    // Pins BYTECODE-FACADE-7.
    @Test
    @DisplayName("write(model, defaults) writes a fully generated class like write(model)")
    void writeWithDefaultsEqualsPlainWrite() {
        BytecodeMapper mapper = new BytecodeMapper();
        var model = new KekropPlainClassBuilder("com.example.Plain").build();

        assertThat(mapper.write(model, WriteOptions.defaults())).isEqualTo(mapper.write(model));
    }
}
