/**
 * The framework's metrics API: counter, timer and gauge, with string tags, backed by Micrometer and
 * exposed via the Prometheus text format. {@link org.kekrop.metrics.KekropMetrics} is the entry point
 * (METRICS-API-1); no Micrometer type is ever exposed by this package's public API.
 */
package org.kekrop.metrics;
