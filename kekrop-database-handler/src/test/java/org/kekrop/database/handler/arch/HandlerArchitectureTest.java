package org.kekrop.database.handler.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Structural invariant of {@code kekrop-database-handler} encoded as a machine-checked rule:
 * the "generated code is dialect-neutral" decision, and its corollary
 * recorded in this module's own {@code pom.xml} — "Main sources never depend on kekrop-database-core
 * (codegen stays neutral) — test scope only" — was a comment, not a test, before this class.
 * {@code kekrop-database-core} is on this module's TEST classpath only (the engine-integration
 * oracle reflectively drives the real core-side {@code EntityAccess}/{@code EntityRegistry} contract),
 * so this rule imports main sources only ({@link ImportOption.Predefined#DO_NOT_INCLUDE_TESTS}) and
 * asserts none of them reference {@code org.kekrop.database.core} — a regression here would otherwise
 * only surface as a runtime classpath surprise in a consuming application, never a build failure.
 */
@DisplayName("kekrop-database-handler architecture invariants")
class HandlerArchitectureTest {

    private static final JavaClasses HANDLER_MAIN_SOURCES =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages("org.kekrop.database.handler");

    // Pins DATABASE-HANDLER-STRUCTURE-7.
    @Test
    @DisplayName(
            "main sources never depend on kekrop-database-core (generated code stays "
                    + "dialect-neutral)")
    void mainSourcesNeverDependOnDatabaseCore() {
        ArchRule rule =
                noClasses()
                        .should()
                        .dependOnClassesThat()
                        .resideInAPackage("org.kekrop.database.core..");

        rule.check(HANDLER_MAIN_SOURCES);
    }
}
