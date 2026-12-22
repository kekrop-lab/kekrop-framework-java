package org.kekrop.web.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.MethodRefEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Structure oracle: no class of {@code kekrop-web-core}, main or test, calls the canonical constructor of
 * {@code KekropWebConfig} except the builder itself and the config package's own validation test, so a new
 * component edits only the record, its loader and its descriptor.
 *
 * <p>Pins {@code WEB-CORE-CONFIG-16}, {@code WEB-CORE-CONFIG-17}.
 */
@DisplayName("KekropWebConfig canonical constructor callers")
class ConfigConstructorCallersStructureTest {

    private static final String CONFIG = "org/kekrop/web/core/config/KekropWebConfig";
    private static final String VALIDATION_TEST = "org/kekrop/web/core/config/KekropWebConfigTest";

    private static boolean allowed(@NotNull String caller) {
        return caller.equals(CONFIG)
                || caller.startsWith(CONFIG + "$Builder")
                || caller.equals(VALIDATION_TEST)
                || caller.startsWith(VALIDATION_TEST + "$");
    }

    private static @NotNull Path testClassesDirectory() {
        try {
            return Path.of(
                    ClassFiles.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static @NotNull List<Path> classFiles(@NotNull Path root) {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(path -> path.toString().endsWith(".class")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    @DisplayName("only the builder and the validation test name KekropWebConfig.<init>")
    void onlyTheBuilderAndTheValidationTestCallTheCanonicalConstructor() throws IOException {
        List<Path> files = new ArrayList<>(classFiles(ClassFiles.mainClassesDirectory()));
        files.addAll(classFiles(testClassesDirectory()));
        List<String> callers = new ArrayList<>();

        for (Path classFile : files) {
            ClassModel model = ClassFile.of().parse(Files.readAllBytes(classFile));
            String caller = model.thisClass().asInternalName();
            for (PoolEntry entry : model.constantPool()) {
                if (entry instanceof MethodRefEntry ref
                        && ref.owner().asInternalName().equals(CONFIG)
                        && ref.name().stringValue().equals("<init>")
                        && !allowed(caller)) {
                    callers.add(caller);
                    break;
                }
            }
        }

        assertThat(files.size()).as("class files scanned").isGreaterThan(100);
        assertThat(callers).as("classes calling new KekropWebConfig(...)").isEmpty();
    }
}
