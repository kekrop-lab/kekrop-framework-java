# `kekrop-reference`: reference data on plain enums

Reference data is a list your application defines in code and that never changes while it runs: a permission
catalog, a set of statuses. Write it as an ordinary `enum`, mark it `@ReferenceData`, and read it anywhere with
`References`. Enums from different modules that implement the same interface are merged into **one** list, ordered
by key. Two constants with the same key fail the startup.

No database is involved. The registration is generated at build time, so there is no `META-INF/services` file to
write and no scanning at run time.

## Add it to your build

```xml
<properties>
  <kekrop.version>0.46.0</kekrop.version>
  <maven.compiler.release>25</maven.compiler.release>
</properties>

<dependencies>
  <dependency>
    <groupId>org.kekrop.framework</groupId>
    <artifactId>kekrop-reference</artifactId>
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

All Kekrop modules and the plugin must have the same version. The build-time part (`kekrop-reference-handler`) is
found by the plugin itself; do not add it.

A complete `pom.xml` is in the [root README](../README.md#how-to-connect); the snippet above is only its dependencies and plugin.

## The shortest working example

Every class below is a file in `src/main/java/com/example/` and starts with `package com.example;`; the `mainClass` of the pom is `com.example.Main`.

Declare an interface for the list once, then implement it with enums:

```java
package com.example;

import org.kekrop.reference.KekropReference;

public interface Permission extends KekropReference<String> {
    String code();

    default String key() { return code(); }
}
```

```java
package com.example;

import org.kekrop.reference.ReferenceData;

@ReferenceData
public enum AuthPermission implements Permission {
    USER_READ("user.read"),
    USER_WRITE("user.write");

    private final String code;

    AuthPermission(String code) { this.code = code; }

    public String code() { return code; }
}
```

Read it anywhere (start the application with `KekropLifecycle.start()` first, or the lists are loaded on first
access):

```java
package com.example;

import java.util.List;

import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.paging.KekropPage;
import org.kekrop.reference.References;

public final class Main {

    public static void main(String[] args) {
        KekropLifecycle.start();

        Permission read = References.get(Permission.class, "user.read");   // null when absent
        boolean known   = References.contains(Permission.class, "user.read");
        List<Permission> every = References.all(Permission.class);         // immutable, ordered by key

        KekropPage<Permission> page = References.page(Permission.class, 0, 20);
        KekropPage<Permission> userOnly = References.page(
                Permission.class, p -> p.key().startsWith("user."), 0, 20);
    }
}
```

Build and run: `mvn package`, then `cd target/app && java -jar *.jar`.

Another module adds its own constants to the **same** list by writing another enum that implements `Permission`; the
next section shows the whole project.

## Several Maven modules

The shared interface (`Permission`) goes into a module that all the others depend on, here `permissions`; the
`kekrop-reference` dependency goes there too and reaches the other modules through it. Each module adds its own enum.

**The plugin must run in every module that holds a `@ReferenceData` enum**, not only in the application. An enum in a
module where the plugin did not run would be left out of the list, so the build of a module that depends on it fails:

```
Kekrop found annotated classes that were never processed in these dependencies: com.example:billing:1.0-SNAPSHOT (com.example.billing.BillingPermission is annotated @org.kekrop.reference.ReferenceData). Run the 'generate' goal of kekrop-maven-plugin in each of those modules, or rebuild the artifact with it.
```

So the plugin goes into the parent `pom.xml`, under `<build><plugins>` (not `<pluginManagement>`), and every module
inherits it. The check has limits, for example a `runtime` dependency is not looked at: see
[A module where the plugin did not run](../kekrop-maven-plugin/README.md#a-module-where-the-plugin-did-not-run).

```
lists-parent/
  pom.xml
  permissions/  pom.xml; src/main/java/com/example/permissions/Permission.java and AuthPermission.java
  billing/      pom.xml; src/main/java/com/example/billing/BillingPermission.java
  app/          pom.xml; src/main/java/com/example/Main.java
```

`pom.xml` of `lists-parent`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example</groupId>
  <artifactId>lists-parent</artifactId>
  <version>1.0.0</version>
  <packaging>pom</packaging>
  <properties>
    <maven.compiler.release>25</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    <kekrop.version>0.46.0</kekrop.version>
  </properties>
  <modules>
    <module>permissions</module>
    <module>billing</module>
    <module>app</module>
  </modules>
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
        </executions>
      </plugin>
    </plugins>
  </build>
</project>
```

`permissions/pom.xml`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>com.example</groupId>
    <artifactId>lists-parent</artifactId>
    <version>1.0.0</version>
  </parent>
  <artifactId>permissions</artifactId>
  <dependencies>
    <dependency>
      <groupId>org.kekrop.framework</groupId>
      <artifactId>kekrop-reference</artifactId>
      <version>${kekrop.version}</version>
    </dependency>
  </dependencies>
</project>
```

`billing/pom.xml` depends on `permissions`:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>com.example</groupId>
    <artifactId>lists-parent</artifactId>
    <version>1.0.0</version>
  </parent>
  <artifactId>billing</artifactId>
  <dependencies>
    <dependency>
      <groupId>com.example</groupId>
      <artifactId>permissions</artifactId>
      <version>${project.version}</version>
    </dependency>
  </dependencies>
</project>
```

