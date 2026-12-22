package org.kekrop.reference.handler;

import com.google.auto.service.AutoService;
import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.kekrop.engine.Context;
import org.kekrop.engine.EngineException;
import org.kekrop.engine.Handler;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.annotation.KekropAnnotationClass;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.interface_.KekropInterface;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.class_.record.KekropRecord;
import org.kekrop.model.ast.type.complex.KekropComplexType;
import org.kekrop.reference.KekropReference;
import org.kekrop.reference.ReferenceData;
import org.kekrop.reference.ReferenceRegistration;

/**
 * Build-time half of the reference-data feature: validates every {@link ReferenceData @ReferenceData}
 * usage and generates the {@link ReferenceRegistration} the {@code kekrop-reference} runtime discovers
 * (REFERENCE-HANDLER-PLACEMENT-1). The annotated type must be an {@code enum} implementing an interface
 * that extends {@link KekropReference} (REFERENCE-HANDLER-PLACEMENT-2, REFERENCE-HANDLER-PLACEMENT-3);
 * duplicate keys are deliberately not a build check (REFERENCE-HANDLER-DUPLICATE-1). One registration
 * class is generated per enum, and ONE sorted {@code META-INF/services} resource lists them all,
 * registered once from {@link #runComplete(Context)} (REFERENCE-HANDLER-SERVICES-1,
 * REFERENCE-HANDLER-SERVICES-5). The handler declares no ordering constraint ({@link #after()} stays
 * empty, REFERENCE-HANDLER-PLACEMENT-4).
 */
@AutoService(Handler.class)
public final class ReferenceDataHandler implements Handler {

    /** Binary name of the contract every collection element extends, held as a name (never classloaded). */
    private static final String KEKROP_REFERENCE_QNAME = KekropReference.class.getName();

    /** The path {@code ServiceLoader} reads for {@link ReferenceRegistration} providers. */
    private static final String SERVICES_PATH =
            "META-INF/services/" + ReferenceRegistration.class.getName();

    /**
     * Binary names of the registrations generated so far this run, sorted. Instance state is safe here:
     * the engine creates each handler once per run and reuses it for every dispatch of that run.
     */
    private final Set<String> generatedRegistrations = new TreeSet<>();

    /**
     * Declares the annotation this handler owns.
     *
     * @return {@link ReferenceData}, never {@code null}
     */
    @NotNull
    @Override
    public Class<? extends Annotation> handles() {
        return ReferenceData.class;
    }

    /**
     * Validates one {@link ReferenceData @ReferenceData} enum and generates its registration class.
     *
     * <p>The registration's binary name is remembered for the aggregated services file written by
     * {@link #runComplete(Context)}. The annotated enum itself is never modified.
     *
     * @param ctx the run's mediator; its current class is the annotated type
     * @throws EngineException if the annotated type is not an enum, if it implements no interface that
     *                         extends {@link KekropReference} ({@link KekropReference} itself not
     *                         counting), or if a class with the generated registration's name already
     *                         exists in this run or in the build output
     */
    @Override
    public void handle(@NotNull Context ctx) {
        KekropClass<?> annotated = ctx.currentClass();
        if (!(annotated instanceof KekropEnum enumClass)) {
            throw new EngineException(
                    "@ReferenceData is only valid on an enum, but '"
                            + annotated.getQName()
                            + "' is "
                            + kindOf(annotated)
                            + ". Turn it into an enum implementing an interface that extends "
                            + KEKROP_REFERENCE_QNAME
                            + ", or remove @ReferenceData.");
        }

        requireReferenceInterface(ctx, enumClass);

        String registrationQName =
                ReferenceRegistrationGenerator.registrationQName(enumClass.getQName());
        ReferenceRegistrationGenerator.generate(
                ctx.createClass(registrationQName), enumClass.getQName());
        generatedRegistrations.add(registrationQName);
    }

