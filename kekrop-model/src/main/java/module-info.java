/**
 * Kekrop structural model / AST tree.
 *
 * <p>Named JPMS module. Being a named module lifts the sealed-hierarchy scope from
 * "same package" to "same module", so the AST root interfaces
 * ({@code KekropStatement}/{@code KekropExpression}) can be sealed while this module keeps
 * its one-node-per-package layout. The descriptor exports every package that carries public
 * types, preserving the classpath accessibility the still-unnamed downstream modules
 * ({@code kekrop-bytecode}, {@code kekrop-engine}, {@code kekrop-maven-plugin}) rely on.
 *
 * <p>JetBrains annotations are compile-only (they carry no runtime dependency for consumers),
 * hence {@code requires static}. They are also {@code transitive}: {@code @NotNull}/{@code @Nullable}
 * appear in this module's exported API signatures, so without re-exporting them {@code -Xlint:exports}
 * flags every such signature ("not indirectly exported using 'requires transitive'"). {@code transitive}
 * keeps the dependency compile-only while making the annotation types reachable through the exported API.
 * This module publishes and consumes no services, and nothing reflects across the boundary, so there is
 * no {@code provides}/{@code uses}/{@code opens}.
 */
module org.kekrop.model {
    requires static transitive org.jetbrains.annotations;

