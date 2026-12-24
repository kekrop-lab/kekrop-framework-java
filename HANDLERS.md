# Writing Your Own Annotation + Handler

This is the tutorial for writing a **new** feature: your own annotation plus a handler that says what the build
does with whatever the annotation marks. It starts with one complete, working example that wraps a method; the
parts are explained after it. The root [`README.md`](README.md) has a smaller one that adds a method to a class. You need
the plugin wiring of the root README (the `kekrop-maven-plugin` entry), the same for your own feature as for a
ready-made one.

## 1. A complete example: wrap a method

`@Timed` marks a method. The build moves its body into a private helper and generates a method under the original
name that does this:

```java
long start = System.nanoTime();
try {
    return helper(args);                                       // the original body
} finally {
    Timings.record("com.example.Main.square", System.nanoTime() - start);
}
```

Three Maven modules, the same shape as in section 4. The annotation module ships into the application, so the static
method the generated code calls lives there too:

```
timed-parent/
  pom.xml
  timed/          pom.xml; src/main/java/com/example/Timed.java and Timings.java; src/main/resources/META-INF/kekrop/handler.properties
  timed-handler/  pom.xml; src/main/java/com/example/TimedHandler.java; src/main/resources/META-INF/services/org.kekrop.engine.Handler
  app/            pom.xml; src/main/java/com/example/Main.java
```

`timed-parent/pom.xml`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example</groupId>
  <artifactId>timed-parent</artifactId>
  <version>1.0.0</version>
  <packaging>pom</packaging>
  <properties>
    <maven.compiler.release>25</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    <kekrop.version>0.46.0</kekrop.version>
  </properties>
  <modules>
    <module>timed</module>            <!-- the annotation -->
    <module>timed-handler</module>    <!-- the handler: before the application -->
    <module>app</module>              <!-- the application that uses @Timed -->
  </modules>
</project>
```

**The module order matters.** The application depends on `timed`, not on the handler, so Maven does not know that the
handler must be built first. List it before the application, or the build of the application fails: it cannot find
the handler.

`timed/pom.xml`: the annotation module depends only on `kekrop-api`.

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>com.example</groupId>
    <artifactId>timed-parent</artifactId>
    <version>1.0.0</version>
  </parent>
  <artifactId>timed</artifactId>
  <dependencies>
    <dependency>
      <groupId>org.kekrop.framework</groupId>
      <artifactId>kekrop-api</artifactId>
      <version>${kekrop.version}</version>
    </dependency>
  </dependencies>
  <build>
    <resources>
      <resource>
        <directory>src/main/resources</directory>
        <filtering>true</filtering>   <!-- puts the real version into handler.properties -->
      </resource>
    </resources>
  </build>
</project>
```

`timed/src/main/resources/META-INF/kekrop/handler.properties`, one line (Maven fills in the placeholders):

```properties
handler = ${project.groupId}:timed-handler:${project.version}
```

`timed/src/main/java/com/example/Timed.java`:

```java
package com.example;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.kekrop.api.KekropTrigger;

@KekropTrigger
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.CLASS)
public @interface Timed {
}
```

`timed/src/main/java/com/example/Timings.java`, the method the generated code calls:

```java
package com.example;

public final class Timings {

    private Timings() {
    }

    public static void record(String method, long nanos) {
        System.out.println(method + " took " + nanos / 1_000_000 + " ms");
    }
}
```

`timed-handler/pom.xml`: the handler needs `kekrop-engine` (it brings the model builders) and your annotation.

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>com.example</groupId>
    <artifactId>timed-parent</artifactId>
    <version>1.0.0</version>
  </parent>
  <artifactId>timed-handler</artifactId>
  <dependencies>
    <dependency>
      <groupId>org.kekrop.framework</groupId>
      <artifactId>kekrop-engine</artifactId>
      <version>${kekrop.version}</version>
    </dependency>
    <dependency>
      <groupId>com.example</groupId>
      <artifactId>timed</artifactId>
      <version>${project.version}</version>
    </dependency>
  </dependencies>
