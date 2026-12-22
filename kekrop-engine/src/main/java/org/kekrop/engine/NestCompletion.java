package org.kekrop.engine;

import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.EnclosingMethodAttribute;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.NestMembersAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.BytecodeException;
import org.kekrop.bytecode.BytecodeMapper;
import org.kekrop.bytecode.NestingPatch;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;

/**
 * The part of the nesting of a run's written classes that no single class can know: a created class that
 * declares a declaring class joins that class's nest (ENGINE-CREATION-3), and an {@code EnclosingMethod} never
 * names a method the enclosing class lost (BYTECODE-NESTING-6). Both are patches of written class files, so a
 * class no handler changed keeps every other member and body and does not count as changed (ENGINE-TRACKING-2).
 * <p>
 * Used in two steps: {@link #plan} before anything is written, so a host that cannot be written fails the build
 * early, and {@link #apply} after the changed classes are written.
 */
final class NestCompletion {

    private static final String CLASS_SUFFIX = ".class";

    /** A created class and where it belongs; all names internal, {@code ancestors} outermost first. */
    private record Join(
            @NotNull String member,
            @NotNull String declaring,
            @NotNull String host,
            @NotNull List<String> ancestors) {}

    /** What one class file must gain. */
    private static final class Patch {
        @Nullable private String nestHost;
        private final Set<String> members = new LinkedHashSet<>();
        private final Map<String, InnerClassInfo> entries = new LinkedHashMap<>();
        private boolean dropsEnclosingMethodPart;

        /** The class that asks for the patch, named beside the patched one in a failure. */
        private final String reason;

        private Patch(@NotNull String reason) {
            this.reason = reason;
        }
    }

    private final BytecodeMapper mapper = new BytecodeMapper();

    private final Path classesDir;

    /** The classes this run creates: they have no file before the write. */
    private final Set<String> created = new LinkedHashSet<>();

    /** The declaring class of each created class that has one, in creation order. */
    private final Map<String, String> declaringOfCreated = new LinkedHashMap<>();

    private final List<Join> joins = new ArrayList<>();

    private final Map<String, Patch> patches = new LinkedHashMap<>();

    private NestCompletion(@NotNull Path classesDir) {
        this.classesDir = classesDir;
    }

    /**
     * Resolves the nest of every created class.
     *
     * @param classesDir the compiled-output folder
     * @param world      the run's world, after every handler has run
     * @return the completion to apply once the changed classes are written
     * @throws EngineException if a class of that nest is not a class file of this build or cannot be read, or
     *                         the declaring classes form a cycle, naming both classes
     */
    @NotNull
    static NestCompletion plan(@NotNull Path classesDir, @NotNull ClassWorld world) {
        NestCompletion completion = new NestCompletion(classesDir);
        completion.collectCreated(world);
        completion.declaringOfCreated.forEach(completion::resolve);
        return completion;
    }

    private void collectCreated(@NotNull ClassWorld world) {
        Map<String, String> listedBy = new LinkedHashMap<>();
        for (ClassWorld.Entry entry : world.changedEntries()) {
            KekropClass<?> model = entry.result();
            String name = TypeMapper.toInternalName(model.getType());
            for (KekropClass<?> nested : model.getNestedClassMap().values()) {
                listedBy.put(TypeMapper.toInternalName(nested.getType()), name);
            }
            if (entry.originalBytes() == null) {
                created.add(name);
                KekropClass<?> declaring = model.getDeclaringClass();
                if (declaring != null) {
                    declaringOfCreated.put(name, TypeMapper.toInternalName(declaring.getType()));
                }
            }
        }
        // A created class that another class lists as nested joins too: the two must never
        // disagree.
        for (String name : created) {
            String declaring = listedBy.get(name);
            if (declaring != null) {
                declaringOfCreated.putIfAbsent(name, declaring);
            }
        }
    }

    /**
     * Walks the declaring classes up from a created class. The nest host is the {@code NestHost} of the first
     * compiled one, or else the last class reached.
     */
    private void resolve(@NotNull String member, @NotNull String declaring) {
        List<String> ancestors = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        visited.add(member);
        String host = null;
        String top = declaring;
        String current = declaring;
        while (current != null) {
            if (!visited.add(current)) {
                throw cannotComplete(member, current, "their declaring classes form a cycle", null);
            }
            ancestors.addFirst(current);
            top = current;
            String outer = declaringOfCreated.get(current);
            if (outer == null && !created.contains(current)) {
                ClassModel model = parse(member, current);
                if (host == null) {
                    host =
                            model.findAttribute(Attributes.nestHost())
                                    .map(a -> a.nestHost().asInternalName())
                                    .orElse(null);
                }
                InnerClassInfo self = selfEntry(model, current);
                outer =
                        self == null
                                ? null
                                : self.outerClass().map(ClassEntry::asInternalName).orElse(null);
            }
            current = outer;
        }
        if (host == null) {
            host = top;
        } else {
            if (!created.contains(host)) {
                parse(member, host);
            }
        }
        joins.add(new Join(member, declaring, host, ancestors));
    }