    exports org.kekrop.model.ast.annotation;
    exports org.kekrop.model.ast.annotation.enumconstant;
    exports org.kekrop.model.ast.annotation.exception;
    exports org.kekrop.model.ast.annotation.map;
    exports org.kekrop.model.ast.annotation.parameter;
    exports org.kekrop.model.ast.annotation.parameter.map;
    exports org.kekrop.model.ast.class_;
    exports org.kekrop.model.ast.class_.annotation;
    exports org.kekrop.model.ast.class_.enum_;
    exports org.kekrop.model.ast.class_.enum_.list;
    exports org.kekrop.model.ast.class_.interface_;
    exports org.kekrop.model.ast.class_.list;
    exports org.kekrop.model.ast.class_.map;
    exports org.kekrop.model.ast.class_.plain;
    exports org.kekrop.model.ast.class_.record;
    exports org.kekrop.model.ast.exception;
    exports org.kekrop.model.ast.expression;
    exports org.kekrop.model.ast.expression.arrayaccess;
    exports org.kekrop.model.ast.expression.assignment;
    exports org.kekrop.model.ast.expression.binaryoperation;
    exports org.kekrop.model.ast.expression.cast;
    exports org.kekrop.model.ast.expression.conditional;
    exports org.kekrop.model.ast.expression.fieldaccessor;
    exports org.kekrop.model.ast.expression.instanceof_;
    exports org.kekrop.model.ast.expression.list;
    exports org.kekrop.model.ast.expression.literal.boolean_;
    exports org.kekrop.model.ast.expression.literal.char_;
    exports org.kekrop.model.ast.expression.literal.class_;
    exports org.kekrop.model.ast.expression.literal.double_;
    exports org.kekrop.model.ast.expression.literal.enum_;
    exports org.kekrop.model.ast.expression.literal.float_;
    exports org.kekrop.model.ast.expression.literal.int_;
    exports org.kekrop.model.ast.expression.literal.long_;
    exports org.kekrop.model.ast.expression.literal.null_;
    exports org.kekrop.model.ast.expression.literal.string_;
    exports org.kekrop.model.ast.expression.localvar;
    exports org.kekrop.model.ast.expression.methodinv;
    exports org.kekrop.model.ast.expression.methodparam;
    exports org.kekrop.model.ast.expression.methodref;
    exports org.kekrop.model.ast.expression.new_;
    exports org.kekrop.model.ast.expression.newarr;
    exports org.kekrop.model.ast.expression.operator;
    exports org.kekrop.model.ast.expression.staticclassref;
    exports org.kekrop.model.ast.expression.super_;
    exports org.kekrop.model.ast.expression.switch_;
    exports org.kekrop.model.ast.expression.this_;
    exports org.kekrop.model.ast.expression.unaryoperation;
    exports org.kekrop.model.ast.field;
    exports org.kekrop.model.ast.field.classfield;
    exports org.kekrop.model.ast.field.list;
    exports org.kekrop.model.ast.field.localvar;
    exports org.kekrop.model.ast.field.map;
    exports org.kekrop.model.ast.field.methodparam;
    exports org.kekrop.model.ast.field.recordcomponent;
    exports org.kekrop.model.ast.field.recordcomponent.list;
    exports org.kekrop.model.ast.method;
    exports org.kekrop.model.ast.method.annotationmethod;
    exports org.kekrop.model.ast.method.constructor;
    exports org.kekrop.model.ast.method.instanceinit;
    exports org.kekrop.model.ast.method.list;
    exports org.kekrop.model.ast.method.plain;
    exports org.kekrop.model.ast.method.staticinit;
    exports org.kekrop.model.ast.modifier;
    exports org.kekrop.model.ast.modifier.exception;
    exports org.kekrop.model.ast.modifier.list;
    exports org.kekrop.model.ast.module;
    exports org.kekrop.model.ast.module.descriptor;
    exports org.kekrop.model.ast.module.export;
    exports org.kekrop.model.ast.module.export.list;
    exports org.kekrop.model.ast.module.list;
    exports org.kekrop.model.ast.module.module;
    exports org.kekrop.model.ast.module.opening;
    exports org.kekrop.model.ast.module.opening.list;
    exports org.kekrop.model.ast.module.provision;
    exports org.kekrop.model.ast.module.provision.list;
    exports org.kekrop.model.ast.module.requirement;
    exports org.kekrop.model.ast.module.requirement.list;
    exports org.kekrop.model.ast.returntype;
    exports org.kekrop.model.ast.statement;
    exports org.kekrop.model.ast.statement.assert_;
    exports org.kekrop.model.ast.statement.block;
    exports org.kekrop.model.ast.statement.break_;
    exports org.kekrop.model.ast.statement.continue_;
    exports org.kekrop.model.ast.statement.do_;
    exports org.kekrop.model.ast.statement.empty;
    exports org.kekrop.model.ast.statement.enhancedfor;
    exports org.kekrop.model.ast.statement.exception;
    exports org.kekrop.model.ast.statement.for_;
    exports org.kekrop.model.ast.statement.if_;
    exports org.kekrop.model.ast.statement.labeled;
    exports org.kekrop.model.ast.statement.list;
    exports org.kekrop.model.ast.statement.return_;
    exports org.kekrop.model.ast.statement.superconstructorinvocation;
    exports org.kekrop.model.ast.statement.switch_;
    exports org.kekrop.model.ast.statement.synchronized_;
    exports org.kekrop.model.ast.statement.thisconstructorinvocation;
    exports org.kekrop.model.ast.statement.throw_;
    exports org.kekrop.model.ast.statement.try_;
    exports org.kekrop.model.ast.statement.try_.list;
    exports org.kekrop.model.ast.statement.unparsed;
    exports org.kekrop.model.ast.statement.variable.assignment;
    exports org.kekrop.model.ast.statement.variable.declaration;
    exports org.kekrop.model.ast.statement.variable.definition;
    exports org.kekrop.model.ast.statement.while_;
    exports org.kekrop.model.ast.statement.yield_;
    exports org.kekrop.model.ast.switch_;
    exports org.kekrop.model.ast.switch_.list;
    exports org.kekrop.model.ast.throwable;
    exports org.kekrop.model.ast.throwable.list;
    exports org.kekrop.model.ast.type;
    exports org.kekrop.model.ast.type.array;
    exports org.kekrop.model.ast.type.complex;
    exports org.kekrop.model.ast.type.exception;
    exports org.kekrop.model.ast.type.list;
    exports org.kekrop.model.ast.type.simple;
    exports org.kekrop.model.ast.type.variable;
    exports org.kekrop.model.ast.type.wildcard;
    exports org.kekrop.model.ast.typearg;
    exports org.kekrop.model.ast.typearg.list;
    exports org.kekrop.model.ast.typeparam;
    exports org.kekrop.model.ast.typeparam.list;
    exports org.kekrop.model.collection.list;
    exports org.kekrop.model.collection.map;
    exports org.kekrop.model.utils;
}