    /**
     * Writes the one {@code META-INF/services} resource listing every registration generated this run,
     * sorted, one per line; writes nothing when no {@code @ReferenceData} enum was processed.
     *
     * @param ctx the run's mediator, used to register the resource
     * @throws EngineException if the services path is already registered in this run
     */
    @Override
    public void runComplete(@NotNull Context ctx) {
        if (generatedRegistrations.isEmpty()) {
            // Nothing annotated in this build: no services file at all (an empty file would be
            // noise, and
            // a module without reference data must stay byte-identical to before).
            return;
        }
        StringBuilder services = new StringBuilder();
        for (String registration : generatedRegistrations) {
            services.append(registration).append('\n');
        }
        ctx.registerResource(SERVICES_PATH, services.toString().getBytes(StandardCharsets.UTF_8));
        // Reset so a handler instance reused for a further run can never re-register the same path.
        generatedRegistrations.clear();
    }

    /**
     * Fails the build unless {@code enumClass} implements at least one interface that extends
     * {@link KekropReference} (which itself does not count).
     *
     * @param ctx       the run's mediator, used to read interfaces as neighbors
     * @param enumClass the annotated enum
     * @throws EngineException if no such interface is found; the message lists the declared interfaces
     *                         and any that could not be read
     */
    private static void requireReferenceInterface(
            @NotNull Context ctx, @NotNull KekropEnum enumClass) {
        Set<String> visited = new HashSet<>();
        List<String> unresolved = new ArrayList<>();
        List<String> declared = new ArrayList<>();
        for (KekropComplexType direct : enumClass.getInterfaceList()) {
            declared.add(direct.getName());
            if (!KEKROP_REFERENCE_QNAME.equals(direct.getName())
                    && extendsReference(ctx, direct.getName(), visited, unresolved)) {
                return;
            }
        }
        throw new EngineException(
                "@ReferenceData enum '"
                        + enumClass.getQName()
                        + "' implements no interface that extends "
                        + KEKROP_REFERENCE_QNAME
                        + " (directly or through its interface hierarchy); its declared interfaces are "
                        + declared
                        + (unresolved.isEmpty()
                                ? ""
                                : " and these could not be read from the build's output or compile classpath: "
                                        + unresolved)
                        + ". Declare an application interface such as 'interface Permission extends KekropReference<String>'"
                        + " and implement it — implementing KekropReference itself is not enough, because the collection is"
                        + " identified by that interface.");
    }

    /**
     * Whether the interface {@code qName}, or any interface above it, is {@link KekropReference} — that is,
     * whether {@code qName} extends it. {@code visited} makes a diamond hierarchy walk each interface once.
     * An interface that cannot be read is recorded in {@code unresolved} and treated as not extending it,
     * never as a failure.
     */
    private static boolean extendsReference(
            @NotNull Context ctx,
            @NotNull String qName,
            @NotNull Set<String> visited,
            @NotNull List<String> unresolved) {
        if (KEKROP_REFERENCE_QNAME.equals(qName)) {
            return true;
        }
        if (!visited.add(qName)) {
            return false;
        }
        KekropClass<?> resolved;
        try {
            resolved = ctx.neighbor(qName);
        } catch (EngineException e) {
            // Not fatal on its own: an unrelated, unreadable interface must not hide a valid one
            // next to it.
            // It is reported only if no reference interface is found at all.
            unresolved.add(qName);
            return false;
        }
        if (!(resolved instanceof KekropInterface iface)) {
            return false;
        }
        for (KekropComplexType parent : iface.getInterfaceList()) {
            if (extendsReference(ctx, parent.getName(), visited, unresolved)) {
                return true;
            }
        }
        return false;
    }

    @NotNull
    private static String kindOf(@NotNull KekropClass<?> annotated) {
        return switch (annotated) {
            case KekropInterface ignored -> "an interface";
            case KekropRecord ignored -> "a record";
            case KekropAnnotationClass ignored -> "an annotation type";
            case KekropPlainClass ignored -> "a class";
            default -> "not an enum";
        };
    }
}
