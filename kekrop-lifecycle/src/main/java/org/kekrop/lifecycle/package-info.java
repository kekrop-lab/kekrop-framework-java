/**
 * The runtime application-module lifecycle: modules ({@link org.kekrop.lifecycle.KekropModule}) are
 * discovered by {@link org.kekrop.lifecycle.KekropModuleLoader}, ordered by
 * {@link org.kekrop.lifecycle.KekropModuleChain}, and started and shut down through
 * {@link org.kekrop.lifecycle.KekropLifecycle} (LIFECYCLE-STARTUP-1). The module also ships the shared
 * configuration source {@link org.kekrop.lifecycle.KekropConfigSource} (LIFECYCLE-CONFIG-1) and the
 * reading of the config descriptors a module declares
 * ({@link org.kekrop.lifecycle.KekropConfigDescriptorReader}, LIFECYCLE-DESCRIPTOR-1).
 */
package org.kekrop.lifecycle;