`app/pom.xml` adds the runnable `target/app/`; the plugin and its version come from the parent:

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <parent>
    <groupId>com.example</groupId>
    <artifactId>lists-parent</artifactId>
    <version>1.0.0</version>
  </parent>
  <artifactId>app</artifactId>
  <dependencies>
    <dependency>
      <groupId>com.example</groupId>
      <artifactId>billing</artifactId>
      <version>${project.version}</version>
    </dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin>
        <groupId>org.kekrop.framework</groupId>
        <artifactId>kekrop-maven-plugin</artifactId>
        <executions>
          <execution>
            <id>app</id>
            <goals>
              <goal>package-app</goal>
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

`billing/src/main/java/com/example/billing/BillingPermission.java`:

```java
package com.example.billing;

import com.example.permissions.Permission;
import org.kekrop.reference.ReferenceData;

@ReferenceData
public enum BillingPermission implements Permission {
    INVOICE_READ("invoice.read"),
    INVOICE_PAY("invoice.pay");

    private final String code;

    BillingPermission(String code) { this.code = code; }

    public String code() { return code; }
}
```

In `permissions`, the two files of the first example start with `package com.example.permissions;` instead.
`app/src/main/java/com/example/Main.java` reads the list of all modules:

```java
package com.example;

import java.util.List;

import com.example.permissions.Permission;
import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.reference.References;

public final class Main {

    public static void main(String[] args) {
        KekropLifecycle.start();
        List<Permission> every = References.all(Permission.class);
        System.out.println(every);
    }
}
```

It prints `[INVOICE_PAY, INVOICE_READ, USER_READ, USER_WRITE]`: the constants of both modules, ordered by key.

## A fixed order of your own

The list is ordered by the key. With `String` keys `PAID` comes before `PLACED`. To keep an order you choose, such as
the steps of an order, use an `Integer` key:

```java
package com.example;

import org.kekrop.reference.KekropReference;

public interface OrderStatusItem extends KekropReference<Integer> {
    String label();
}
```

```java
package com.example;

import org.kekrop.reference.ReferenceData;

@ReferenceData
public enum OrderStatus implements OrderStatusItem {
    PLACED(10, "Placed"),
    PAID(20, "Paid"),
    SHIPPED(30, "Shipped");        // a new step later: pick 25 and it lands between PAID and SHIPPED

    private final int rank;
    private final String label;

    OrderStatus(int rank, String label) {
        this.rank = rank;
        this.label = label;
    }

    public Integer key() { return rank; }

    public String label() { return label; }
}
```

`References.all(OrderStatusItem.class)` returns `PLACED, PAID, SHIPPED`; `References.get(OrderStatusItem.class, 20)`
returns `PAID`.

## In a web route and in a database column

A route can return the list as it is. A page of the status list above, `References.page(OrderStatusItem.class, 0, 20)`,
is written as the names of the constants; the key and the label are not written:

```
{"items":["PLACED","PAID","SHIPPED"],"countTotal":3}
```

If a client needs the key and the label, map the elements to a record of your own and return a `List` of it:

```java
package com.example;

public record StatusView(int key, String label) {
}
```

```java
package com.example;

import java.util.List;

import org.kekrop.reference.References;
import org.kekrop.web.Get;
import org.kekrop.web.Route;

@Route("/statuses")
public final class StatusRoutes {

    private StatusRoutes() {
    }

    @Get
    public static List<StatusView> all() {
        return References.all(OrderStatusItem.class).stream()
                .map(status -> new StatusView(status.key(), status.label()))
                .toList();
    }
}
```

It answers `[{"key":10,"label":"Placed"},{"key":20,"label":"Paid"},{"key":30,"label":"Shipped"}]`.

**One enum can be reference data, a database column and a member of a JSON body at once.** `OrderStatus` may be the
type of a field `@Attribute(type = ColumnType.ENUM)` in an entity and of a member of a record that a route takes or
returns; the column and the JSON both hold the name of the constant (`PAID`), and an unknown name in a request is
answered `422`.

## Annotations

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@ReferenceData` | Registers the enum's constants in the list of every interface in its hierarchy that extends `KekropReference`. The build fails when it is not on an `enum`, or when the enum implements no such interface. | enum | `@ReferenceData enum AuthPermission implements Permission {...}` |

## Rules

* The list is identified by the **interface** (`Permission.class`). An enum joins every interface in its
  hierarchy that extends `KekropReference`: an enum implementing two such interfaces appears in both lists, and one
  implementing a sub-interface appears in the sub-interface's list and its parent's.
* The key type must be `Comparable`. The list is ordered by it, not by which module registered first.
* A key must be unique across **every** enum contributing to one list. A duplicate fails with a message naming both
  constants and their enums.
* `page` is 0-based and `size` is at least 1; a violation throws `org.kekrop.paging.KekropPagingException`. A page
  past the end has no items but still reports the total. In the filtered overload the filter runs **before** paging,
  so `countTotal()` counts the matching elements only.
* A type no enum contributed to is an empty list, not an error.
* A web route that returns `KekropPage<Permission>` works as it is (see above for the JSON).

## Settings

None.

## What it does not do

* **The lists are fixed.** They are built from code, once, and are immutable afterwards. There is no way to add or
  change an entry at run time, and nothing is read from a database or a file.
* **Not for data that users edit.** Use [`kekrop-database`](../kekrop-database/README.md) for that.

## When it loads, and what a duplicate looks like

The lists are built lazily, exactly once, thread-safely, on first access, and are immutable afterwards.
If your application starts through `kekrop-lifecycle`, the `kekrop-reference` module (found by
`ServiceLoader`, id `kekrop-reference`) forces that load during `init`, so a duplicate key aborts
**startup**; without the lifecycle loader the same `KekropReferenceException` is thrown at the first
access.
