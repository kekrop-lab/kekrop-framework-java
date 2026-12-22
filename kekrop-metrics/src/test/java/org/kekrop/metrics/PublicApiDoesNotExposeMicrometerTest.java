package org.kekrop.metrics;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The structural invariant: <b>no Micrometer type ever crosses this module's
 * public API</b>, so the engine behind {@link KekropMetrics} can be swapped without touching a
 * consumer. Checked over the real, compiled class files (an ASM-based
 * import under the hood — see {@code com.tngtech.archunit.core.importer.ClassFileImporter}), never by
 * source inspection, so a future change cannot silently reintroduce a leak the reviewer's eye missed.
 */
@DisplayName("kekrop-metrics public API never exposes a Micrometer type")
class PublicApiDoesNotExposeMicrometerTest {

    private static final JavaClasses METRICS =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages("org.kekrop.metrics");

    // Pins: METRICS-ISOLATION-1
    @Test
    @DisplayName("public methods on public classes neither accept nor return a Micrometer type")
    void publicMethodsDoNotExposeMicrometerTypes() {
        ArchRule rule =
                methods()
                        .that()
                        .arePublic()
                        .and()
                        .areDeclaredInClassesThat()
                        .arePublic()
                        .should(notReferenceMicrometerTypes());

        rule.check(METRICS);
    }

    // Pins: METRICS-ISOLATION-1
    @Test
    @DisplayName("public constructors on public classes do not accept a Micrometer type")
    void publicConstructorsDoNotExposeMicrometerTypes() {
        ArchRule rule =
                constructors()
                        .that()
                        .arePublic()
                        .and()
                        .areDeclaredInClassesThat()
                        .arePublic()
                        .should(notReferenceMicrometerTypesInConstructor());

        rule.check(METRICS);
    }

    private static ArchCondition<JavaMethod> notReferenceMicrometerTypes() {
        return new ArchCondition<>("not reference a Micrometer type") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                JavaClass returnType = method.getRawReturnType();
                if (isMicrometer(returnType)) {
                    events.add(
                            SimpleConditionEvent.violated(
                                    method,
                                    method.getFullName()
                                            + " returns Micrometer type "
                                            + returnType.getName()));
                }
                for (JavaClass parameter : method.getRawParameterTypes()) {
                    if (isMicrometer(parameter)) {
                        events.add(
                                SimpleConditionEvent.violated(
                                        method,
                                        method.getFullName()
                                                + " accepts Micrometer type "
                                                + parameter.getName()));
                    }
                }
            }
        };
    }

    private static ArchCondition<JavaConstructor> notReferenceMicrometerTypesInConstructor() {
        return new ArchCondition<>("not reference a Micrometer type") {
            @Override
            public void check(JavaConstructor constructor, ConditionEvents events) {
                for (JavaClass parameter : constructor.getRawParameterTypes()) {
                    if (isMicrometer(parameter)) {
                        events.add(
                                SimpleConditionEvent.violated(
                                        constructor,
                                        constructor.getFullName()
                                                + " accepts Micrometer type "
                                                + parameter.getName()));
                    }
                }
            }
        };
    }

    private static boolean isMicrometer(JavaClass type) {
        return type.getPackageName().equals("io.micrometer")
                || type.getPackageName().startsWith("io.micrometer.");
    }
}
