package org.kekrop.engine;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.UnmodelledMember;
import org.kekrop.bytecode.UnmodelledMemberProbe;

/**
 * Fails the build when a Kekrop <b>trigger</b> annotation sits on a concrete method or constructor of an
 * interface, an enum or an annotation type (ENGINE-UNMODELLED-1). The model reader skips those members
 * (BYTECODE-OPACITY-4), so no handler would ever see the annotation and the member would silently do nothing at
 * run time; failing is the only honest answer.
 * <p>
 * Trigger recognition is delegated to the run's {@link UnhandledTriggerDiagnostic}, so it is exactly
 * ENGINE-DIAGNOSTIC-1, a {@code @Repeatable} container counting as its element: the marker's literal name,
 * the annotation type resolved through the run's class loader and never classloaded, and an absent or
 * unreadable type read as "not a trigger" (ENGINE-UNMODELLED-3).
 * The engine itself cannot import the bytecode library, so the members come from {@link UnmodelledMemberProbe}.
 * <p>
 * One instance per run; not thread-safe, like the diagnostic it shares its memo with.
 */
final class UnmodelledMemberCheck {

    @NotNull private final UnmodelledMemberProbe probe = new UnmodelledMemberProbe();

    @NotNull private final UnhandledTriggerDiagnostic triggers;

    UnmodelledMemberCheck(@NotNull UnhandledTriggerDiagnostic triggers) {
        this.triggers = Objects.requireNonNull(triggers, "triggers");
    }

    /**
     * Checks one scanned class and throws at the first offending member.
     *
     * @param presentNames the annotation names the scan already harvested from the class; when none of them
     *                     is a trigger no member can carry one, so the member probe (a second class read)
     *                     is not run at all
     * @param classBytes   the raw bytes of the class
     * @param classFile    the class file, named in the error
     * @throws EngineException                  if a trigger annotation sits on an unmodelled member
     * @throws org.kekrop.bytecode.BytecodeException if the class is malformed (the caller wraps it as a scan failure)
     */
    void check(
            @NotNull Set<String> presentNames,
            byte @NotNull [] classBytes,
            @NotNull Path classFile) {
        // Cheap gate on the shared per-run memo (one map lookup per name): most classes carry only
        // non-trigger annotations such as @NotNull and must not pay a second class-file parse.
        if (presentNames.stream().map(triggers::triggerNamedBy).allMatch(Optional::isEmpty)) {
            return;
        }
        for (UnmodelledMember member : probe.unmodelledMembers(classBytes)) {
            for (String annotation : member.annotations()) {
                Optional<String> trigger = triggers.triggerNamedBy(annotation);
                if (trigger.isPresent()) {
                    throw new EngineException(
                            "class "
                                    + classFile
                                    + ": member '"
                                    + member.name()
                                    + "' carries the trigger annotation @"
                                    + trigger.get()
                                    + ", but such members (a concrete method or constructor of an interface, an enum"
                                    + " or an annotation type) are unsupported and the annotation would be silently"
                                    + " ignored; move it to a plain class or a record");
                }
            }
        }
    }
}
