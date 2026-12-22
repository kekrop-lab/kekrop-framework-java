/**
 * The database-dialect SPI seam ({@code DATABASE-CORE-DIALECT-1}): {@link
 * org.kekrop.database.core.dialect.Dialect} is the vendor-owned contract that keeps {@code
 * kekrop-database-core} {@code if(postgres)}-free, and {@link
 * org.kekrop.database.core.dialect.DialectResolver} discovers and selects the implementation to use via
 * {@link java.util.ServiceLoader}.
 */
package org.kekrop.database.core.dialect;
