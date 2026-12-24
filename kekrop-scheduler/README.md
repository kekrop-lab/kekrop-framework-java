# `kekrop-scheduler`: run a static method on a schedule

Put `@Every` on a static method and it runs on a fixed schedule inside your application: every 15 minutes, or every
day at 03:30 UTC. The schedule is in the annotation, so changing it is a rebuild. Jobs run on their own virtual
threads, never overlap, and a failure of one run is logged and counted, not fatal. It works in an application
without a database or a web server.

## Add it to your build

```xml
<properties>
  <kekrop.version>0.46.0</kekrop.version>
  <maven.compiler.release>25</maven.compiler.release>
</properties>

<dependencies>
  <dependency>
    <groupId>org.kekrop.framework</groupId>
    <artifactId>kekrop-scheduler</artifactId>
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

All Kekrop modules and the plugin must have the same version. The build-time part (`kekrop-scheduler-handler`)
is found by the plugin itself; do not add it.

A complete `pom.xml` is in the [root README](../README.md#how-to-connect); the snippet above is only its dependencies and plugin.

## The shortest working example

Every class below is a file in `src/main/java/com/example/` and starts with `package com.example;`; the `mainClass` of the pom is `com.example.Main`.

```java
package com.example;

import java.time.Instant;

import org.kekrop.scheduler.Every;

public final class Jobs {

    private Jobs() {
    }

    @Every(minutes = 15)                         // every 15 minutes, the first run at startup
    static void refreshCache() {
        System.out.println(Instant.now() + " refreshCache");
    }

    @Every(days = 1, atHour = 3, atMinute = 30)  // every day at 03:30 UTC
    static void nightlyReport() {
        System.out.println(Instant.now() + " nightlyReport");
    }
}
```

```java
package com.example;

import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;

public final class Main {

    public static void main(String[] args) throws InterruptedException {
        KekropLifecycleHandle handle = KekropLifecycle.start();               // the scheduler starts with the other modules
        Runtime.getRuntime().addShutdownHook(new Thread(handle::shutdown));   // Ctrl-C and kill stop the jobs cleanly
        Thread.currentThread().join();                                        // keeps the process alive, see below
    }
}
```

Build and run: `mvn package`, then `cd target/app && java -jar *.jar`. The program prints `refreshCache` at once and then
every 15 minutes.

**The scheduler does not keep the process alive.** Its jobs run on virtual threads, which do not hold a program open. A
`main` that ends after `KekropLifecycle.start()` ends the program, usually before the first job has run. A web server
keeps the process alive by itself; without one, end `main` with `Thread.currentThread().join()` as above. Kekrop
installs no shutdown hook of its own, hence the second line of `main`.

**Try a job without waiting for it.** A job is an ordinary static method: call it from a test or from `main`
(`Jobs.nightlyReport()`, the class is in the same package). To see the scheduler itself fire a daily job, set `atHour`
and `atMinute` to a time two minutes ahead (UTC), rebuild and start; set them back afterwards.

## Annotations

| Annotation | What it does | Where | Example |
|---|---|---|---|
| `@Every` | Runs the method on a schedule. The period is `days`, `hours` and `minutes`, which add up (`hours = 1, minutes = 30` is ninety minutes). `atHour` (0 to 23, only with `days > 0`) and `atMinute` (0 to 59, only with `atHour`) fix the runs to a UTC time of day. The method must be `static`, `void`, parameterless and not `private`. | static method | `@Every(hours = 1)` |

`@Every` and [`@Loggable`](../kekrop-logger/README.md) may stand on one method (`@Every(minutes = 1) @Loggable static
void tick()`): every run is then logged, with its elapsed time.

A violation fails the build with a message that names the class, the method and the broken rule: a method that
is not `static`, does not return `void`, takes parameters or is `private`; `days`, `hours` and `minutes` all
`0` or any of them negative; `atHour` without `days > 0` or out of range; `atMinute` without `atHour` or out of
range. A class with an invalid method gets no jobs at all.

## Settings

None. The schedule lives in the annotation only.

## What it does not do

* **Nothing shorter than one minute.** `@Every` has `days`, `hours` and `minutes` and no seconds. For a period in seconds
  use `java.util.concurrent.ScheduledExecutorService` from the JDK (`scheduleAtFixedRate`) in your own code; a thread
  it starts must be stopped by you.
* **No cluster-wide lock.** Every application instance runs every job.
* **No time zones.** Every time is UTC, and there is no daylight-saving handling.
* **No catch-up.** A tick that falls while the previous run of the same job is still going is skipped and counted,
  never queued and never run in parallel.
* **No jobs on an interface, enum or annotation type.** The build fails and tells you to move the job to a plain
  class or a record.
* **No change at run time.** The schedule is in the annotation; there is no key to override it.

### A period in seconds

The JDK does it in your own `main`. Stop your executor before `handle.shutdown()`, so that none of your runs meets a
module that has released its resources. The thread of this executor is not a daemon, so it keeps the process alive
too:

```java
package com.example;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.kekrop.lifecycle.KekropLifecycle;
import org.kekrop.lifecycle.KekropLifecycleHandle;

public final class Main {

    public static void main(String[] args) throws InterruptedException {
        KekropLifecycleHandle handle = KekropLifecycle.start();
        ScheduledExecutorService seconds = Executors.newSingleThreadScheduledExecutor();
        seconds.scheduleAtFixedRate(Jobs::everyFewSeconds, 0, 5, TimeUnit.SECONDS);   // every 5 seconds, the first run now
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            seconds.shutdown();          // first: no further runs of your own job
            handle.shutdown();           // then the Kekrop modules
        }));
        Thread.currentThread().join();
    }
}
```

`Jobs::everyFewSeconds` is a static method of your own, such as `static void everyFewSeconds() { ... }` in `Jobs`.
It is plain JDK: no metrics, no log line, and an exception that escapes it cancels all further runs.

---

## How the schedule works

`@Every` takes the period as `days`, `hours` and `minutes`, which add up (`hours = 1, minutes = 30` is ninety
minutes). `atHour` (0-23, only with `days > 0`) and `atMinute` (0-59, only with `atHour`) anchor the runs to a
UTC time of day. Every time is UTC; there is no daylight-saving handling. The schedule lives in the annotation
only, so changing it is a rebuild.

* Without an anchor the first run is right at startup, then every period counted from the start (fixed rate).
* With an anchor the first run is the next UTC instant that matches it, then every period.
* A tick that falls while the previous run of the same job is still going is skipped and counted, never queued
  and never run in parallel.

## Running

* Jobs start in `started()`, each on its own virtual thread, after every module's `init`.
* `stopping()` lets no new run start and waits, with no timeout, for the runs in progress. It runs on every
  module before any `shutdown()`, so a job never meets a module that has already released its resources.
* An `Exception` from a run is logged at warning with the job id, counted and the schedule goes on. An `Error`
  is not caught: that job ends and the others keep running.
* Every node runs every job; there is no cluster-wide lock.

## Metrics

| Metric | Tags | Meaning |
|---|---|---|
| `scheduler.runs` (counter) | `job`, `outcome` = `success`, `failure` or `skipped` | One verdict per tick. |
| `scheduler.run` (timer) | `job` | Duration of each run that ended normally or with an `Exception`. |

The job id is `<declaring class binary name>#<method name>`; a nested class yields `Outer$Inner#method`.