</project>
```

`timed-handler/src/main/resources/META-INF/services/org.kekrop.engine.Handler`, one line:

```
com.example.TimedHandler
```

`timed-handler/src/main/java/com/example/TimedHandler.java`:

```java
package com.example;

import java.lang.annotation.Annotation;

import org.kekrop.engine.Context;
import org.kekrop.engine.Handler;
import org.kekrop.engine.MethodTrigger;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.class_.plain.KekropPlainClassBuilder;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.localvar.LocalVariableReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.ExternalMethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodinv.MethodInvocationExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.expression.this_.ThisExpressionBuilder;
import org.kekrop.model.ast.field.localvar.KekropLocalVariable;
import org.kekrop.model.ast.field.localvar.KekropLocalVariableBuilder;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.method.plain.KekropPlainMethod;
import org.kekrop.model.ast.method.plain.KekropPlainMethodBuilder;
import org.kekrop.model.ast.modifier.AccessLevel;
import org.kekrop.model.ast.modifier.KekropModifier;
import org.kekrop.model.ast.modifier.list.ReadOnlyKekropModifierList;
import org.kekrop.model.ast.returntype.KekropReturnTypeBuilder;
import org.kekrop.model.ast.statement.block.BlockStatementBuilder;
import org.kekrop.model.ast.statement.list.KekropStatementList;
import org.kekrop.model.ast.statement.return_.ReturnStatementBuilder;
import org.kekrop.model.ast.statement.try_.TryStatementBuilder;
import org.kekrop.model.ast.statement.variable.definition.VariableDefinitionStatementBuilder;
import org.kekrop.model.ast.throwable.KekropThrowable;
import org.kekrop.model.ast.type.KekropType;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;
import org.kekrop.model.ast.type.simple.KekropSimpleType;
import org.kekrop.model.ast.type.simple.KekropSimpleType.SimpleTypeEnum;
import org.kekrop.model.ast.type.simple.KekropSimpleTypeBuilder;

public final class TimedHandler implements Handler {

