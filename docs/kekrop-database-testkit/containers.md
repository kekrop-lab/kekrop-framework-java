### DATABASE-TESTKIT-CONTAINERS-1 — The container mode is available exactly when the PostgreSQL container class is on the classpath, and no Docker daemon is probed
- **kind:** req

`TestcontainersDatabaseProvider.isAvailable()` asks the injected probe whether `org.testcontainers.containers.PostgreSQLContainer` is present and stops there. The real probe loads the class without initializing it, and a `LinkageError` (a half-present Testcontainers) counts as absent, exactly like a `ClassNotFoundException`. It never contacts Docker. The probed class is the PostgreSQL container, not a core Testcontainers type, because a project can have `org.testcontainers:testcontainers` without `org.testcontainers:postgresql`.

### DATABASE-TESTKIT-CONTAINERS-2 — Availability is not a Docker probe because it must be cheap and a failing selected mode is clearer than a silent fall-through
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-1

The `TestDatabaseProvider` contract requires `isAvailable()` to be cheap and side-effect free, and Testcontainers' own daemon discovery is neither (it builds a docker client and may start its companion container). A selected mode that fails loudly because Docker is not running is better than a silent fall-through to "no database available", which would bury the real cause under a remedy list.

### DATABASE-TESTKIT-CONTAINERS-3 — With Testcontainers absent, constructing, probing, closing and selecting the provider never throw a linkage error
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-1, DATABASE-TESTKIT-CONTAINERS-5

On a test classpath with all four `org.testcontainers:*` artifacts removed, the container provider is constructed, reports itself unavailable instead of broken, is closed safely without having been acquired and is passed over by the selector; a named database still serves; with nothing named the failure still names both remedies; pinning the missing container mode fails with its remedy. This is the state most consumers are in on every run, and DATABASE-TESTKIT-CONTAINERS-5 runs it on a second classpath in the same build.

### DATABASE-TESTKIT-CONTAINERS-4 — Every Testcontainers type is confined to TestcontainersPostgres behind the ContainerHandle seam
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-3

`TestcontainersPostgres` is the only class that names a Testcontainers type. What holds the optional-dependency boundary is `ContainerHandle`, which keeps Testcontainers out of every signature the provider can see.

### DATABASE-TESTKIT-CONTAINERS-5 — The pom excludes all four Testcontainers artifacts in a second surefire execution
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-3

Execution `without-testcontainers` (phase `test`) runs only the absent-classpath suite, with `classpathDependencyExcludes` for `org.testcontainers:postgresql`, `:jdbc`, `:database-commons` and `:testcontainers`; `default-test` excludes that suite. The tree is postgresql, jdbc, database-commons, testcontainers, every hop compile-scoped, and the exclusion matches element by element on `groupId:artifactId`, never transitively. Naming only the two ends left the execution running against the half-removed library it exists to rule out. One `mvn verify` covers both classpaths.

### DATABASE-TESTKIT-CONTAINERS-6 — Two oracles guard the exclusion list: a per-class map and a list-free classpath reader
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-5

The per-class map in the absent-classpath suite probes one verified class per excluded artifact (`PostgreSQLContainer`, `JdbcDatabaseContainer`, `ScriptUtils`, `DockerImageName`) and gives a precise diagnostic for a named artifact whose two entries disagree. The list-free reader asks the running JVM for its classpath and refuses any `org.testcontainers` entry, catching a new group module arriving transitively on a version bump; its `isTheRealTestClasspath()` precondition stops it from checking nothing, and its mirror in the default execution proves it finds those artifacts when present. Neither half is evidence alone.

### DATABASE-TESTKIT-CONTAINERS-8 — The default container image is the exact pin, never a floating tag
- **kind:** req
- **depends:** INFRA-GITLAB-15

`TestcontainersDatabaseProvider.DEFAULT_IMAGE` is the exact image pin recorded in INFRA-GITLAB-15, and a fixture whose builder never calls `containerImage(...)` starts exactly that, never a floating tag. The constant is public so a consumer can say "the framework's pin, explicitly".

