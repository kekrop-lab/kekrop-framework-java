package org.kekrop.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Pins DATABASE-EVOLUTION-5: the shape of {@link SchemaChange}. */
@DisplayName("SchemaChange contract")
class SchemaChangeContractTest {

    @Test
    @DisplayName("is a public interface in org.kekrop.database")
    void isAPublicInterface() {
        assertThat(SchemaChange.class.getName()).isEqualTo("org.kekrop.database.SchemaChange");
        assertThat(SchemaChange.class.isInterface()).isTrue();
        assertThat(Modifier.isPublic(SchemaChange.class.getModifiers())).isTrue();
    }

    @Test
    @DisplayName("declares the single method void apply(Connection) throws SQLException")
    void declaresExactlyApplyThatThrowsSqlException() throws NoSuchMethodException {
        Method[] declared = SchemaChange.class.getDeclaredMethods();
        Method apply = SchemaChange.class.getDeclaredMethod("apply", Connection.class);

        assertThat(Arrays.stream(declared).map(Method::getName)).containsExactly("apply");
        assertThat(apply.getReturnType()).isEqualTo(void.class);
        assertThat(apply.getExceptionTypes()).containsExactly(SQLException.class);
    }
}
