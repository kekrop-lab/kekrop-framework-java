package org.kekrop.database.handler.changelog;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.cast.CastExpressionBuilder;
import org.kekrop.model.ast.expression.literal.boolean_.BooleanLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.enum_.EnumLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.long_.LongLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.null_.NullExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.newarr.NewArrayExpressionBuilder;
import org.kekrop.model.ast.method.constructor.KekropConstructorBuilder;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.returntype.KekropReturnType;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.superconstructorinvocation.SuperConstructorInvocationBuilder;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

/**
 * Bakes one {@code ChangeLogRegistrar} implementation per database — the
 * change-log sibling of {@code TableHandler}'s own per-entity {@code <Entity>KekropRegistrar}
 * ({@code org.kekrop.database.handler.TableHandler.generateEntityRegistrar}), reusing the identical
 * "reference every runtime type by qualified-name string only, never a compile dependency" idiom (no
 * main-sources dependency on {@code kekrop-database-core}).
 * <p>
 * <b>Unlike the per-entity registrar, this class knows every database up front</b> — {@link
 * SchemaChangeLogGenerator#generateAll} lists the WHOLE {@code kekrop/schema-changes/} tree in one call,
 * so (unlike {@code generateEntityRegistrar}'s own documented "no once-per-run hook" problem, which forced
 * a per-entity design) there is no run-order constraint on this class's own qualified names: each database
 * gets ONE fixed, predictable class, {@code org.kekrop.database.generated.changelog.ChangeLog_<sanitized
 * database name>}.
 */
final class SchemaChangeLogCodegen {

    private static final String GENERATED_PACKAGE = "org.kekrop.database.generated.changelog";

    private static final KekropComplexType STRING_TYPE = qName("java.lang.String");
    private static final KekropComplexType CLASS_TYPE = qName("java.lang.Class");
    private static final KekropComplexType OBJECT_TYPE = qName("java.lang.Object");
    private static final KekropComplexType LIST_TYPE = qName("java.util.List");
    private static final KekropComplexType LONG_WRAPPER_TYPE = qName("java.lang.Long");
    private static final KekropComplexType INTEGER_WRAPPER_TYPE = qName("java.lang.Integer");
    private static final KekropComplexType BOOLEAN_WRAPPER_TYPE = qName("java.lang.Boolean");
    private static final KekropComplexType UUID_TYPE = qName("java.util.UUID");
    private static final KekropComplexType GENERATED_SUPPORT_TYPE =
            qName("org.kekrop.database.core.metadata.GeneratedSupport");
    private static final KekropComplexType COLUMN_TYPE_TYPE =
            qName("org.kekrop.database.ColumnType");
    private static final KekropComplexType ATTRIBUTE_META_TYPE =
            qName("org.kekrop.database.core.metadata.AttributeMeta");
    private static final KekropComplexType CHANGE_LOG_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLog");
    private static final KekropComplexType CHANGE_LOG_RELEASE_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogRelease");
    private static final KekropComplexType CHANGE_LOG_ENTRY_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogEntry");
    private static final KekropComplexType CHANGE_LOG_OPERATION_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation");
    private static final KekropComplexType FILL_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$Fill");
    private static final KekropComplexType CHANGE_LOG_ENTRY_DECLARATIVE_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogEntry$Declarative");
    private static final KekropComplexType CHANGE_LOG_ENTRY_JAVA_CLASS_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogEntry$JavaClassEntry");
    private static final KekropComplexType AFFECTED_COLUMN_TYPE =
            qName(
                    "org.kekrop.database.core.changelog.ChangeLogEntry$JavaClassEntry$AffectedColumn");
    private static final KekropComplexType RENAME_COLUMN_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$RenameColumn");
    private static final KekropComplexType RENAME_TABLE_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$RenameTable");
    private static final KekropComplexType DROP_COLUMN_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$DropColumn");
    private static final KekropComplexType DROP_TABLE_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$DropTable");
    private static final KekropComplexType ADD_COLUMN_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$AddColumn");
    private static final KekropComplexType CHANGE_TYPE_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$ChangeType");
    private static final KekropComplexType FILL_CONSTANT_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$Fill$Constant");
    private static final KekropComplexType FILL_RANDOM_UUID_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogOperation$Fill$RandomUuid");
    private static final KekropComplexType CHANGE_LOG_REGISTRAR_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogRegistrar");
    private static final KekropComplexType CHANGE_LOG_REGISTRY_TYPE =
            qName("org.kekrop.database.core.changelog.ChangeLogRegistry");

