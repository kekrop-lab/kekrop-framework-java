package org.kekrop.database.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Dependency-direction guard (Bucket-A sweep, {@code DATABASE-CORE-STRUCTURE-2}):
 * {@code kekrop-database-core} is the neutral engine module and MUST NEVER gain {@code kekrop-bytecode}/
 * {@code kekrop-engine}/{@code kekrop-model} or the raw ObjectWeb ASM library on its resolved
 * classpath — codegen/ASM must never leak into the app runtime ({@code FRAMEWORK-DISCOVERY-4}). The
 * module's {@code pom.xml} already enforces this at compile time (none of those artifacts are declared
 * dependencies, so a source file importing from them would not even compile), but that fact was never
 * pinned as a machine-checked test anywhere in the quad — this closes that gap by asserting it
 * against the REAL resolved classpath at test time, so a future accidental (possibly transitive)
 * dependency addition fails a test before a single line of code ever references it.
 */
@DisplayName("kekrop-database-core dependency-direction guard")
class DependencyDirectionGuardTest {

    /**
     * Lower-case, {@code /}-normalized substrings that must never appear in a classpath entry: the three
     * frozen codegen modules (matched whether present as a reactor {@code target/classes} directory or a
     * published jar) and the ObjectWeb ASM group path (matched via its Maven-repository layout, {@code
     * org/ow2/asm/...}) — the raw ASM library this feature must never touch even without going through
     * {@code kekrop-bytecode}.
     */
    private static final List<String> FORBIDDEN_MARKERS =
            List.of("kekrop-bytecode", "kekrop-engine", "kekrop-model", "org/ow2/asm");

    @Test
    @DisplayName(
            "the resolved test classpath carries no kekrop-bytecode/-engine/-model or ObjectWeb ASM entry")
    void classpathCarriesNoCodegenOrAsmDependency() {
        String classpath = System.getProperty("java.class.path", "");
        List<String> entries = Arrays.asList(classpath.split(File.pathSeparator));

        List<String> offenders =
                entries.stream()
                        .map(entry -> entry.replace('\\', '/').toLowerCase(Locale.ROOT))
                        .filter(entry -> FORBIDDEN_MARKERS.stream().anyMatch(entry::contains))
                        .toList();

        assertThat(offenders)
                .as(
                        "kekrop-database-core must never depend, directly or transitively, on "
                                + "kekrop-bytecode/-engine/-model or the raw ObjectWeb ASM library — codegen/ASM must "
                                + "never leak into the app runtime (DATABASE-CORE-STRUCTURE-2)")
                .isEmpty();
    }

    // --- DATABASE-CORE-STRUCTURE-3: no JDBC driver on the resolved classpath
    // ----------------------------

    /**
     * Maven-repository-layout fragments of the common JDBC driver artifacts (matched in a lower-case,
     * {@code /}-normalized classpath entry), so a driver pulled in directly or transitively fails the guard.
     */
    private static final List<String> JDBC_DRIVER_MARKERS =
            List.of(
                    "org/postgresql/",
                    "com/mysql/",
                    "mysql-connector",
                    "org/mariadb/",
                    "com/h2database/",
                    "org/hsqldb/",
                    "org/xerial/",
                    "org/apache/derby/",
                    "com/oracle/database/",
                    "com/microsoft/sqlserver/",
                    "mssql-jdbc",
                    "org/firebirdsql/",
                    "com/ibm/db2/");

    @Test
    @DisplayName("the resolved test classpath carries no JDBC driver artifact")
    void classpathCarriesNoJdbcDriverArtifact() {
        String classpath = System.getProperty("java.class.path", "");
        List<String> entries = Arrays.asList(classpath.split(File.pathSeparator));

        List<String> offenders =
                entries.stream()
                        .map(entry -> entry.replace('\\', '/').toLowerCase(Locale.ROOT))
                        .filter(entry -> JDBC_DRIVER_MARKERS.stream().anyMatch(entry::contains))
                        .toList();

        assertThat(offenders)
                .as(
                        "kekrop-database-core is tested against fake JDBC objects only; no JDBC driver may be on "
                                + "its classpath")
                .isEmpty();
    }

    @Test
    @DisplayName("no classpath entry registers a java.sql.Driver service provider")
    void noClasspathEntryRegistersAJdbcDriverServiceProvider() throws java.io.IOException {
        java.util.Enumeration<java.net.URL> registrations =
                getClass().getClassLoader().getResources("META-INF/services/java.sql.Driver");

        assertThat(java.util.Collections.list(registrations)).isEmpty();
    }
}
