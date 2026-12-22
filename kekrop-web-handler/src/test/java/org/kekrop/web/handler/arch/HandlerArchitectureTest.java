package org.kekrop.web.handler.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Structural (Bucket-A) invariant of {@code kekrop-web-handler} encoded as a machine-checked rule:
 * the load-bearing invariant (fact {@code WEB-HANDLER-CLASSPATH-2}) that this module's main sources
 * depend on {@code kekrop-engine}/{@code kekrop-model} and {@code kekrop-web}, and never on
 * {@code kekrop-web-core} (the boxed feature's runtime half — a dependency on it would drag Jetty onto
 * the codegen classpath), was a documented rule with no oracle before this class. Mirrors
 * {@code kekrop-database-handler}'s own {@code HandlerArchitectureTest} (the DATABASE-CORE-STRUCTURE-2 "generated code
 * stays dialect-neutral" precedent) rather than inventing a second shape for the same check.
 * {@code kekrop-web-core} is on this module's TEST classpath only (WEB-HANDLER-GROUPS-1 — the
 * {@code GroupImplementationGenerator} tests build generated implementations to real bytecode and need
 * the W1.5 runtime present to classload and resolve external calls), so this rule imports main sources
 * only ({@link ImportOption.Predefined#DO_NOT_INCLUDE_TESTS}) and asserts none of them reference
 * {@code org.kekrop.web.core} — a regression here would otherwise only surface as a runtime classpath
 * surprise in a consuming application, never a build failure.
 */
@DisplayName("kekrop-web-handler architecture invariants")
class HandlerArchitectureTest {

    private static final JavaClasses HANDLER_MAIN_SOURCES =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages("org.kekrop.web.handler");

    // Pins WEB-HANDLER-CLASSPATH-2.
    @Test
    @DisplayName(
            "main sources never depend on kekrop-web-core (codegen stays off the runtime classpath)")
    void mainSourcesNeverDependOnWebCore() {
        ArchRule rule =
                noClasses()
                        .should()
                        .dependOnClassesThat()
                        .resideInAPackage("org.kekrop.web.core..");

        rule.check(HANDLER_MAIN_SOURCES);
    }
}
