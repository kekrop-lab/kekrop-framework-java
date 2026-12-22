/**
 * The {@code database-controller} feature's build-time codegen handler ({@code DATABASE-HANDLER-STRUCTURE-1}
 * and {@code DATABASE-FEATURE-1}): {@link org.kekrop.database.handler.TableHandler} reacts
 * to {@code @Table}/{@code @Attribute}-annotated entity classes and generates the {@link
 * org.kekrop.database.KekropEntity} contract-method overrides, as model AST lowered by the
 * write-side compiler.
 *
 * <p>Build-time only, never ships into the app runtime — the usual handler-module wiring
 * ({@code FRAMEWORK-DISCOVERY-4}): it depends on {@code kekrop-engine}/{@code kekrop-model} and on the
 * api module so the annotations it {@code handles} are on its own classpath.
 */
package org.kekrop.database.handler;