    /**
     * Patches the written class files. A file that already says what it should is not written.
     *
     * @param world  the run's world, whose changed classes are on disk by now
     * @param output the run's way of writing a file
     * @throws EngineException if a class file cannot be read or written, naming it
     */
    void apply(@NotNull ClassWorld world, @NotNull OutputWriter output) {
        joinNests(world);
        followChangedModifiers(world);
        dropDanglingEnclosingMethods(world);
        patches.forEach((name, patch) -> write(output, name, patch));
    }

    private void joinNests(@NotNull ClassWorld world) {
        if (joins.isEmpty()) {
            return;
        }
        Map<String, InnerClassInfo> createdEntries = new LinkedHashMap<>();
        for (Join join : joins) {
            createdEntries.put(join.member(), createdEntry(join));
        }
        Map<String, List<InnerClassInfo>> entriesOfMember = new LinkedHashMap<>();
        for (Join join : joins) {
            // Outermost first, as javac orders them.
            List<InnerClassInfo> entries = new ArrayList<>();
            for (String ancestor : join.ancestors()) {
                InnerClassInfo entry = createdEntries.get(ancestor);
                if (entry == null) {
                    entry = selfEntry(parse(join.member(), ancestor), ancestor);
                }
                if (entry != null) {
                    entries.add(entry);
                }
            }
            entries.add(createdEntries.get(join.member()));
            entriesOfMember.put(join.member(), entries);

            patch(join.member(), join.member(), entries).nestHost = join.host();
            patch(join.declaring(), join.member(), entries);
            patch(join.host(), join.member(), entries).members.add(join.member());
        }
        // Any other written class that names a created member holds the same entries.
        for (ClassWorld.Entry entry : world.changedEntries()) {
            String name = TypeMapper.toInternalName(entry.result().getType());
            for (String member : namedClasses(parse(name, name), entriesOfMember.keySet())) {
                patch(name, member, entriesOfMember.get(member));
            }
        }
    }

    /**
     * A handler changed a member class's modifiers: the other classes this run wrote hold its new entry. A class
     * the run does not write keeps its own (ENGINE-TRACKING-2).
     */
    private void followChangedModifiers(@NotNull ClassWorld world) {
        Map<String, InnerClassInfo> changed = new LinkedHashMap<>();
        List<String> written = new ArrayList<>();
        for (ClassWorld.Entry entry : world.changedEntries()) {
            String name = TypeMapper.toInternalName(entry.result().getType());
            written.add(name);
            byte[] originalBytes = entry.originalBytes();
            if (originalBytes == null) {
                continue;
            }
            InnerClassInfo before = selfEntry(ClassFile.of().parse(originalBytes), name);
            InnerClassInfo after = selfEntry(parse(name, name), name);
            if (before != null && after != null && before.flagsMask() != after.flagsMask()) {
                changed.put(name, after);
            }
        }
        if (changed.isEmpty()) {
            return;
        }
        for (String holder : written) {
            ClassModel model = parse(holder, holder);
            changed.forEach((member, info) -> {
                if (!member.equals(holder) && selfEntry(model, member) != null) {
                    patch(holder, member, List.of(info));
                }
            });
        }
    }

    @NotNull
    private Patch patch(
            @NotNull String holder, @NotNull String member, @NotNull List<InnerClassInfo> entries) {
        Patch patch = patches.computeIfAbsent(holder, key -> new Patch(member));
        entries.forEach(e -> patch.entries.put(e.innerClass().asInternalName(), e));
        return patch;
    }

    /** The one entry of a created member class that every class naming it holds. */
    @NotNull
    private InnerClassInfo createdEntry(@NotNull Join join) {
        String name = join.member();
        ClassModel model = parse(name, name);
        InnerClassInfo own = selfEntry(model, name);
        if (own != null) {
            return own;
        }
        int nameStart = Math.max(name.lastIndexOf('$'), name.lastIndexOf('/')) + 1;
        return InnerClassInfo.of(
                ClassDesc.ofInternalName(name),
                Optional.of(ClassDesc.ofInternalName(join.declaring())),
                Optional.of(name.substring(nameStart)),
                model.flags().flagsMask() & ~ClassFile.ACC_SUPER);
    }

    /** Which of {@code candidates} the constant pool names, as a class or inside a descriptor or signature. */
    @NotNull
    private static Set<String> namedClasses(
            @NotNull ClassModel model, @NotNull Set<String> candidates) {
        Set<String> named = new LinkedHashSet<>();
        for (PoolEntry entry : model.constantPool()) {
            for (String candidate : candidates) {
                if (entry instanceof ClassEntry type && type.asInternalName().equals(candidate)
                        || entry instanceof Utf8Entry utf
                                && (utf.stringValue().contains("L" + candidate + ";")
                                        || utf.stringValue().contains("L" + candidate + "<"))) {
                    named.add(candidate);
                }
            }
        }
        return named;
    }