### DATABASE-TESTKIT-CONTAINERS-9 — The default is an exact tag so that what is tested is what is claimed
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-8, DATABASE-IT-SETTINGS-4, INFRA-GITLAB-15

It is the same tag as the CI `postgres` service and as `kekrop-database-it`'s local default, which reads this constant (DATABASE-IT-SETTINGS-4); the pin and the rule that all places change together are INFRA-GITLAB-15. A consumer who expresses no opinion inherits a pin, not a moving target.

### DATABASE-TESTKIT-CONTAINERS-10 — A consumer may override the image with any tagged or digested reference
- **kind:** req

`KekropDatabaseExtension.Builder#containerImage(String)` replaces the default and the provider starts the image it was given. No image is policed: `pgvector/pgvector:pg17`, `postgis/postgis` or an internal mirror are accepted, and a reference with a registry port and a tag (`localhost:5000/postgres:16`) is accepted too.

### DATABASE-TESTKIT-CONTAINERS-11 — A blank image or an image naming no tag or digest is refused at build() and at the provider constructor
- **kind:** req

Both `Builder.build()` and `new TestcontainersDatabaseProvider(image)` throw `KekropTestkitException` for a blank image and for one that names neither a tag nor a digest, with messages naming the offending value and the accepted forms (`<image>:<tag>`, `<image>@sha256:<digest>`) or leaving `containerImage(...)` unset. The builder check makes the mistake surface where the caller wrote it, not at the first `beforeAll`; the rule itself lives once in `TestcontainersDatabaseProvider.isUnpinnedImage`, so the two sites cannot drift.

### DATABASE-TESTKIT-CONTAINERS-12 — Only the last path segment of an image reference is examined for a tag
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-11

A colon earlier in a reference belongs to a registry host's port: `localhost:5000/postgres` names no tag and is refused, while `localhost:5000/postgres:16` is tagged and accepted. Testing the whole string for `:` would get both backwards.

### DATABASE-TESTKIT-CONTAINERS-13 — A delimiter is not a value: an empty tag or an incomplete digest is not a pin
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-11

`postgres:` and `postgres@` are refused, and so are `postgres@sha256:` and `postgres@:`: a digest is `algorithm:encoded` by definition (OCI), so an empty half names no image. Which digests are acceptable is not the module's opinion.

### DATABASE-TESTKIT-CONTAINERS-14 — The image is overridable because a consumer runs its own PostgreSQL version, but an override must make a choice
- **kind:** info

Refusing the override would leave a consumer no option but to abandon the testkit, so which image is right is not policed. The tag-or-digest requirement is a different axis: a bare `postgres` is resolved by docker as the floating `:latest`, exactly the drift the exact default exists to avoid, so the check requires that a choice was made and does not decide what it should be. What stays fixed is the default.

### DATABASE-TESTKIT-CONTAINERS-15 — acquire obtains the shared container for the configured image through the starter and wraps a start failure naming both usual causes
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-22

`acquire()` obtains the container for the configured image from the JVM-wide share (DATABASE-TESTKIT-CONTAINERS-22), starting it through the `ContainerStarter` only when no container for that image exists yet, and returns that container's settings. A `RuntimeException` from the start becomes a `KekropTestkitException` with the failure as cause and a message naming the image, the two causes that explain almost every occurrence (no reachable Docker daemon, or an image that cannot be pulled) and the two exits: name a database, or pin `mode(TestDatabaseMode.ENVIRONMENT)`.

### DATABASE-TESTKIT-CONTAINERS-16 — Starting the PostgreSQL container itself needs no JDBC driver; the readiness probe after it does
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-30