    private static final KekropSimpleType VOID_SIMPLE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.VOID).build();
    private static final KekropSimpleType LONG_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.LONG).build();
    private static final KekropSimpleType INT_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.INT).build();
    private static final KekropSimpleType BOOLEAN_PRIMITIVE_TYPE =
            new KekropSimpleTypeBuilder().withType(KekropSimpleType.SimpleTypeEnum.BOOLEAN).build();
    private static final KekropReturnType VOID_RETURN_TYPE =
            new KekropReturnTypeBuilder(VOID_SIMPLE_TYPE).build();
    private static final KekropReturnType LIST_RETURN_TYPE =
            new KekropReturnTypeBuilder(LIST_TYPE).build();
    private static final KekropReturnType LONG_WRAPPER_RETURN_TYPE =
            new KekropReturnTypeBuilder(LONG_WRAPPER_TYPE).build();
    private static final org.kekrop.model.ast.type.array.KekropArrayType OBJECT_ARRAY_TYPE =
            new org.kekrop.model.ast.type.array.KekropArrayTypeBuilder()
                    .withType(OBJECT_TYPE)
                    .build();

    private SchemaChangeLogCodegen() {}

    /**
     * Generates and registers {@code database}'s own {@code ChangeLogRegistrar} implementation.
     *
     * @param ctx      the current run's mediator, never {@code null}
     * @param database the already-validated database, never {@code null}
     * @return the generated registrar's own fully-qualified name (the
     *         caller needs this to also emit the {@code META-INF/services} resource
     *         {@code ChangeLogRegistrar}'s own {@code ServiceLoader} discovery needs — see
     *         {@link SchemaChangeLogGenerator#generateAll})
     */
    @NotNull
    static String generate(@NotNull Context ctx, @NotNull ChangeLogYamlDatabase database) {
        String registrarQName = GENERATED_PACKAGE + ".ChangeLog_" + sanitize(database.name());

        KekropPlainClassBuilder builder = ctx.createClass(registrarQName);
        builder.withInterface(CHANGE_LOG_REGISTRAR_TYPE);
        KekropPlainClass snapshot = builder.build();

        builder.withConstructor(
                new KekropConstructorBuilder()
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(new SuperConstructorInvocationBuilder().build())
                        .build());

        KekropStatement registerCall =
                new ExternalMethodInvocationExpressionBuilder()
                        .withTarget(null)
                        .withOwnerType(CHANGE_LOG_REGISTRY_TYPE)
                        .withMethodName("register")
                        .withReturnType(VOID_RETURN_TYPE)
                        .withParameterType(CHANGE_LOG_TYPE)
                        .withArgument(buildChangeLogExpression(database))
                        .build();

        builder.withMethod(
                new KekropPlainMethodBuilder("registerAll", VOID_RETURN_TYPE)
                        .withOwnClass(snapshot)
                        .withAccessLevel(AccessLevel.PUBLIC)
                        .withStatement(registerCall)
                        .build());

        return registrarQName;
    }

    @NotNull
    private static KekropExpression buildChangeLogExpression(
            @NotNull ChangeLogYamlDatabase database) {
        // database.heads is already sorted for determinism — ChangeLogRunner walks the DAG
        // itself regardless of list order, so this only avoids incidental bytecode churn across
        // otherwise-
        // identical builds.
        List<String> heads = database.heads();

        return new NewExpressionBuilder()
                .withType(CHANGE_LOG_TYPE)
                .withArgument(stringLiteral(database.name()))
                .withArgument(stringListExpression(heads))
                .withArgument(releaseListExpression(database.releases()))
                .withArgument(entryListExpression(database.current()))
                .build();
    }

    @NotNull
    private static KekropExpression releaseListExpression(
            @NotNull List<ChangeLogYamlRelease> releases) {
        if (releases.isEmpty()) {
            return listOfCall(sizedEmptyArray(CHANGE_LOG_RELEASE_TYPE));
        }
        NewArrayExpressionBuilder arrayBuilder =
                new NewArrayExpressionBuilder().withType(CHANGE_LOG_RELEASE_TYPE);
        for (ChangeLogYamlRelease release : releases) {
            arrayBuilder.withInitializer(releaseExpression(release));
        }
        return listOfCall(arrayBuilder.build());
    }

    @NotNull
    private static KekropExpression releaseExpression(@NotNull ChangeLogYamlRelease release) {
        return new NewExpressionBuilder()
                .withType(CHANGE_LOG_RELEASE_TYPE)
                .withArgument(stringLiteral(release.id()))
                .withArgument(stringListExpression(release.after()))
                .withArgument(entryListExpression(release.entries()))
                .withArgument(stringLiteral(release.checksum()))
                .build();
    }

    @NotNull
    private static KekropExpression entryListExpression(@NotNull List<ChangeLogYamlEntry> entries) {
        if (entries.isEmpty()) {
            return listOfCall(sizedEmptyArray(CHANGE_LOG_ENTRY_TYPE));
        }
        NewArrayExpressionBuilder arrayBuilder =
                new NewArrayExpressionBuilder().withType(CHANGE_LOG_ENTRY_TYPE);
        for (ChangeLogYamlEntry entry : entries) {
            arrayBuilder.withInitializer(entryExpression(entry));
        }
        return listOfCall(arrayBuilder.build());
    }

    @NotNull
    private static KekropExpression entryExpression(@NotNull ChangeLogYamlEntry entry) {
        return switch (entry.body()) {
            case ChangeLogYamlEntryBody.Declarative declarative ->
                    new NewExpressionBuilder()
                            .withType(CHANGE_LOG_ENTRY_DECLARATIVE_TYPE)
                            .withArgument(stringLiteral(entry.id()))
                            .withArgument(stringLiteral(entry.checksum()))
                            // Widened to the sealed ChangeLogOperation interface: Declarative's own
                            // constructor
                            // parameter is declared ChangeLogOperation, never the concrete member
                            // type the operand
                            // expression itself reports — an unwidened argument mismatches the real
                            // constructor
                            // descriptor (ExpressionTypes.descriptorOf /
                            // ClasspathConstructorResolver),
                            // the same load-bearing-cast reasoning TableHandler already documents
                            // for a bare-null
                            // reference-typed slot, here applied to a genuinely non-null value
                            // instead.
                            .withArgument(
                                    new CastExpressionBuilder()
                                            .withType(CHANGE_LOG_OPERATION_TYPE)
                                            .withExpression(
                                                    operationExpression(declarative.operation()))
                                            .build())
                            .build();
            case ChangeLogYamlEntryBody.JavaClass javaClass ->
                    new NewExpressionBuilder()
                            .withType(CHANGE_LOG_ENTRY_JAVA_CLASS_TYPE)
                            .withArgument(stringLiteral(entry.id()))
                            .withArgument(stringLiteral(entry.checksum()))
                            .withArgument(stringLiteral(javaClass.className()))
                            .withArgument(
                                    affectedColumnExpression(
                                            javaClass.table(), javaClass.affects()))
                            .build();
        };
    }

    @NotNull
    private static KekropExpression affectedColumnExpression(
            @NotNull String table, @NotNull ColumnShape column) {
        return new NewExpressionBuilder()
                .withType(AFFECTED_COLUMN_TYPE)
                .withArgument(stringLiteral(table))
                .withArgument(stringLiteral(column.name()))
                .withArgument(attributeMetaExpression(column))
                .build();
    }

    /**
     * {@code new AttributeMeta(name, type, length, precision, scale, notNull, (String) null)} — the 7-arg
     * constructor — or, only when the shape declares a collation, the 9-arg one
     * {@code (..., (String) null, (Class) null, "<collation>")}; a shape without a collation bakes exactly
     * what it always did.
     */
    @NotNull
    private static KekropExpression attributeMetaExpression(@NotNull ColumnShape column) {
        NewExpressionBuilder attributeMeta =
                new NewExpressionBuilder()
                        .withType(ATTRIBUTE_META_TYPE)
                        .withArgument(stringLiteral(column.name()))
                        .withArgument(
                                new EnumLiteralExpressionBuilder()
                                        .withEnumType(COLUMN_TYPE_TYPE)
                                        .withEnumConstantName(column.type().name())
                                        .build())
                        .withArgument(
                                new IntLiteralExpressionBuilder()
                                        .withValue(column.length())
                                        .build())
                        .withArgument(
                                new IntLiteralExpressionBuilder()
                                        .withValue(column.precision())
                                        .build())
                        .withArgument(
                                new IntLiteralExpressionBuilder().withValue(column.scale()).build())
                        .withArgument(
                                new BooleanLiteralExpressionBuilder()
                                        .withValue(column.notNull())
                                        .build())
                        // (String) null — a bare null literal would report java.lang.Object and
                        // mismatch AttributeMeta's real constructor descriptor (the idiom
                        // TableHandler's own buildAttributeMetaExpression already establishes for
                        // this exact slot).
                        .withArgument(
                                new CastExpressionBuilder()
                                        .withType(STRING_TYPE)
                                        .withExpression(new NullExpressionBuilder().build())
                                        .build());
        if (column.collation() != null) {
            attributeMeta
                    .withArgument(
                            new CastExpressionBuilder()
                                    .withType(CLASS_TYPE)
                                    .withExpression(new NullExpressionBuilder().build())
                                    .build())
                    .withArgument(
                            new StringLiteralExpressionBuilder()
                                    .withValue(column.collation())
                                    .build());
        }
        return attributeMeta.build();
    }

    @NotNull
    private static KekropExpression operationExpression(@NotNull ChangeLogYamlOperation operation) {
        return switch (operation) {
            case ChangeLogYamlOperation.RenameColumn renameColumn ->
                    new NewExpressionBuilder()
                            .withType(RENAME_COLUMN_TYPE)
                            .withArgument(stringLiteral(renameColumn.table()))
                            .withArgument(stringLiteral(renameColumn.from()))
                            .withArgument(stringLiteral(renameColumn.to()))
                            .build();
            case ChangeLogYamlOperation.RenameTable renameTable ->
                    new NewExpressionBuilder()
                            .withType(RENAME_TABLE_TYPE)
                            .withArgument(stringLiteral(renameTable.from()))
                            .withArgument(stringLiteral(renameTable.to()))
                            .build();
            case ChangeLogYamlOperation.DropColumn dropColumn ->
                    new NewExpressionBuilder()
                            .withType(DROP_COLUMN_TYPE)
                            .withArgument(stringLiteral(dropColumn.table()))
                            .withArgument(stringLiteral(dropColumn.column()))
                            .build();
            case ChangeLogYamlOperation.DropTable dropTable ->
                    new NewExpressionBuilder()
                            .withType(DROP_TABLE_TYPE)
                            .withArgument(stringLiteral(dropTable.table()))
                            .build();
            case ChangeLogYamlOperation.AddColumn addColumn ->
                    new NewExpressionBuilder()
                            .withType(ADD_COLUMN_TYPE)
                            .withArgument(stringLiteral(addColumn.table()))
                            .withArgument(attributeMetaExpression(addColumn.column()))
                            // Widened to the sealed Fill interface — same reasoning as the
                            // Declarative operation
                            // argument above: AddColumn's own constructor parameter is declared
                            // Fill, not the
                            // concrete Constant/RandomUuid member type.
                            .withArgument(
                                    new CastExpressionBuilder()
                                            .withType(FILL_TYPE)
                                            .withExpression(fillExpression(addColumn.fill()))
                                            .build())
                            .build();
            case ChangeLogYamlOperation.ChangeType changeType ->
                    new NewExpressionBuilder()
                            .withType(CHANGE_TYPE_TYPE)
                            .withArgument(stringLiteral(changeType.table()))
                            .withArgument(stringLiteral(changeType.column()))
                            .withArgument(attributeMetaExpression(changeType.to()))
                            .withArgument(stringLiteral(changeType.using()))
                            .build();
        };
    }

    /**
     * Emits the {@code ChangeLogOperation.Fill} instance of an {@code add-column} entry: {@code new
     * Fill.Constant((Object) <value>)} or {@code new Fill.RandomUuid()}.
     *
     * @param fill the parsed fill; never {@code null}
     * @return the construction expression; never {@code null}
     * @throws IllegalStateException from {@link #constantValueExpression} when a constant's Java type is
     *                               not one the parser produces (a parser/codegen mismatch, not an author error)
     */
    @NotNull
    private static KekropExpression fillExpression(@NotNull ChangeLogYamlOperation.Fill fill) {
        return switch (fill) {
            case ChangeLogYamlOperation.Fill.Constant constant ->
                    new NewExpressionBuilder()
                            .withType(FILL_CONSTANT_TYPE)
                            // (Object) cast: the codegen's descriptor lookup takes the argument's
                            // own reported type
                            // (Long), so without the explicit widening the call site names the
                            // nonexistent
                            // Constant.<init>(Long) instead of Constant.<init>(Object)
                            // (DATABASE-HANDLER-CHANGELOG-11).
                            .withArgument(
                                    new CastExpressionBuilder()
                                            .withType(OBJECT_TYPE)
                                            .withExpression(
                                                    constantValueExpression(constant.value()))
                                            .build())
                            .build();
            case ChangeLogYamlOperation.Fill.RandomUuid ignored ->
                    new NewExpressionBuilder().withType(FILL_RANDOM_UUID_TYPE).build();
        };
    }

    /**
     * Emits a fill constant as the value of the column's own Java type: {@code Long.valueOf(..)},
     * {@code Integer.valueOf(..)}, {@code Boolean.valueOf(..)}, a string literal, or
     * {@code UUID.fromString(..)}. The expression is still reported as its own type, so the caller must
     * widen it with an explicit {@code (Object)} cast: the emitted constructor descriptor comes from the
     * argument's reported type, never from the constructor's declared parameter
     * ({@code DATABASE-HANDLER-CHANGELOG-11}). A {@code UUID} is emitted as the text of {@code
     * UUID.toString()} (lower-case canonical form) and rebuilt at run time, so the value is equal to the
     * one parsed.
     *
     * @param value the parsed constant, as produced by {@link SchemaChangeLogParser}; never {@code null}
     * @return the value expression; never {@code null}
     * @throws IllegalStateException if {@code value} is not a {@code Long}, {@code Integer}, {@code Boolean},
     *                               {@code String} or {@code UUID} ({@code DATABASE-HANDLER-YAML-13}); the
     *                               parser never produces such a value
     */
    @NotNull
    private static KekropExpression constantValueExpression(@NotNull Object value) {
        return switch (value) {
            case Long l -> boxedLongExpression(l);
            case Integer i ->
                    staticFactory(
                            INTEGER_WRAPPER_TYPE,
                            "valueOf",
                            INT_PRIMITIVE_TYPE,
                            new IntLiteralExpressionBuilder().withValue(i).build());
            case Boolean b ->
                    staticFactory(
                            BOOLEAN_WRAPPER_TYPE,
                            "valueOf",
                            BOOLEAN_PRIMITIVE_TYPE,
                            new BooleanLiteralExpressionBuilder().withValue(b).build());
            case String s -> stringLiteral(s);
            case java.util.UUID u ->
                    staticFactory(
                            UUID_TYPE, "fromString", STRING_TYPE, stringLiteral(u.toString()));
            default ->
                    throw new IllegalStateException(
                            "fill constant of unsupported Java type "
                                    + value.getClass().getName()
                                    + " (DATABASE-HANDLER-YAML-13)");
        };
    }

    /**
     * Emits a static one-argument factory call {@code owner.method(argument)} returning {@code owner}.
     *
     * @param owner         the class declaring the factory, also its return type; never {@code null}
     * @param method        the factory's name; never {@code null}
     * @param parameterType the factory's declared parameter type, which fixes the emitted descriptor (a
     *                      primitive for a {@code valueOf}, {@code String} for {@code fromString});
     *                      never {@code null}
     * @param argument      the argument expression; never {@code null}
     * @return the invocation expression; never {@code null}
     */
    @NotNull
    private static KekropExpression staticFactory(
            @NotNull KekropComplexType owner,
            @NotNull String method,
            @NotNull KekropType parameterType,
            @NotNull KekropExpression argument) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(owner)
                .withMethodName(method)
                .withReturnType(new KekropReturnTypeBuilder(owner).build())
                .withParameterType(parameterType)
                .withArgument(argument)
                .build();
    }

    /**
     * Emits {@code Long.valueOf(value)}. {@code Fill.Constant}'s constructor parameter is declared
     * {@code Object}, so a bare {@link LongLiteralExpressionBuilder} argument (a primitive {@code long} on
     * the operand stack) would not match; boxing explicitly mirrors {@code DispatcherGenerator}'s own
     * identical {@code boxedLongExpression}. The expression is still reported as {@code Long}, so the
     * caller must widen it with an explicit {@code (Object)} cast
     * ({@code DATABASE-HANDLER-CHANGELOG-11}).
     *
     * @param value the constant to box
     * @return the invocation expression; never {@code null}
     */
    @NotNull
    private static KekropExpression boxedLongExpression(long value) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(LONG_WRAPPER_TYPE)
                .withMethodName("valueOf")
                .withReturnType(LONG_WRAPPER_RETURN_TYPE)
                .withParameterType(LONG_PRIMITIVE_TYPE)
                .withArgument(new LongLiteralExpressionBuilder().withValue(value).build())
                .build();
    }

    @NotNull
    private static KekropExpression stringLiteral(@NotNull String value) {
        return new StringLiteralExpressionBuilder().withValue(value).build();
    }

    @NotNull
    private static KekropExpression stringListExpression(@NotNull List<String> values) {
        if (values.isEmpty()) {
            return listOfCall(sizedEmptyArray(STRING_TYPE));
        }
        NewArrayExpressionBuilder arrayBuilder =
                new NewArrayExpressionBuilder().withType(STRING_TYPE);
        for (String value : values) {
            arrayBuilder.withInitializer(stringLiteral(value));
        }
        return listOfCall(arrayBuilder.build());
    }

    /** {@code GeneratedSupport.listOf(arrayExpression)} — the same indirection TableHandler's own arraysAsListCall uses. */
    @NotNull
    private static KekropExpression listOfCall(@NotNull KekropExpression arrayExpression) {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(GENERATED_SUPPORT_TYPE)
                .withMethodName("listOf")
                .withReturnType(LIST_RETURN_TYPE)
                .withParameterType(OBJECT_ARRAY_TYPE)
                .withArgument(arrayExpression)
                .build();
    }

    /** {@code new elementType[0]} — the sized-empty-array form (an empty initializer list is not legal). */
    @NotNull
    private static KekropExpression sizedEmptyArray(@NotNull KekropComplexType elementType) {
        return new NewArrayExpressionBuilder()
                .withType(elementType)
                .withDimension(new IntLiteralExpressionBuilder().withValue(0).build())
                .build();
    }

    /**
     * Sanitizes {@code databaseName} into a legal Java simple-identifier suffix: every character that is
     * not a legal Java identifier part becomes {@code '_'}, and a leading character that could not legally
     * start an identifier (a digit) is prefixed with one more {@code '_'}. Two different database names
     * that sanitize to the identical suffix (e.g. {@code "my-db"} and {@code "my_db"}) is an accepted,
     * unhandled edge case — directory names this close in practice are treated as a database-naming
     * concern for the project using this framework, not a build-time collision this handler resolves.
     */
    @NotNull
    private static String sanitize(@NotNull String databaseName) {
        StringBuilder sanitized = new StringBuilder();
        for (int i = 0; i < databaseName.length(); i++) {
            char c = databaseName.charAt(i);
            sanitized.append(Character.isJavaIdentifierPart(c) ? c : '_');
        }
        if (sanitized.isEmpty() || !Character.isJavaIdentifierStart(sanitized.charAt(0))) {
            sanitized.insert(0, '_');
        }
        return sanitized.toString();
    }

    @NotNull
    private static KekropComplexType qName(@NotNull String qualifiedName) {
        return new KekropComplexTypeBuilder().withQName(qualifiedName).build();
    }
}
