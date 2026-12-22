package org.kekrop.model.arch;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.statement.KekropStatement;

@DisplayName("Sealed AST roots")
class SealedHierarchyTest {

    @Test
    @DisplayName(
            "MODEL-JPMS-5: KekropStatement and KekropExpression are sealed and permit only kekrop-model types")
    void sealedRootsPermitOnlyModelTypes() {
        for (Class<?> root : new Class<?>[] {KekropStatement.class, KekropExpression.class}) {
            assertThat(root.isSealed()).as(root.getSimpleName() + " is sealed").isTrue();

            for (Class<?> permitted : root.getPermittedSubclasses()) {
                assertThat(permitted.getPackageName())
                        .as(permitted + " permitted by " + root.getSimpleName())
                        .startsWith("org.kekrop.model.");
            }
        }
    }
}
