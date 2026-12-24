# `kekrop-maven-plugin`: runs the code generation in your build

The plugin is what makes Kekrop annotations work. Right after your code is compiled, its goal `generate` reads the
compiled classes, runs the build-time handlers of the features you use (found through the dependencies you
declared), and rewrites only the classes that need it. Your sources are not touched. It also has goals to write a
configuration example, to package a runnable application, and to seal schema changes.

## Add it to your build

```xml
<properties>
  <kekrop.version>0.46.0</kekrop.version>
</properties>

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
```

Declare it once per Maven module that holds annotated classes, together with the dependency of each feature you use
(`kekrop-web-core`, `kekrop-database-postgres`, `kekrop-logger`, ...). In a project of several modules put it in the
parent `pom.xml`, under `<build><plugins>`, so that every module inherits it: in a module where it did not run the
generated code is missing (see [below](#a-module-where-the-plugin-did-not-run)). Nothing goes under the
plugin's `<dependencies>`: the handler of each feature is found from a descriptor that the feature's jar carries.

**All Kekrop modules and the plugin must have the same version.** A handler of another version than the plugin
fails the build, before any handler runs, with a message that starts `Kekrop version mismatch` and names the jar,
the handler and the plugin version. It is never downgraded to a warning, because such a handler would run against
the plugin's own engine and give a linkage error or silently different code. Fix it by using one shared property,
`kekrop.version`. The check covers `generate`, `generate-test` and `seal-schema-changes`.

A complete `pom.xml` is in the [root README](../README.md#how-to-connect); the snippet above is only its dependencies and plugin.

## A module where the plugin did not run

`generate` marks every module it processed with `META-INF/kekrop/processed.properties`. It also looks at each
dependency on the module's compile classpath, a jar or another module of the same build. A dependency without the
mark that has classes with Kekrop annotations (those of your own features included) fails the build, before anything
is generated:

```
Kekrop found annotated classes that were never processed in these dependencies: com.example:billing:1.0-SNAPSHOT (com.example.billing.BillingPermission is annotated @org.kekrop.reference.ReferenceData). Run the 'generate' goal of kekrop-maven-plugin in each of those modules, or rebuild the artifact with it.
```

The message lists every such dependency, with one of its classes for each. What to do:

* **A module of your project:** add the plugin with the `generate` execution to it, or move the plugin into the parent
  `pom.xml`, then build again.
* **A jar from a repository:** rebuild and publish it with the plugin.

It is an error, not a warning, and no setting turns it off. A dependency without Kekrop annotations, such as an
ordinary third-party library, never fails the build.

**Not every case is caught:**

* Only `generate` checks. If no module that depends on the forgotten one runs it, nothing is reported.
* Dependencies of `runtime` and `test` scope are not looked at.
* A shaded jar that holds another module's mark is skipped.
* If you remove the plugin from a module and build without `mvn clean`, the old mark stays and hides it.
* The mark does not say which handlers ran. A forgotten handler is a warning in the build of that module itself.

## The shortest working example

Add the plugin and a feature, annotate a class, run `mvn package`. For example with `kekrop-logger`:

```java
public class OrderService {
    @Loggable
    public void placeOrder() { /* ... */ }
}
```

The class in `target/classes` now logs around `placeOrder()`. The first steps of each feature are in its own README,
for example [`kekrop-web`](../kekrop-web/README.md), [`kekrop-database`](../kekrop-database/README.md) and
[`kekrop-logger`](../kekrop-logger/README.md).

## Annotations

None. The plugin has goals instead:

| Goal | Default phase | What it does |
|---|---|---|
| `generate` | `process-classes` | Checks the dependencies, then runs the handlers over `target/classes`. |
| `generate-test` | `process-test-classes` | Runs the handlers over `target/test-classes`, without the dependency check. |
| `config-example` | `process-classes` | Writes `target/kekrop.properties.example`. |
| `package-app` | `package` | Packages a runnable application under `target/app/`. |
| `seal-schema-changes` | none | Turns the pending schema change log into a release file. |

A goal with a default phase runs there only when an `<execution>` names it, or when you call it by hand, for example
`mvn kekrop:config-example`.

`generate` can be run again without `mvn clean`, also after a build that failed or was interrupted: it keeps an
untouched copy of the compiled classes under `target/kekrop/pristine` (`target/kekrop/pristine-test` for
`generate-test`) and starts from it. If the build fails with a message that asks for `mvn clean`, run it and build
again. Run `mvn clean` once after changing to an older plugin version, too.

## Settings

| Parameter | Goal | Default | Meaning |
|---|---|---|---|
| `mainClass` (`-Dkekrop.mainClass`) | `package-app` | required | The class with your `main` method. |
| `outputDirectory` | `package-app` | `${project.build.directory}/app` | Where the runnable copy is written. |

## What it does not do

* **No merged or shaded jar.** The framework finds its parts (handlers, configuration descriptors, generated
  registrars) through same-named `META-INF` resources spread over several jars; a merged jar keeps one copy of each
  path and silently drops a module. Every dependency stays its own file.
* **No container image.** `package-app` makes `target/app/`; building an image from it is yours.
* **No change to your own jar.** `package-app` only reads `target/<finalName>.jar` and writes a separate copy.
* **No code in your application's runtime.** The plugin runs in your build only.

---

The rest of this page describes the goals in detail.

## `generate-test`: routes and annotated classes under `src/test/java`

`kekrop:generate-test` runs the same pipeline as `generate` over `target/test-classes`. A `@Route` controller (or any
other annotated class) declared under `src/test/java` is woven and can be exercised in-process over real HTTP,
without ever being shipped as a production route. Enable it with an `<execution>` that names the `generate-test`
goal. It shares the plugin's configuration with `generate`. The main jar is unchanged: this goal never reads,
writes or restores anything under `target/classes`. A test-declared route with the same path and verb as a
production one fails the server start once both are on the test classpath, so give a test-only route its own path
prefix.

## `config-example`: the settings of your application

`kekrop:config-example` writes `target/kekrop.properties.example` from the configuration descriptors of every Kekrop
module on the **runtime** classpath of your application, so the file always lists what you really have. Every key is
written commented out, grouped by module, with its type, description and the environment variable that overrides it;
a secret key shows no default. An application whose classpath carries no descriptor gets no file.

## `package-app`: a runnable application

`kekrop:package-app` packages your project's own jar into a runnable copy under `target/app/`: a thin jar with
`Main-Class` and `Class-Path` manifest entries, plus a `lib/` directory with your resolved runtime dependencies.

```xml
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
        <goal>package-app</goal>
      </goals>
      <configuration>
        <mainClass>com.example.Main</mainClass>
      </configuration>
    </execution>
  </executions>
</plugin>
```

After `mvn package`, `target/app/` holds `<finalName>.jar` and `lib/<groupId>-<artifactId>-<version>[-<classifier>].jar`
for every runtime dependency. Run it with:

```sh
cd target/app
java -jar <finalName>.jar
```

The goal owns `target/app/` and clears it before every write, so a removed dependency never lingers. It refuses,
before touching the filesystem, when `outputDirectory` resolves to your project's base directory or to any ancestor
of it, because wiping either would destroy your sources. Any other location is fine, for example
`<outputDirectory>${project.build.directory}/dist</outputDirectory>`. The thin jar and the `lib/` directory change at
different speeds, which is a natural split if you build a container image yourself.

## `seal-schema-changes`: the release step of the database change log

`mvn kekrop:seal-schema-changes` is run once, by hand, in your release step. It is never bound to a phase. See
[Schema changes](../kekrop-database/SCHEMA-CHANGES.md#the-release-step).

## Wiring a handler by hand

A feature's jar carries `META-INF/kekrop/handler.properties`, which names its handler, and the plugin resolves it by
itself. If you write your own annotation and handler and your library ships no such descriptor, list your handler
module under the plugin's own `<dependencies>`; it is visible only to the plugin at build time and never ships.
The same is allowed beside a descriptor, with the same result (the handler runs once). See
[`HANDLERS.md`](../HANDLERS.md#4-package-and-wire-it).

```xml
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
  <dependencies>
    <dependency>
      <groupId>com.example</groupId>
      <artifactId>my-feature-handler</artifactId>
      <version>${kekrop.version}</version>
    </dependency>
  </dependencies>
</plugin>
```

## How the generated registrations are found

After the handlers ran, the plugin scans the compiled classes once for classes that implement one of a fixed set of
registrar interfaces (the database's `KekropEntityRegistrar`, the web's `KekropWebRouteRegistrar` and
`KekropSocketRouteRegistrar`, the scheduler's `KekropJobRegistrar`) and writes the `META-INF/services/...` file that
`ServiceLoader` needs at run time. It reads the classes by name through the JDK Class-File API and never loads them.
