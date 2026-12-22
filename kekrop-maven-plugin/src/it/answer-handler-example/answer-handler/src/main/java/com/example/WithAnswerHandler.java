package com.example;

import java.lang.annotation.Annotation;

import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

public final class WithAnswerHandler implements Handler {

    @Override
    public Class<? extends Annotation> handles() {
        return WithAnswer.class;                    // the one annotation this handler owns
    }

    @Override
    public void handle(Context ctx) {
        // Builds:  public int answer() { return 42; }
        var intType = new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.INT).build();
        var answer = new KekropPlainMethodBuilder("answer", new KekropReturnTypeBuilder(intType).build())
                .withOwnClass(ctx.currentClass())
                .withAccessLevel(AccessLevel.PUBLIC)
                .withStatement(new ReturnStatementBuilder()
                        .withExpression(new IntLiteralExpressionBuilder().withValue(42).build())
                        .build())
                .build();
        ((KekropPlainClassBuilder) ctx.editClass()).withMethod(answer);   // changing the class marks it changed
    }
}
