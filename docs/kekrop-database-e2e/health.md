### DATABASE-E2E-HEALTH-1 — The health endpoints are proved end to end on the lifecycle-started loader-app against a real PostgreSQL
- **kind:** info
- **depends:** DATABASE-E2E-LOADER-9, MONITOR-HEALTH-1, MONITOR-HEALTH-3, DATABASE-E2E-LOADER-10

The health endpoints of `kekrop-monitor` (MONITOR-HEALTH-1 to MONITOR-HEALTH-3) are proved end to end on the app started through `KekropLifecycle.start(...)` against a real PostgreSQL. To freeze the app mid-startup or mid-shutdown without a flaky `Thread.sleep`, the rig uses the gates of `LoaderConsumerModule` (DATABASE-E2E-LOADER-10).

### DATABASE-E2E-HEALTH-2 — While another module is still initializing live answers 200 and ready answers 503 naming that module DOWN and the open database UP
- **kind:** req
- **depends:** MONITOR-HEALTH-1, MONITOR-HEALTH-2

With `LoaderConsumerModule`'s init gate armed and `KekropLifecycle.start(...)` running on a background thread, `/health/live` answers `200`, and `/health/ready` answers `503` naming the still-initializing consumer module `DOWN` and the already-open database `UP` while the gate holds. Releasing the gate lets startup finish and `/health/ready` reach `200`.

### DATABASE-E2E-HEALTH-3 — After startup ready answers 200 naming every module UP by id and the body carries nothing beyond ids and UP or DOWN
- **kind:** req
- **depends:** MONITOR-HEALTH-3

Once every module has started, `/health/ready` answers `200` and names every module `UP` by id; the body holds no reason, message, version, host or stack trace.

### DATABASE-E2E-HEALTH-4 — Once shutdown begins ready answers 503 naming the shutting-down module DOWN
- **kind:** req
- **depends:** MONITOR-HEALTH-2

With `LoaderConsumerModule`'s shutdown gate armed and `KekropLifecycleHandle#shutdown()` running on a background thread, `/health/ready` answers `503` naming the consumer module `DOWN` while the gate holds.

### DATABASE-E2E-HEALTH-5 — With the database unreachable ready answers 503 with kekrop-database DOWN while live stays 200, and it recovers on the same port without a restart
- **kind:** req
- **depends:** MONITOR-HEALTH-2, MONITOR-READINESS-2, DATABASE-CORE-POOL-4, DATABASE-CORE-MODULE-7

The app's `KekropDatabaseConfig.url` points at an in-test `TcpForwarder` (`org.kekrop.it.loader.app`) relaying to the real server. Stopping the forwarder (its listener and every live relayed socket, both directions) makes `/health/ready` answer `503` with `kekrop-database: DOWN` within the check timeout while `/health/live` stays `200`. Restarting the forwarder on the same bound port, the app's config URL never changing, brings `/health/ready` back to `200`, proving `KekropDatabaseModule`'s dead-connection replacement (`ConnectionPool#reuseOrReplace`) recovers without an app restart.

### DATABASE-E2E-HEALTH-6 — A forwarder stands in for pausing the database because the CI service cannot be paused from a test
- **kind:** info
- **depends:** DATABASE-E2E-HEALTH-5

The real PostgreSQL of the `database-e2e` CI job is a GitLab CI service and cannot be paused or stopped from a test, so the outage is made by relaying the app's connection through a forwarder that the test can stop and restart.

### DATABASE-E2E-HEALTH-7 — The shutting-down state is observable at all only because the monitor is run-first and shuts down last
- **kind:** info
- **depends:** DATABASE-E2E-HEALTH-4, LIFECYCLE-MODULE-7

A run-first module initializes before and shuts down after every other module, so the monitor's own port stays open through every other module's teardown and `/health/ready` can be polled while the consumer module's shutdown gate holds. The consumer module reports `ready()` false from the moment its `shutdown()` begins, the contract every well-behaved participant honours (`KekropDatabaseModule#ready()` does the same); without it the aggregate view would stay `UP` throughout teardown and there would be nothing to observe.