A fact about this container type, not an assumption: `PostgreSQLContainer` overrides the connection-based readiness probe of `JdbcDatabaseContainer` with a log-message wait strategy (verified against `PostgreSQLContainer#waitUntilContainerStarted` in the pinned version and by an actual driverless start on the module's own classpath). That wait alone is not enough on Docker Desktop (DATABASE-TESTKIT-CONTAINERS-30), so the testkit adds its own connect probe after the start, and that probe opens real JDBC connections: a driver is needed from the first acquisition (without one the start fails at once, not after the deadline), and the consumer's dialect module supplies it.

### DATABASE-TESTKIT-CONTAINERS-17 — close releases the provider without stopping the shared container and is idempotent
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-22, DATABASE-TESTKIT-CONTAINERS-23

`close()` ends this provider's hold on the container and never stops it: the container is shared with every other fixture of the JVM and ends with the JVM (DATABASE-TESTKIT-CONTAINERS-23). It is a no-op when `acquire()` never ran or failed, and a second `close()` changes nothing. After `close()` the provider may `acquire()` again and is served the same container for its image.

### DATABASE-TESTKIT-CONTAINERS-18 — A second acquire on the same provider instance is refused
- **kind:** req

`acquire()` throws `KekropTestkitException` ("This provider has already started a container; acquire() is called at most once per provider instance. Close it before acquiring again.") when a container is already held. The seam contract and the fixture already guarantee one call; the guard exists so that a misuse of that contract fails at the call that commits it instead of being silently served.

### DATABASE-TESTKIT-CONTAINERS-19 — The container provider names itself "testcontainers" and its remedy names the image
- **kind:** req

`id()` is `"testcontainers"` (`TestcontainersDatabaseProvider.ID`). `remedy()` says to add `org.testcontainers:postgresql` at test scope (the testkit declares it `provided`, so it is deliberately not inherited) and have a Docker daemon reachable, and that the testkit will then start the configured image itself.

### DATABASE-TESTKIT-CONTAINERS-20 — Acquiring without Testcontainers on the classpath fails with an addressed message
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-1

`acquire()` on an unavailable provider throws `KekropTestkitException` "Testcontainers is not on the classpath: " followed by the remedy. The selector never does this, but a direct caller might, and an addressed message beats a `NoClassDefFoundError` thrown three frames deeper.

### DATABASE-TESTKIT-CONTAINERS-21 — The container image is declared a compatible substitute for postgres
- **kind:** info

`TestcontainersPostgres.start` parses the image with `asCompatibleSubstituteFor("postgres")`. Without it Testcontainers refuses any image whose name is not literally `postgres`, which would make the consumer-facing override useless for the images consumers actually run (`pgvector/pgvector`, `postgis/postgis`, an internal mirror). Naming an image at all is already the caller's assertion that it speaks PostgreSQL. The container is started and awaited until it accepts connections.

### DATABASE-TESTKIT-CONTAINERS-22 — Each distinct image has one container per test JVM, shared by every fixture of that JVM
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-15

The first acquisition of an image starts its container; every later acquisition of the same image reference in the same JVM, from any fixture, is served the same container's settings without a start. A different image reference has its own container. Releasing a fixture's provider leaves the container running for the fixtures that follow.

### DATABASE-TESTKIT-CONTAINERS-23 — The shared containers are stopped when the test JVM exits
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-17, DATABASE-TESTKIT-CONTAINERS-22

A JVM shutdown hook stops every container the share started. The release of a class's provider stops none (DATABASE-TESTKIT-CONTAINERS-17).

### DATABASE-TESTKIT-CONTAINERS-24 — The Testcontainers reaper is the backstop for a JVM that is killed
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-23

A killed JVM runs no shutdown hook, so its containers outlive it until Testcontainers' own reaper removes them. The testkit adds no cleanup of its own for that case.

### DATABASE-TESTKIT-CONTAINERS-25 — A failed start is remembered per image for the JVM's lifetime and every later acquisition of that image fails at once
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-15, DATABASE-TESTKIT-CONTAINERS-22

After the start of an image fails, every later acquisition of that image in the same JVM throws `KekropTestkitException` with the original start failure as its cause and does not call the starter again. A different image is not affected and starts normally.

### DATABASE-TESTKIT-CONTAINERS-26 — A failed start is not retried because every retry against an unreachable Docker daemon costs a full start timeout
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-25

Without the memory each test class of a module would wait out its own start timeout when Docker is down, stretching the run by that timeout times the number of classes. Starting again needs a new JVM.

### DATABASE-TESTKIT-CONTAINERS-27 — Acquiring the shared container is thread-safe
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-22, DATABASE-TESTKIT-CONTAINERS-25

Two fixtures acquiring the same image concurrently start one container and are both served its settings. When that start fails, both see the remembered failure (DATABASE-TESTKIT-CONTAINERS-25).

### DATABASE-TESTKIT-CONTAINERS-28 — Sharing the container leaves isolation per test, and IT classes must not run in parallel against it
- **kind:** info
- **depends:** DATABASE-TESTKIT-CONTAINERS-22, DATABASE-TESTKIT-FIXTURE-2, DATABASE-TESTKIT-FIXTURE-11, DATABASE-TESTKIT-FIXTURE-14

Isolation is the reset before every test (the data reset or the full path), which the shared container does not change (DATABASE-TESTKIT-FIXTURE-2); a local run therefore matches CI, where every class of a job already shares one service database. The schema records of DATABASE-TESTKIT-FIXTURE-14 are per JVM, as the container is: a second JVM, with its own container or against a shared stand, starts with no record. For the same reason parallel execution of IT classes against the shared database is not supported: one test's reset would wipe the data or the schema of a class running at the same time. Nothing detects parallel execution.

### DATABASE-TESTKIT-CONTAINERS-29 — In container mode the settings carry the container's JDBC URL with SSL and GSS negotiation off and explicit connect and socket timeouts
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-15

`TestcontainersPostgres.settings()` returns the container's JDBC URL with `sslmode=disable`, `gssEncMode=disable`, `connectTimeout=60` and `socketTimeout=300` (seconds) added. There is no SSL or GSS negotiation against the local container, whose 5 s negotiation timeout plus plain fallback stalled through the Docker port proxy on a loaded host; the explicit timeouts make a transient stall wait while a real hang still fails. The environment mode's user-supplied URL is never touched.

### DATABASE-TESTKIT-CONTAINERS-30 — After the container starts and before its settings are handed out, a bounded connect probe waits until a real JDBC connection succeeds
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-29, DATABASE-TESTKIT-CONTAINERS-22

Before its settings are returned, the `TestcontainersPostgres` start loops real JDBC connects with the DATABASE-TESTKIT-CONTAINERS-29 URL, 60 s deadline; an attempt in flight is bounded by `connectTimeout`, so a probe takes up to about 120 s. Only transport failures of connecting are retried, never a query: SQLState class `08`, or an `IOException` cause. Any other failure (missing driver, class `28`, `3D000`) fails at once with a `KekropTestkitException` carrying the cause, with no recreation. If the deadline passes with transport failures only, the start stops that container and probes one fresh container, once (worst case about 240 s). If that also reaches the deadline, it names its last failure as cause and carries the first's as suppressed; a failing stop is suppressed too. Why: Docker Desktop's port proxy can keep resetting a ready container's connections, which waiting cannot cure. The shared container (DATABASE-TESTKIT-CONTAINERS-22) is still started once per share.

### DATABASE-TESTKIT-CONTAINERS-31 — In container mode every later connection establishment of the fixture applies the same transport-only retry with a 20 s per-connect deadline
- **kind:** req
- **depends:** DATABASE-TESTKIT-CONTAINERS-30, DATABASE-TESTKIT-CONTAINERS-29

The port-proxy transport reset can hit any later connect. So in container mode the class reset connection and the `DataSource` the per-test `KekropDatabase` is opened through (`KekropDatabase.open(DataSource, config)`, connecting with the DATABASE-TESTKIT-CONTAINERS-29 settings) both establish every connection with the retry rule of DATABASE-TESTKIT-CONTAINERS-30, through the same `ConnectProbe`: only SQLState class `08` or an `IOException` cause is retried, with a short backoff; anything else fails at once. `RetryingDataSource` throws only `SQLException`, never the unchecked testkit exception: a non-transport failure is rethrown as the original; at the 20 s deadline an `SQLException` names the deadline and the last failure, which is its cause; an interrupt restores the flag and throws `SQLException`. The deadline only decides when retries stop: an attempt in flight is bounded by `connectTimeout` (60 s), so one connect can take about 80 s. The pool and environment mode are unchanged.
