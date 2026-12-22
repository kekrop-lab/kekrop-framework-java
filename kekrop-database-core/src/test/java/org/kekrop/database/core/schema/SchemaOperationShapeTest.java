package org.kekrop.database.core.schema;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.database.ColumnType;
import org.kekrop.database.SchemaMode;
import org.kekrop.database.core.metadata.AttributeMeta;
import org.kekrop.database.core.metadata.IndexMeta;
import org.kekrop.database.core.metadata.TableMeta;

/**
 * Pins DATABASE-CORE-OPERATION-1 (the sealed {@link SchemaOperation} hierarchy of exactly fourteen records,
 * each rejecting a null component with {@link NullPointerException}) and DATABASE-CORE-OPERATION-6 (the
 * {@link IdColumnState} constants).
 */
@DisplayName("SchemaOperation shape and IdColumnState")
class SchemaOperationShapeTest {

    private static final AttributeMeta COLUMN =
            new AttributeMeta("name", ColumnType.STRING, 255, -1, -1, false, null);

    @Test
    @DisplayName("SchemaOperation is sealed and permits exactly the fourteen documented records")
    void isSealedWithExactlyFourteenRecordMembers() {
        Class<?>[] permitted = SchemaOperation.class.getPermittedSubclasses();

        assertThat(SchemaOperation.class.isSealed()).isTrue();
        assertThat(permitted)
                .extracting(Class::getSimpleName)
                .containsExactlyInAnyOrder(
                        "CreateTable",
                        "AddColumn",
                        "DropColumn",
                        "AlterColumnLength",
                        "AlterColumnNotNull",
                        "BackfillColumn",
                        "SetNotNull",
                        "BackfillGeneratedExternalId",
                        "BackfillGeneratedTimestamp",
                        "CreateIndex",
                        "DropIndex",
                        "AddForeignKey",
                        "DropForeignKey",
                        "DropTable");
        assertThat(permitted).allSatisfy(type -> assertThat(type.isRecord()).isTrue());
    }

    @Test
    @DisplayName(
            "every member rejects a null in any of its reference components with NullPointerException")
    void everyMemberRejectsANullComponent() throws ReflectiveOperationException {
        for (Class<?> type : SchemaOperation.class.getPermittedSubclasses()) {
            RecordComponent[] components = type.getRecordComponents();
            Class<?>[] parameterTypes =
                    java.util.Arrays.stream(components)
                            .map(RecordComponent::getType)
                            .toArray(Class<?>[]::new);
            Constructor<?> constructor = type.getDeclaredConstructor(parameterTypes);
            Object[] valid = validArguments(components);
            constructor.newInstance(valid);

            for (int i = 0; i < components.length; i++) {
                if (components[i].getType().isPrimitive()) {
                    continue;
                }
                Object[] withNull = valid.clone();
                withNull[i] = null;
                try {
                    constructor.newInstance(withNull);
                    org.assertj.core.api.Assertions.fail(
                            type.getSimpleName()
                                    + "."
                                    + components[i].getName()
                                    + " accepted null");
                } catch (InvocationTargetException e) {
                    assertThat(e.getCause())
                            .as(type.getSimpleName() + "." + components[i].getName())
                            .isInstanceOf(NullPointerException.class);
                }
            }
        }
    }

    @Test
    @DisplayName("IdColumnState has exactly the constants OK, MISSING and MALFORMED")
    void idColumnStateHasExactlyOkMissingAndMalformed() {
        assertThat(IdColumnState.class.isEnum()).isTrue();
        assertThat(IdColumnState.values())
                .containsExactly(IdColumnState.OK, IdColumnState.MISSING, IdColumnState.MALFORMED);
    }

    private static Object[] validArguments(RecordComponent[] components) {
        Object[] arguments = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            Class<?> type = components[i].getType();
            if (type == String.class) {
                arguments[i] = "t";
            } else if (type == AttributeMeta.class) {
                arguments[i] = COLUMN;
            } else if (type == TableMeta.class) {
                arguments[i] = new TableMeta("t", SchemaMode.MANAGED, List.of(), List.of());
            } else if (type == IndexMeta.class) {
                arguments[i] = new IndexMeta(List.of("name"), false, "");
            } else if (type == Object.class) {
                arguments[i] = "seed";
            } else if (type == boolean.class) {
                arguments[i] = true;
            } else {
                throw new IllegalStateException("unhandled record component type: " + type);
            }
        }
        return arguments;
    }
}
