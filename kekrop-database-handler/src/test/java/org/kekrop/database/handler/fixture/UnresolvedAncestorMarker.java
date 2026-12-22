package org.kekrop.database.handler.fixture;

/**
 * An empty marker interface, the engine-integration harness's controlled unresolvable
 * interface ancestor: the test deliberately does NOT copy a compiled {@code
 * UnresolvedAncestorMarker.class} into the staged run's classes folder, simulating a superinterface
 * ancestor that lives outside this build (e.g. a JDK interface such as {@code java.io.Serializable}). See
 * {@link UnresolvedInterfaceEntity}.
 */
public interface UnresolvedAncestorMarker {}
