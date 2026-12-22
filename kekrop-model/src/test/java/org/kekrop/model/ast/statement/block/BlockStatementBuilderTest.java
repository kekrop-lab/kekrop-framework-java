package org.kekrop.model.ast.statement.block;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.ast.statement.empty.EmptyStatementBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;

@DisplayName("BlockStatementBuilder Tests")
class BlockStatementBuilderTest {

    @Test
    @DisplayName("Should build an empty block")
    void shouldBuildEmpty() {
        BlockStatement block = new BlockStatementBuilder().build();

        assertThat(block.getStatements()).isEmpty();
    }

    @Test
    @DisplayName("Should build a block carrying its statements")
    void shouldBuildWithStatements() {
        BlockStatement block =
                new BlockStatementBuilder()
                        .withStatement(new EmptyStatementBuilder().build())
                        .withStatement(new EmptyStatementBuilder().build())
                        .build();

        assertThat(block.getStatements().size()).isEqualTo(2);
    }

    @Test
    @DisplayName("Should seal the statements against a downcast-and-mutate")
    void shouldSealStatements() {
        BlockStatement block =
                new BlockStatementBuilder()
                        .withStatement(new EmptyStatementBuilder().build())
                        .build();

        KekropStatementList statements = (KekropStatementList) block.getStatements();

        assertThat(statements.isReadOnly()).isTrue();
        assertThatThrownBy(() -> statements.add(new EmptyStatementBuilder().build()))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("immutable");
    }

    @Test
    @DisplayName("Should not let continued builder use mutate an already-built block")
    void shouldNotLeakBuilderState() {
        BlockStatementBuilder builder =
                new BlockStatementBuilder().withStatement(new EmptyStatementBuilder().build());

        BlockStatement first = builder.build();
        builder.withStatement(new EmptyStatementBuilder().build());

        assertThat(first.getStatements().size()).isEqualTo(1);
    }
}
