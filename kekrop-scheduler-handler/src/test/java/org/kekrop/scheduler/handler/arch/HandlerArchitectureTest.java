package org.kekrop.scheduler.handler.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Structural invariants of {@code kekrop-scheduler-handler} as machine-checked rules. The module is
 * build-time code: it logs through {@code EngineLog} only (SCHEDULER-HANDLER-STRUCTURE-3) and does not use
 * the scheduler's runtime types beyond the contract names it generates against (SCHEDULER-HANDLER-STRUCTURE-1).
 */
@DisplayName("kekrop-scheduler-handler architecture invariants")
class HandlerArchitectureTest {

    private static final JavaClasses MAIN_SOURCES =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages("org.kekrop.scheduler.handler");

    // Pins SCHEDULER-HANDLER-STRUCTURE-3
    @Test
    @DisplayName("main sources never use KekropLogger (build-time code logs through EngineLog)")
    void mainSourcesNeverUseKekropLogger() {
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAPackage("org.kekrop.logger..")
                .check(MAIN_SOURCES);
    }

    // Pins SCHEDULER-HANDLER-STRUCTURE-1
    @Test
    @DisplayName("main sources depend on neither the scheduler's lifecycle module nor its metrics")
    void mainSourcesNeverReachTheSchedulerRuntime() {
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage("org.kekrop.lifecycle..", "org.kekrop.metrics..")
                .check(MAIN_SOURCES);
    }
}