    private static final KekropType LONG = new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.LONG).build();
    private static final KekropType VOID = new KekropSimpleTypeBuilder().withType(SimpleTypeEnum.VOID).build();
    private static final KekropComplexType STRING = new KekropComplexTypeBuilder().withQName("java.lang.String").build();
    private static final KekropComplexType SYSTEM = new KekropComplexTypeBuilder().withQName("java.lang.System").build();
    private static final KekropComplexType TIMINGS = new KekropComplexTypeBuilder().withQName("com.example.Timings").build();

    @Override
    public Class<? extends Annotation> handles() {
        return Timed.class;
    }

    @Override
    public void handle(Context ctx) {
        if (!(ctx.editClass() instanceof KekropPlainClassBuilder classBuilder)) {
            throw new IllegalStateException("@Timed works on a plain class only: " + ctx.currentClass().getQName());
        }
        for (MethodTrigger trigger : ctx.triggeringMethods()) {
            KekropPlainMethod original = trigger.method();
            ReadOnlyKekropModifierList modifiers = original.getModifierList();
            if (modifiers.contains(KekropModifier.ABSTRACT) || modifiers.contains(KekropModifier.NATIVE)) {
                throw new IllegalStateException("@Timed needs a method body: " + original.getName());
            }

            // 1. Move the original body into a helper. The original name is free afterwards.
            String helperName = original.getName() + "$original";
            ctx.relocateBodyToHelper(original, helperName);
            KekropPlainMethod relocated =
                    (KekropPlainMethod) ctx.currentClass().getMethod(helperName, original.getParameterList());
            KekropPlainMethod helper = new KekropPlainMethodBuilder(relocated)
                    .withName(helperName)
                    .withReturnType(relocated.getReturnType())
                    .withAccessLevel(AccessLevel.PRIVATE)       // the helper must not widen your API
                    .build();
            classBuilder.withoutMethod(relocated);
            classBuilder.withMethod(helper);

            // 2. A wrapper under the original name: same access level, static or not, parameters and throws.
            KekropPlainMethodBuilder wrapper = new KekropPlainMethodBuilder()
                    .withName(original.getName())
                    .withReturnType(original.getReturnType())
                    .withAccessLevel(modifiers.getAccessLevel())
                    .withModifiers(modifiers)                   // static, final, synchronized ...
                    .withOwnClass(original.getOwnClass());
            for (KekropMethodParameter parameter : original.getParameterList()) {
                wrapper.withParameter(parameter);
            }
            for (KekropThrowable thrown : original.getThrowableList()) {
                wrapper.withThrowable(thrown);
            }
            for (KekropAnnotation annotation : original.getAnnotationMap().values()) {
                if (!annotation.getType().getName().equals(Timed.class.getName())) {
                    wrapper.withAnnotation(annotation);         // keep the other annotations
                }
            }

            // 3. The call of the helper: helper(p1, p2), or this.helper(p1, p2) for an instance method.
            MethodInvocationExpressionBuilder call = new MethodInvocationExpressionBuilder()
                    .withMethod(helper)
                    .withTarget(original.isStatic() ? null : new ThisExpressionBuilder().build());
            for (KekropMethodParameter parameter : original.getParameterList()) {
                call.withArgument(new MethodParameterReferenceExpressionBuilder()
                        .withMethodParameter(parameter)
                        .build());
            }
            boolean isVoid = original.getReturnType().getType() instanceof KekropSimpleType simple
                    && simple.is(SimpleTypeEnum.VOID);

            // 4. long $timed$start = System.nanoTime();
            //    try { return helper(p1, p2); } finally { Timings.record("Owner.method", System.nanoTime() - $timed$start); }
            KekropLocalVariable start = new KekropLocalVariableBuilder("$timed$start", LONG).build();
            BlockStatementBuilder tryBlock = new BlockStatementBuilder();
            tryBlock.withStatement(isVoid
                    ? call.build()
                    : new ReturnStatementBuilder().withExpression(call.build()).build());
            BlockStatementBuilder finallyBlock = new BlockStatementBuilder();
            finallyBlock.withStatement(new ExternalMethodInvocationExpressionBuilder()
                    .withTarget(null)                           // null target: a static method
                    .withOwnerType(TIMINGS)
                    .withMethodName("record")
                    .withReturnType(new KekropReturnTypeBuilder(VOID).build())
                    .withParameterType(STRING)
                    .withParameterType(LONG)
                    .withArgument(new StringLiteralExpressionBuilder()
                            .withValue(ctx.currentClass().getQName() + "." + original.getName())
                            .build())
                    .withArgument(new BinaryOperationExpressionBuilder()
                            .withLeft(nanoTime())
                            .withOperator(BinaryOperator.MINUS)
                            .withRight(new LocalVariableReferenceExpressionBuilder()
                                    .withLocalVariable(start)
                                    .build())
                            .build())
                    .build());

            KekropStatementList body = KekropStatementList.of();
            body.add(new VariableDefinitionStatementBuilder()
                    .withLocalVariable(start)
                    .withInitializer(nanoTime())
                    .build());
            body.add(new TryStatementBuilder()
                    .withTryBlock(tryBlock.build())
                    .withFinallyBlock(finallyBlock.build())
                    .build());
            if (isVoid) {
                body.add(new ReturnStatementBuilder().build());  // a void method still ends with a return
            }
            classBuilder.withMethod(wrapper.withBody(body).build());
        }
    }

    private static KekropExpression nanoTime() {
        return new ExternalMethodInvocationExpressionBuilder()
                .withTarget(null)
                .withOwnerType(SYSTEM)
                .withMethodName("nanoTime")
                .withReturnType(new KekropReturnTypeBuilder(LONG).build())
                .build();
    }
}
```

`app/pom.xml`: one dependency on the annotation module, which brings the handler through its descriptor, and the plugin.

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>com.example</groupId>
    <artifactId>timed-parent</artifactId>
    <version>1.0.0</version>
  </parent>
  <artifactId>app</artifactId>
  <dependencies>
    <dependency>
      <groupId>com.example</groupId>
      <artifactId>timed</artifactId>   <!-- the handler is found through this one -->
      <version>${project.version}</version>
    </dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin>
        <groupId>org.kekrop.framework</groupId>
        <artifactId>kekrop-maven-plugin</artifactId>
        <version>${kekrop.version}</version>
        <executions>
          <execution>
            <goals>
              <goal>generate</goal>
            </goals>
          </execution>
          <execution>
            <id>app</id>
            <goals>
              <goal>package-app</goal>           <!-- a runnable target/app/ -->
            </goals>
            <configuration>
              <mainClass>com.example.Main</mainClass>
            </configuration>
          </execution>
        </executions>
      </plugin>
    </plugins>
  </build>
</project>
```

