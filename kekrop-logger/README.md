# `kekrop-logger`: `@Loggable` logs a method call for you

Put `@Loggable` on a method and the build wraps it: a line when it is called, and optionally its arguments, the
time it took and its result. You write no logging code, and the log lines go to whatever logging backend your
application already uses (SLF4J, Log4j2 or `java.util.logging`).

Without the build step the annotation does nothing. The wrapping is done at build time by `kekrop-logger-handler`,
which the Maven plugin finds by itself.

## Add it to your build

```xml
<properties>
  <kekrop.version>0.46.0</kekrop.version>
  <maven.compiler.release>25</maven.compiler.release>
</properties>

<dependencies>
  <dependency>
    <groupId>org.kekrop.framework</groupId>
    <artifactId>kekrop-logger</artifactId>
    <version>${kekrop.version}</version>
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
            <goal>package-app</goal>            <!-- a runnable target/app/ -->
          </goals>
          <configuration>
            <mainClass>com.example.Main</mainClass>
          </configuration>
        </execution>
      </executions>
    </plugin>
  </plugins>
</build>
```

All Kekrop modules and the plugin must have the same version, or the build fails with `Kekrop version mismatch`.

A complete `pom.xml` is in the [root README](../README.md#how-to-connect); the snippet above is only its dependencies and plugin.

## The shortest working example

Every class below is a file in `src/main/java/com/example/` and starts with `package com.example;`; the `mainClass` of the pom is `com.example.Main`.

```java
package com.example;

import org.kekrop.logger.LogLevel;
import org.kekrop.logger.Loggable;

public class OrderService {

    @Loggable                                        // logs entry + elapsed time at INFO
    public void placeOrder() { /* ... */ }

    @Loggable(args = true, result = true)            // also the argument values and the result
    public String describe(String sku, int quantity) { return quantity + " x Item " + sku; }

    @Loggable(args = true, level = LogLevel.FINE)    // FINE reaches a backend as debug: shown only if it lets debug through
    public void cancel(long orderId) {
        throw new IllegalStateException("Order " + orderId + " is already shipped");
    }
}
```

```java
package com.example;

public final class Main {

    public static void main(String[] args) {
        OrderService service = new OrderService();
        service.placeOrder();
        service.describe("A-1", 3);
    }
}
```

Build and run with `mvn package`, then `cd target/app && java -jar *.jar`. The wrapping exists only after the Maven
build. The program logs four lines (the format is your backend's; this is `slf4j-simple`, see below):

```
INFO OrderService - OrderService.placeOrder() invoked
INFO OrderService - OrderService.placeOrder() execution time: 0ms
INFO OrderService - OrderService.describe() invoked Args: [arg0=A-1, arg1=3]
INFO OrderService - OrderService.describe() execution time: 2ms Returned: 3 x Item A-1
```

A method that throws logs the call and the elapsed time, and no `Returned`. The exception itself is not logged; it
reaches your code unchanged. With `cancel(9)` called and the level allowed:

```
DEBUG OrderService - OrderService.cancel() invoked Args: [arg0=9]
DEBUG OrderService - OrderService.cancel() execution time: 1ms
```

`@Loggable` and [`@Every`](../kekrop-scheduler/README.md) may stand on one method
(`@Every(minutes = 1) @Loggable static void tick()`); every scheduled run is then logged: `Jobs.tick() invoked` and `Jobs.tick() execution time: ...`.

## Annotations

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@Loggable` | Logs the call of the method. Members: `args` (log the argument values on entry, default `false`), `duration` (log the elapsed time on exit, default `true`), `result` (log the return value on exit, default `false`), `level` (a `LogLevel`, default `INFO`). | method | `@Loggable(args = true, result = true, level = LogLevel.FINE)` |

## Settings

None. The log level and the layout belong to your logging backend (see below).

## What it does not do

* **Plain classes only.** Not on a method of an interface, enum or record.
* **Not on a method typed by a type variable:** one with a parameter or return type that is itself a type variable,
  or an array of one (`<T> T same(T value)`, `T[]`, or `T value()` in a `Box<T>`). The build fails and names the method.
  Types such as `List<T>` work. `static`, `private` and varargs methods work, and so do methods of nested, local and
  anonymous classes, in generic classes too.
* **A rewritten method loses annotations held only as type annotations** (`List<@NotBlank String>`, a `TYPE_USE`-only
  `@Nullable`).
* **Not on a class.** `@Loggable` marks a method; on a class the compiler refuses it. Mark each method.
* **No source parameter names.** With `args = true` the log shows `arg0`, `arg1`, ...; compiling with
  `-parameters` does not change this.
* **Not on constructors, and not on `abstract` or `native` methods:** the wrapping needs a real method body.
* **No class that already has a field named `logger` or a static initializer.** The build refuses it with a clear
  message instead of producing a broken class.
* **Self-recursion** logs once per level of recursion.

---

The rest of this page is reference.

## Log output and formatting

At build time the handler moves the original method body into a private helper and installs a wrapper under the
original name that logs around a call to the helper. The `KekropLogger` runtime auto-detects SLF4J (only with a
provider: SLF4J's API alone does not count), then Log4j2, then falls back to `java.util.logging`. A `KekropLogger` call returns normally both when the backend throws
and when its arguments are unusable: neither a backend failure nor a bad argument reaches your code.

`KekropLogger` emits **only the message text** — e.g. `OrderService.placeOrder() invoked` and
`OrderService.placeOrder() execution time: 12ms`. The timestamp, the source, the level prefix and the
overall layout are produced by whatever logging backend it resolved to, **not** by Kekrop.

With **no** SLF4J provider and no Log4j2 on the classpath (SLF4J's API alone, as Jetty brings it, prints its own
one-time warning about the missing provider and logs nothing) the runtime falls back to `java.util.logging` (JUL), whose
default `SimpleFormatter` prints a two-line, locale-formatted record and reports the caller as an
internal `KekropLogger` lambda (e.g. `lambda$createLogDelegate$2`) — correct, but unpolished. This is a
common first-run surprise; it is the JUL default, not a Kekrop defect. To control the layout, either:

* put a real backend on your app classpath (SLF4J + Logback, or Log4j2) and configure it as usual — the
  runtime detects and uses it automatically. The smallest one is `slf4j-simple`; add it to the `<dependencies>`:

  ```xml
  <dependency>
    <groupId>org.slf4j</groupId>
    <artifactId>slf4j-simple</artifactId>
    <version>2.0.17</version>
  </dependency>
  ```

  Its optional settings go in `src/main/resources/simplelogger.properties`; this one prints `time level short-name -
  message`, so a line reads `03:54:08 INFO OrderService - OrderService.placeOrder() invoked`:

  ```properties
  org.slf4j.simpleLogger.showDateTime=true
  org.slf4j.simpleLogger.dateTimeFormat=HH:mm:ss
  org.slf4j.simpleLogger.showThreadName=false
  org.slf4j.simpleLogger.showShortLogName=true
  ```

  To see the debug lines (`level = LogLevel.FINE`) add `org.slf4j.simpleLogger.defaultLogLevel=debug`; or
* stay on JUL and override its formatter, e.g. via a system property at launch:

  ```
  -Djava.util.logging.SimpleFormatter.format="[%1$tF %1$tT] [%4$s] %5$s%n"
  ```

  which renders `[2026-07-16 15:30:14] [INFO] OrderService.placeOrder() invoked`.
