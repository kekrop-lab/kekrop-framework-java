package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Pins DATABASE-ANNOTATION-7: exactly {@code @Table} and {@code @TableSuperclass} carry the
 * {@code @KekropTrigger} meta-annotation; {@code @Attribute}, {@code @Index} and the three hooks do not.
 * {@code @KekropTrigger} has {@code CLASS} retention, so reflection cannot see it: the class file's constant
 * pool is the observable evidence, as for {@code @Loggable} in kekrop-logger.
 */
@DisplayName("@KekropTrigger meta-annotation placement")
class TriggerAnnotationsTest {

    private static final String KEKROP_TRIGGER_DESCRIPTOR = "Lorg/kekrop/api/KekropTrigger;";

    @Test
    @DisplayName("@Table and @TableSuperclass are marked @KekropTrigger")
    void tableAndTableSuperclassAreBuildTimeTriggers() {
        assertThat(constantPoolText(Table.class)).contains(KEKROP_TRIGGER_DESCRIPTOR);
        assertThat(constantPoolText(TableSuperclass.class)).contains(KEKROP_TRIGGER_DESCRIPTOR);
    }

    @Test
    @DisplayName("@Attribute, @Index and the three hooks are not triggers")
    void attributeIndexAndHooksAreNotTriggers() {
        List<Class<? extends Annotation>> nonTriggers =
                List.of(
                        Attribute.class,
                        Index.class,
                        BeforeInsert.class,
                        BeforeUpdate.class,
                        BeforeDelete.class);

        assertThat(nonTriggers)
                .allSatisfy(type ->
                        assertThat(constantPoolText(type))
                                .as(type.getSimpleName())
                                .doesNotContain(KEKROP_TRIGGER_DESCRIPTOR));
    }

    private static String constantPoolText(Class<?> type) {
        String resourceName = type.getSimpleName() + ".class";
        try (InputStream in = type.getResourceAsStream(resourceName)) {
            assertThat(in).as(resourceName).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Failed to read class-file resource: " + resourceName, e);
        }
    }
}