    /**
     * A local or anonymous class of a rewritten class keeps only the class part of its {@code EnclosingMethod}
     * when the written class no longer declares the method.
     */
    private void dropDanglingEnclosingMethods(@NotNull ClassWorld world) {
        for (ClassWorld.Entry entry : world.changedEntries()) {
            byte[] originalBytes = entry.originalBytes();
            if (originalBytes == null) {
                continue;
            }
            String name = TypeMapper.toInternalName(entry.result().getType());
            ClassModel original = ClassFile.of().parse(originalBytes);
            Set<String> written = methodKeys(parse(name, name));
            if (written.containsAll(methodKeys(original))) {
                continue;
            }
            for (String nested : nestedCandidates(original)) {
                if (Files.isRegularFile(classFile(nested))
                        && namesLostMethod(parse(name, nested), name, written)) {
                    patches.computeIfAbsent(nested, key -> new Patch(name))
                                    .dropsEnclosingMethodPart =
                            true;
                }
            }
        }
    }

    private static boolean namesLostMethod(
            @NotNull ClassModel nested,
            @NotNull String enclosingName,
            @NotNull Set<String> written) {
        EnclosingMethodAttribute enclosing =
                nested.findAttribute(Attributes.enclosingMethod()).orElse(null);
        return enclosing != null
                && enclosing.enclosingClass().asInternalName().equals(enclosingName)
                && enclosing
                        .enclosingMethod()
                        .filter(m ->
                                !written.contains(m.name().stringValue() + m.type().stringValue()))
                        .isPresent();
    }

    /** The classes that may be local or anonymous classes of {@code model}. */
    @NotNull
    private static Set<String> nestedCandidates(@NotNull ClassModel model) {
        Set<String> candidates = new LinkedHashSet<>();
        model
                .findAttribute(Attributes.innerClasses())
                .map(InnerClassesAttribute::classes)
                .orElse(List.of())
                .stream()
                .filter(e -> e.outerClass().isEmpty())
                .forEach(e -> candidates.add(e.innerClass().asInternalName()));
        model.findAttribute(Attributes.nestMembers())
                .map(NestMembersAttribute::nestMembers)
                .orElse(List.of())
                .forEach(c -> candidates.add(c.asInternalName()));
        return candidates;
    }

    @NotNull
    private static Set<String> methodKeys(@NotNull ClassModel model) {
        Set<String> keys = new HashSet<>();
        for (MethodModel method : model.methods()) {
            keys.add(method.methodName().stringValue() + method.methodType().stringValue());
        }
        return keys;
    }

    private static @Nullable InnerClassInfo selfEntry(
            @NotNull ClassModel model, @NotNull String name) {
        return model
                .findAttribute(Attributes.innerClasses())
                .map(InnerClassesAttribute::classes)
                .orElse(List.of())
                .stream()
                .filter(e -> e.innerClass().asInternalName().equals(name))
                .findFirst()
                .orElse(null);
    }

    private void write(@NotNull OutputWriter output, @NotNull String name, @NotNull Patch patch) {
        Path file = classFile(name);
        try {
            byte[] bytes = Files.readAllBytes(file);
            byte[] patched =
                    mapper.patchNesting(
                            bytes,
                            new NestingPatch(
                                    patch.nestHost,
                                    List.copyOf(patch.members),
                                    List.copyOf(patch.entries.values()),
                                    patch.dropsEnclosingMethodPart));
            if (patched != bytes) {
                output.write(file, patched);
            }
        } catch (IOException | BytecodeException e) {
            throw cannotComplete(patch.reason, name, "its class file cannot be rewritten", e);
        }
    }

    @NotNull
    private Path classFile(@NotNull String internalName) {
        return classesDir.resolve(internalName + CLASS_SUFFIX);
    }

    @NotNull
    private ClassModel parse(@NotNull String member, @NotNull String internalName) {
        Path file = classFile(internalName);
        if (!Files.isRegularFile(file)) {
            throw cannotComplete(
                    member, internalName, "it is not a class file of this build: " + file, null);
        }
        try {
            return ClassFile.of().parse(Files.readAllBytes(file));
        } catch (IOException | IllegalArgumentException e) {
            throw cannotComplete(member, internalName, "its class file cannot be read", e);
        }
    }

    @NotNull
    private static EngineException cannotComplete(
            @NotNull String member,
            @NotNull String host,
            @NotNull String why,
            @Nullable Exception cause) {
        String message =
                "cannot complete the nest of class "
                        + member.replace('/', '.')
                        + " with class "
                        + host.replace('/', '.')
                        + ": "
                        + why;
        return cause == null ? new EngineException(message) : new EngineException(message, cause);
    }
}
