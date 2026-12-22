package org.kekrop.model.arch;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.ENUMS;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.INTERFACES;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameEndingWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.constructors;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaConstructor;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.kekrop.model.collection.list.ReadOnlyKekropList;
import org.kekrop.model.collection.map.ReadOnlyKekropMap;

/**
 * Structural (Bucket-A) invariants of the {@code kekrop-model} module encoded as machine-checked
 * rules. These rules close the inherently unbounded "is the public surface still shaped correctly"
 * questions so a reviewer no longer has to enforce them by eye:
 * <ul>
 *     <li>builder public mutators follow the {@code with} prefix contract;</li>
 *     <li>no {@code java.util.*} container type leaks through a model node's public API
 *     (only the {@code ReadOnly*} wrappers are published);</li>
 *     <li>concrete model-node constructors stay non-public so end users instantiate only via
 *     builders.</li>
 * </ul>
 */
@DisplayName("kekrop-model architecture invariants")
class ModelArchitectureTest {

    /**
     * Production classes of the module. Tests are excluded so this very test (and the builder
     * tests) never appear as analysis subjects.
     */
    private static final JavaClasses MODEL =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages("org.kekrop.model");

    /**
     * A concrete model node (AST leaf or model structure): lives under the AST package but is not a
     * builder, an exception, a collection wrapper, an enum, or an interface. This is the surface the
     * encapsulation and no-{@code java.util}-leak contracts apply to.
     */
    private static final DescribedPredicate<JavaClass> MODEL_NODE =
            resideInAPackage("org.kekrop.model.ast..")
                    .and(not(simpleNameEndingWith("Builder")))
                    // Framework exceptions are not model nodes; they legitimately keep public
                    // constructors. assignableTo(Throwable) alone is unreliable here because the
                    // java.lang.* hierarchy is outside the imported packages, so exclude by the
                    // (consistently applied) Exception naming/placement as well.
                    .and(not(assignableTo(Throwable.class)))
                    .and(not(simpleNameEndingWith("Exception")))
                    .and(not(resideInAPackage("..exception..")))
                    .and(not(assignableTo(ReadOnlyKekropList.class)))
                    .and(not(assignableTo(ReadOnlyKekropMap.class)))
                    .and(not(INTERFACES))
                    .and(not(ENUMS))
                    .as("concrete model nodes");

    // Pins MODEL-BUILDERS-3
    @Test
    @DisplayName("Public builder mutators must use the 'with' prefix (build()/getters excepted)")
    void builderPublicMethodsFollowWithPrefix() {
        ArchRule rule =
                methods()
                        .that()
                        .areDeclaredInClassesThat()
                        .haveSimpleNameEndingWith("Builder")
                        .and()
                        .arePublic()
                        .and()
                        .areNotStatic()
                        .should(beAWithMutatorBuildOrGetter());

        rule.check(MODEL);
    }

    // Pins MODEL-COLLECTIONS-1
    @Test
    @DisplayName("Model node public API must not expose java.util container types")
    void modelPublicApiDoesNotLeakJavaUtil() {
        ArchRule rule =
                methods()
                        .that()
                        .arePublic()
                        .and()
                        .areDeclaredInClassesThat(MODEL_NODE)
                        .should(notExposeJavaUtilInSignature());

        rule.check(MODEL);
    }

    // Pins MODEL-BUILDERS-2
    @Test
    @DisplayName("Concrete model node constructors must not be public")
    void modelNodeConstructorsAreNotPublic() {
        ArchRule rule =
                constructors().that().areDeclaredInClassesThat(MODEL_NODE).should(notBePublic());

        rule.check(MODEL);
    }

    private static ArchCondition<JavaMethod> beAWithMutatorBuildOrGetter() {
        return new ArchCondition<>("be a 'with' mutator, build(), or a getter") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                String name = method.getName();
                // Synthetic accessor bridges (access$...) are compiler artifacts, not API.
                if (name.contains("$")) {
                    return;
                }
                boolean allowed =
                        name.startsWith("with")
                                || name.equals("build")
                                || name.startsWith("get")
                                || name.startsWith("is")
                                // Standard Object overrides are never an API-naming concern.
                                || name.equals("equals")
                                || name.equals("hashCode")
                                || name.equals("toString");
                if (!allowed) {
                    events.add(
                            SimpleConditionEvent.violated(
                                    method,
                                    method.getFullName()
                                            + " is a public builder method that is neither a 'with' mutator, build(), nor a getter"));
                }
            }
        };
    }

    private static ArchCondition<JavaMethod> notExposeJavaUtilInSignature() {
        return new ArchCondition<>("not expose java.util container types in its signature") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                JavaClass returnType = method.getRawReturnType();
                if (isJavaUtil(returnType)) {
                    events.add(
                            SimpleConditionEvent.violated(
                                    method,
                                    method.getFullName()
                                            + " returns java.util type "
                                            + returnType.getName()));
                }
                for (JavaClass parameter : method.getRawParameterTypes()) {
                    if (isJavaUtil(parameter)) {
                        events.add(
                                SimpleConditionEvent.violated(
                                        method,
                                        method.getFullName()
                                                + " accepts java.util type "
                                                + parameter.getName()));
                    }
                }
            }

            private boolean isJavaUtil(JavaClass type) {
                return type.getPackageName().equals("java.util")
                        || type.getPackageName().startsWith("java.util.");
            }
        };
    }

    private static ArchCondition<JavaConstructor> notBePublic() {
        return new ArchCondition<>("not be public") {
            @Override
            public void check(JavaConstructor constructor, ConditionEvents events) {
                if (constructor.getModifiers().contains(JavaModifier.PUBLIC)) {
                    events.add(
                            SimpleConditionEvent.violated(
                                    constructor,
                                    constructor.getFullName()
                                            + " is public; model nodes must be instantiated via builders"));
                }
            }
        };
    }
}
