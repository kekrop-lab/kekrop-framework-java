package org.kekrop.bytecode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.classfile.ClassHierarchyResolver;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.bytecode.testing.BytecodeAssertions;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.list.KekropTypeList;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Specification for the contract of the class-hierarchy resolver on the write side: the stack maps of a generated
 * body are generated through the {@link ClassHierarchyResolver} of {@link WriteOptions}, a body that needs the
 * hierarchy while none was supplied is rejected with {@link BytecodeException}, and a body that does not need it is
 * written without one. A multi-catch handler is the body that needs it: its handler frame types the exception as
 * the common supertype of the caught types, which only the hierarchy can tell.
 */
@DisplayName("a generated body's stack maps use the supplied class-hierarchy resolver")
class GeneratedBodyHierarchyResolverTest {

    private static final String ISE = "java.lang.IllegalStateException";
    private static final String IAE = "java.lang.IllegalArgumentException";

    // BYTECODE-LOWERING-3
    @Test
    @DisplayName(
            "a multi-catch body without a resolver fails with BytecodeException, never a silent default")
    void bodyNeedingTheHierarchyWithoutAResolverIsRejected() {
        KekropPlainClass model = classWithMultiCatch("Hierarchy_missing");

        assertThatThrownBy(() -> new BytecodeMapper().write(model, WriteOptions.defaults()))
                .isInstanceOf(BytecodeException.class)
                .hasMessageContaining("Hierarchy_missing")
                .hasMessageContaining("ClassHierarchyResolver")
                .hasMessageContaining("no default resolver");
        // The facade overload that carries no options at all is the same case.
        assertThatThrownBy(() -> new BytecodeMapper().write(model))
                .isInstanceOf(BytecodeException.class);
    }

    // BYTECODE-LOWERING-3
    @Test
    @DisplayName("a multi-catch body is merged through the resolver that WriteOptions carries")
    void bodyNeedingTheHierarchyUsesTheSuppliedResolver() {
        KekropPlainClass model = classWithMultiCatch("Hierarchy_supplied");
        List<ClassDesc> asked = new ArrayList<>();
        ClassHierarchyResolver recording =
                classDesc -> {
                    asked.add(classDesc);
                    return ClassHierarchyResolver.defaultResolver().getClassInfo(classDesc);
                };

        byte[] bytes =
                new BytecodeMapper()
                        .write(model, WriteOptions.defaults().withHierarchyResolver(recording));

        BytecodeAssertions.assertValid(bytes);
        assertThat(asked)
                .as("the writer asked the supplied resolver about the caught types")
                .extracting(ClassDesc::displayName)
                .contains("IllegalStateException", "IllegalArgumentException");
    }

    // BYTECODE-LOWERING-3
    @Test
    @DisplayName("a body that merges no types needs no resolver and is written without one")
    void bodyNotNeedingTheHierarchyIsWrittenWithoutAResolver() {
        KekropStatement singleCatch =
                new TryStatementBuilder()
                        .withTryBlock(block(throwNew(ISE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(ISE)),
                                "e",
                                block(returnOf(intLiteral(1))))
                        .build();

        byte[] bytes = new BytecodeMapper().write(classWith("Hierarchy_none", singleCatch));

        BytecodeAssertions.assertValid(bytes);
    }

    private static KekropPlainClass classWithMultiCatch(String simpleName) {
        KekropStatement multiCatch =
                new TryStatementBuilder()
                        .withTryBlock(block(throwNew(IAE)))
                        .withCatchClause(
                                KekropTypeList.of(complex(ISE), complex(IAE)),
                                "e",
                                block(returnOf(intLiteral(2))))
                        .build();
        return classWith(simpleName, multiCatch);
    }

    private static KekropPlainClass classWith(String simpleName, KekropStatement body) {
        String binaryName = "org.kekrop.bytecode.generated." + simpleName;
        KekropPlainMethodBuilder method =
                new KekropPlainMethodBuilder(
                                "run",
                                new KekropReturnTypeBuilder(
                                                new KekropSimpleTypeBuilder()
                                                        .withType(SimpleTypeEnum.INT)
                                                        .build())
                                        .build())
                        .withOwnClass(new KekropPlainClassBuilder().withQName(binaryName).build())
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withModifier(KekropModifier.STATIC)
                        .withStatement(body);
        return new KekropPlainClassBuilder()
                .withQName(binaryName)
                .withAccessLevel(AccessLevel.PUBLIC)
                .withMethod(method.build())
                .build();
    }

    private static KekropStatement block(KekropStatement... statements) {
        BlockStatementBuilder builder = new BlockStatementBuilder();
        for (KekropStatement statement : statements) {
            builder.withStatement(statement);
        }
        return builder.build();
    }

    private static KekropStatement throwNew(String exceptionQName) {
        KekropExpression newException =
                new NewExpressionBuilder().withType(complex(exceptionQName)).build();
        return new ThrowStatementBuilder().withExpression(newException).build();
    }

    private static KekropStatement returnOf(KekropExpression value) {
        return new ReturnStatementBuilder().withExpression(value).build();
    }

    private static KekropExpression intLiteral(int value) {
        return new IntLiteralExpressionBuilder().withValue(value).build();
    }

    private static KekropComplexType complex(String qName) {
        return new KekropComplexTypeBuilder().withQName(qName).build();
    }
}