`app/src/main/java/com/example/Main.java`:

```java
package com.example;

public final class Main {

    @Timed
    public static int square(int x) {
        return x * x;
    }

    @Timed
    String greet(String name) throws Exception {
        Thread.sleep(20);
        return "Hello, " + name;
    }

    @Timed
    protected void ping() {
        System.out.println("ping");
    }

    public static void main(String[] args) throws Exception {
        System.out.println(square(7));
        Main main = new Main();
        System.out.println(main.greet("Ann"));
        main.ping();
    }
}
```

Run `mvn package` in `timed-parent`, then `java -jar app/target/app/app-1.0.0.jar`. It prints `49` and `Hello, Ann`, and
before each result a line such as `com.example.Main.greet took 22 ms`.

The three methods keep their access level, `static` and `throws`; the helpers (`square$original`, ...) are private.

* **Relocate before you add:** `relocateBodyToHelper` removes the original from the model, so add the wrapper after it.
  The helper keeps the original's access level; the example narrows it to `private` by rebuilding it.
* **Copy the shape of the original** into the wrapper: `withAccessLevel(...)` and `withModifiers(...)` (this carries
  `static`); parameters, `throws` and the other annotations one by one. The wrapper needs its own `return`, also in a
  `void` method.
* **A method typed by a type variable is not supported.** A parameter or return type that is itself a type variable, or
  an array of one (`<T> T same(T value)`, `T[]`), fails the build; a type such as `List<T>` does not. A `@Timed` on an
  interface, enum or record fails the build too. A method that calls itself re-enters the wrapper, so it is timed once
  per level.

**Using the annotation from another project.** Run `mvn install` in `timed-parent`. The other project needs the
`timed` dependency (the handler follows from its descriptor) and the plugin, exactly as the `app/pom.xml` above; the
handler never reaches its runtime classpath.

## 2. The parts: trigger annotation and handler

A feature is a **pair**: a light annotation lib that ships into the app (`timed`) and a heavy handler that runs in the
build only (`timed-handler`). The trigger annotation carries `@KekropTrigger` (from `kekrop-api`); `@Target` says where
it goes and `CLASS` retention keeps it readable at build time and invisible at run time. The handler implements
`Handler`: `handles()` returns the one annotation it owns (two handlers for one annotation fail the build), `after()`
(default: empty) names annotation types whose handlers must run first, and `handle(Context ctx)` does the work.

## 3. Do the work through `Context`

`handle(Context ctx)` receives a mediator to the class currently being processed. The model is read-only; every edit
goes through a **builder**. Merely requesting one does not mark the class changed: a class is written back only once
you call a mutator on the builder you were handed. Only changed classes are written back; all other `.class` files stay
byte for byte as they were. Handlers run in the order of `after()` (a cycle fails the build), never in `ServiceLoader` order.

