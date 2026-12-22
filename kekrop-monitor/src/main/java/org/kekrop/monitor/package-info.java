/**
 * The framework's own health/readiness service port: a separate,
 * infrastructure-only HTTP port served by the JDK's own {@code com.sun.net.httpserver}, never Jetty
 * and never {@code kekrop-web}. {@link org.kekrop.monitor.KekropMonitorModule} is the entry point — a
 * run-first {@link org.kekrop.lifecycle.KekropModule} that opens {@code GET /health/live} (the process
 * is up) and {@code GET /health/ready} (every running module's own
 * {@link org.kekrop.lifecycle.KekropModule#ready()}, polled in parallel through
 * {@link org.kekrop.lifecycle.KekropRunningModules}, bounded by a configurable timeout). Configuration
 * ({@link org.kekrop.monitor.config.KekropMonitorConfig}) is read through the shared
 * {@link org.kekrop.lifecycle.KekropConfigSource} at the {@code monitor} prefix.
 */
package org.kekrop.monitor;