| `Context` method | Use |
|---|---|
| `currentClass()` | Read the model of the class being handled (reflects earlier handlers' edits). |
| `editClass()` | Get a builder for the current class; mutating it **marks the class changed**. |
| `neighbor(qName)` / `editNeighbor(qName)` | Read / edit another class by qualified name (loaded on demand). |
| `createClass(qName)` | Create a brand-new class from scratch (`public` by default). |
| `triggeringMethods()` | When the annotation sits on methods: a `List<MethodTrigger>` (`org.kekrop.engine`), one per marked method, in declaration order. `trigger.method()` is the `KekropPlainMethod` (name, return type, parameters, modifiers, `isStatic()`); `trigger.annotation().getValues()` holds the annotation's members. |
| `relocateBodyToHelper(method, helperName)` | `void relocateBodyToHelper(KekropPlainMethod method, String helperName)`. Moves the body of `method` verbatim into a new method called `helperName`, which has the same parameters and modifiers, and frees the original name so you can add a wrapper that delegates to it (the only way to change body-level behavior; see [Limits](#limits-read-before-you-write-a-handler)). Any name works that no method with the same parameters has yet, such as `name + "$original"`; a clash fails the build. |

**The builders for small behaviours.** Everything lives under `org.kekrop.model.ast`; each row was compiled and run
in a handler. A generated class has to be reached through an interface, as in the root README, because your own code
cannot call a method that does not exist at compile time.

| I want | Builders (package under `org.kekrop.model.ast`) |
|---|---|
| a constant: `return 42;` | `ReturnStatementBuilder` (`statement.return_`) `.withExpression(`<br>`IntLiteralExpressionBuilder` (`expression.literal.int_`) `.withValue(42).build())`; a string is `StringLiteralExpressionBuilder` (`expression.literal.string_`) |
| a field read: `return this.label;` | `FieldAccessorExpressionBuilder` (`expression.fieldaccessor`) `.withTarget(new ThisExpressionBuilder().build())` (`expression.this_`) `.withField(classBuilder.getFieldMap().get("label"))` |
| a parameter: `String text` | `KekropMethodParameterBuilder("text", type)` (`field.methodparam`) given to the method builder with `.withParameter(...)`; read it with `MethodParameterReferenceExpressionBuilder` (`expression.methodparam`) `.withMethodParameter(...)` |
| an instance call: `text.trim()` | `ExternalMethodInvocationExpressionBuilder` (`expression.methodinv`) with the parameter reference as `.withTarget(...)`, `.withOwnerType(...)`, `.withMethodName("trim")`, `.withReturnType(...)` |
| a static call: `Reports.log("done")` | the same builder with `.withTarget(null)`, plus `.withParameterType(...)` and `.withArgument(...)` per parameter |
| an `if` that throws | the guard below |

A type is a `KekropSimpleTypeBuilder` (`type.simple`, for `int`, `long`, `boolean`, `void`) or a
`KekropComplexTypeBuilder().withQName("java.lang.String")` (`type.complex`); a method's result type wraps it:
`new KekropReturnTypeBuilder(type).build()` (`returntype`). To ask a parameter for its type, call
`parameter.getType()` (a `KekropType`): an `int` is `parameter.getType() instanceof KekropSimpleType type &&
type.is(SimpleTypeEnum.INT)`.

**A guard.** An `@NotNegative` handler wraps a method like `@Timed` and adds this statement for every `int` parameter, as
the first statements of the wrapper body (`body.add(Guards.negativeGuard(parameter))`, before the `try`):

```java
package com.example;

import org.kekrop.model.ast.expression.binaryoperation.BinaryOperationExpressionBuilder;
import org.kekrop.model.ast.expression.literal.int_.IntLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.literal.string_.StringLiteralExpressionBuilder;
import org.kekrop.model.ast.expression.methodparam.MethodParameterReferenceExpressionBuilder;
import org.kekrop.model.ast.expression.new_.NewExpressionBuilder;
import org.kekrop.model.ast.expression.operator.BinaryOperator;
import org.kekrop.model.ast.field.methodparam.KekropMethodParameter;
import org.kekrop.model.ast.statement.KekropStatement;
import org.kekrop.model.ast.statement.if_.IfStatementBuilder;
import org.kekrop.model.ast.statement.throw_.ThrowStatementBuilder;
import org.kekrop.model.ast.type.complex.KekropComplexTypeBuilder;

final class Guards {

    // if (parameter < 0) { throw new IllegalArgumentException("negative argument: parameter"); }
    static KekropStatement negativeGuard(KekropMethodParameter parameter) {
        var isNegative = new BinaryOperationExpressionBuilder()
                .withLeft(new MethodParameterReferenceExpressionBuilder().withMethodParameter(parameter).build())
                .withOperator(BinaryOperator.LESS)
                .withRight(new IntLiteralExpressionBuilder().withValue(0).build())
                .build();
        var error = new NewExpressionBuilder()      // a constructor call: no withParameterType, the arguments choose it
                .withType(new KekropComplexTypeBuilder().withQName("java.lang.IllegalArgumentException").build())
                .withArgument(new StringLiteralExpressionBuilder()
                        .withValue("negative argument: " + parameter.getName())
                        .build())
                .build();
        return new IfStatementBuilder()
                .withCondition(isNegative)
                .withThenStatement(new ThrowStatementBuilder().withExpression(error).build())
                .build();
    }
}
```

For `square(-1)` it throws `negative argument: arg0`: `getName()` gives `arg0`, `arg1`, ... because the compiled class
keeps no source names. The condition can also be a call that returns `boolean` (`text.isEmpty()`). `BinaryOperator` (`expression.operator`) has
`PLUS`, `MINUS`, `MULTIPLY`, `DIVIDE`, `MODULO`, `AND`, `OR`, `EQUAL`, `NOT_EQUAL`, `GREATER`, `GREATER_EQUAL`, `LESS` and
`LESS_EQUAL`; the comparison of an `int` parameter with a literal as the condition of an `if` is the shape checked here.

## 4. Package and wire it

Your handler module:

* is registered for `ServiceLoader` in `META-INF/services/org.kekrop.engine.Handler`: one line with the class name, as in
  the example, or generated by `@AutoService(Handler.class)` (Google Auto Service). Current JDKs do not run an
  annotation processor that is only on the classpath, so name the processor under `annotationProcessorPaths` of
  `maven-compiler-plugin`;
* depends on `kekrop-engine` (for `Handler` / `Context` and the model builders) and on your own annotation lib;
* is found by the plugin from the descriptor `META-INF/kekrop/handler.properties` in your annotation lib
  (`handler = groupId:artifactId:version`, the version filled in by Maven resource filtering, never typed by hand), so a
  consumer needs only the lib dependency and the plugin. The descriptor is data, not a build edge: the handler never
  reaches the runtime classpath. Without a descriptor, wire the handler by hand into the plugin's `<dependencies>`, see
  [Wiring a handler by hand](kekrop-maven-plugin/README.md#wiring-a-handler-by-hand).

## Limits: read before you write a handler

Deliberate boundaries, so that the first surprise is not after `@KekropTrigger`.

* **Method bodies are opaque; there is no decompiler.** An existing method body is read and re-emitted as a single
  opaque block. The framework builds no statement or expression tree for it and cannot edit its inside. A handler that
  needs to change body-level behaviour does it by **delegation**: `relocateBodyToHelper` moves the original body
  verbatim into a helper that keeps the original's access level (`@Loggable` narrows it to private), and you
  generate a fresh wrapper (built as a model) that calls it. This is how
  `@Loggable` becomes `try { return helper(); } finally { ... }`. Consequences:
  * Delegation works on a method of a plain class, not on a constructor or static initializer. Relocating a body on an
    enum, interface or record, or on a method with a parameter or return type that is itself a type variable (or an
    array of one), is rejected with a clear error.
  * A rebuilt class keeps its `SourceFile` attribute, so stack traces still show `File.java:line`. It also keeps its
    `InnerClasses` and `EnclosingMethod` entries and private access between a class and its nested classes, the
    parameter names compiled with `-parameters`, and the deprecation marks of the class and its members. A wrapper under
    the original name keeps the original's varargs mark, parameter names and deprecation mark. Some other attributes are
    not carried over.
  * A rewritten method or field loses annotations held only as type annotations (`List<@NotBlank String>`, a
    `TYPE_USE`-only `@Nullable`).
* **The writer never promotes silently.** Both operands of a binary operation and every argument of a `new T(args)`
  must already match the target type exactly; for a conversion, build an explicit cast node.
* **Fail-fast is a design choice.** Shapes that are not supported end the build with a clear, located exception rather
  than wrong bytecode, for example a call from generated code to a foreign `private` method, a cast to `boolean`, or a
  ternary, `&&` or `||` that would need a stack-map frame.
