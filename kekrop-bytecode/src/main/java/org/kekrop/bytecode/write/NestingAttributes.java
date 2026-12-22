package org.kekrop.bytecode.write;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassBuilder;
import java.lang.classfile.ClassElement;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.attribute.EnclosingMethodAttribute;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.InnerClassesAttribute;
import java.lang.classfile.attribute.NestHostAttribute;
import java.lang.classfile.attribute.NestMembersAttribute;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.bytecode.NestingPatch;
import org.kekrop.bytecode.modifier.AccessContext;
import org.kekrop.bytecode.modifier.ModifierMapper;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;

/**
 * The one place that decides which nesting attributes a written class carries: {@code InnerClasses},
 * {@code NestHost}, {@code NestMembers} and {@code EnclosingMethod} (BYTECODE-NESTING-5, BYTECODE-NESTING-6).
 * <p>
 * <strong>Not part of the published API</strong> — driven by {@link ClassEmitter} and
 * {@link org.kekrop.bytecode.BytecodeMapper}.
 */
public final class NestingAttributes {

    /** The bits of the access level: one choice, so they change together. */
    private static final int VISIBILITY_FLAGS =
            ClassFile.ACC_PUBLIC | ClassFile.ACC_PRIVATE | ClassFile.ACC_PROTECTED;

    private NestingAttributes() {}

    /**
     * Emits the nesting attributes of a regenerated class: the entries of the declaring class and of the declared
     * nested classes come from the model, everything the model has no field for from the original bytes.
     *
     * @param model        the class being written
     * @param original     the class the model was read from, or {@code null} for a created class
     * @param classBuilder the class builder to emit into
     */
    static void emit(
            @NotNull KekropClass<?> model,
            @Nullable ClassModel original,
            @NotNull ClassBuilder classBuilder) {
        String self = TypeMapper.toInternalName(model.getType());
        List<InnerClassInfo> originalEntries = original == null ? List.of() : entriesOf(original);
        List<InnerClassInfo> entries = new ArrayList<>();
        InnerClassInfo originalSelf =
                originalEntries.stream()
                        .filter(e -> isInner(e, self) && e.outerClass().isEmpty())
                        .findFirst()
                        .orElse(null);
        KekropClass<?> declaring = model.getDeclaringClass();
        if (original != null && originalSelf != null) {
            // Anonymous or local class: the model reads a declaring class from NestHost and would
            // write a member self entry such as "1"; the original entry (no outer class) is the
            // correct one.
            entries.add(
                    withFlags(
                            originalSelf,
                            handlerChanged(originalSelf.flagsMask(), original, model)));
        } else if (declaring != null) {
            String outer = TypeMapper.toInternalName(declaring.getType());
            InnerClassInfo held = entryOf(originalEntries, self, outer);
            int flags =
                    held == null || original == null
                            ? ModifierMapper.toAccessFlags(model.getModifierList())
                            : handlerChanged(held.flagsMask(), original, model);
            entries.add(memberEntry(self, outer, flags));
        }
        Set<String> declared = new LinkedHashSet<>();
        for (KekropClass<?> nested : model.getNestedClassMap().values()) {
            String name = TypeMapper.toInternalName(nested.getType());
            declared.add(name);
            // A stub read from bytecode states no modifiers, so only what one states is laid over.
            int stated = ModifierMapper.toAccessFlags(nested.getModifierList());
            InnerClassInfo held = entryOf(originalEntries, name, self);
            int flags = held == null ? stated : overlay(held.flagsMask(), 0, stated);
            entries.add(memberEntry(name, self, flags));
        }
        carryReferencedEntries(originalEntries, entries, self);
        if (!entries.isEmpty()) {
            classBuilder.with(InnerClassesAttribute.of(entries));
        }
        if (original != null) {
            original.findAttribute(Attributes.nestHost()).ifPresent(classBuilder::with);
            emitNestMembers(original, originalEntries, declared, self, classBuilder);
            original.findAttribute(Attributes.enclosingMethod()).ifPresent(classBuilder::with);
        }
    }

    /**
     * The original members, less each direct member the model no longer declares, plus each direct member it
     * declares anew when this class is the nest host; a class with a host lists none of its own.
     */
    private static void emitNestMembers(
            @NotNull ClassModel original,
            @NotNull List<InnerClassInfo> originalEntries,
            @NotNull Set<String> declared,
            @NotNull String self,
            @NotNull ClassBuilder classBuilder) {
        Set<String> direct = new LinkedHashSet<>();
        for (InnerClassInfo entry : originalEntries) {
            if (isOuter(entry, self)) {
                direct.add(entry.innerClass().asInternalName());
            }
        }
        Set<String> members = new LinkedHashSet<>(nestMembersOf(original));
        members.removeIf(m -> direct.contains(m) && !declared.contains(m));
        boolean host =
                original.findAttribute(Attributes.nestHost()).isEmpty()
                        && originalEntries.stream().noneMatch(e -> isInner(e, self));
        if (host) {
            for (String name : declared) {
                if (!direct.contains(name)) {
                    members.add(name);
                }
            }
        }
        if (!members.isEmpty()) {
            classBuilder.with(nestMembers(members));
        }
    }

    /**
     * Applies {@code patch} to a class file, leaving everything else as it is.
     *
     * @param bytes the bytes of one {@code .class} file
     * @param patch what the class must say
     * @return {@code bytes} itself when the class already says what the patch says
     * @throws IllegalArgumentException if the bytes are not a readable class file; callers outside the write
     *                                  pipeline go through {@link org.kekrop.bytecode.BytecodeMapper#patchNesting},
     *                                  which reports every failure as a {@code BytecodeException}
     */
    public static byte @NotNull [] patch(byte @NotNull [] bytes, @NotNull NestingPatch patch) {
        ClassFile classFile = ClassFile.of();
        ClassModel model = classFile.parse(bytes);
        List<ClassElement> replacements = new ArrayList<>();

        List<InnerClassInfo> current = entriesOf(model);
        Map<String, InnerClassInfo> entries = new LinkedHashMap<>();
        current.forEach(e -> entries.put(e.innerClass().asInternalName(), e));
        patch.innerClasses().forEach(e -> entries.put(e.innerClass().asInternalName(), e));
        List<InnerClassInfo> merged = List.copyOf(entries.values());
        if (!describe(current).equals(describe(merged))) {
            replacements.add(InnerClassesAttribute.of(merged));
        }

        String host = patch.nestHost();
        if (host != null
                && !model.findAttribute(Attributes.nestHost())
                        .map(a -> a.nestHost().asInternalName().equals(host))
                        .orElse(false)) {
            replacements.add(NestHostAttribute.of(Jvm.ofInternalName(host)));
        }

        Set<String> members = new LinkedHashSet<>(nestMembersOf(model));
        if (members.addAll(patch.addedNestMembers())) {
            replacements.add(nestMembers(members));
        }

        EnclosingMethodAttribute enclosing =
                model.findAttribute(Attributes.enclosingMethod()).orElse(null);
        if (patch.dropsEnclosingMethodPart()
                && enclosing != null
                && enclosing.enclosingMethod().isPresent()) {
            replacements.add(
                    EnclosingMethodAttribute.of(
                            enclosing.enclosingClass().asSymbol(),
                            Optional.empty(),
                            Optional.empty()));
        }

        if (replacements.isEmpty()) {
            return bytes;
        }
        return classFile.transformClass(model, replacing(replacements));
    }

    /** Puts each replacement where the attribute of its kind stands, or at the end. */
    @NotNull
    private static ClassTransform replacing(@NotNull List<ClassElement> replacements) {
        return ClassTransform.ofStateful(() ->
                new ClassTransform() {
                    private final List<ClassElement> pending = new ArrayList<>(replacements);

                    @Override
                    public void accept(
                            @NotNull ClassBuilder builder, @NotNull ClassElement element) {
                        for (ClassElement replacement : replacements) {
                            if (sameAttribute(replacement, element)) {
                                builder.with(replacement);
                                pending.remove(replacement);
                                return;
                            }
                        }
                        builder.with(element);
                    }

                    @Override
                    public void atEnd(@NotNull ClassBuilder builder) {
                        pending.forEach(builder::with);
                    }
                });
    }

    private static boolean sameAttribute(
            @NotNull ClassElement replacement, @NotNull ClassElement element) {
        return switch (replacement) {
            case InnerClassesAttribute ignored -> element instanceof InnerClassesAttribute;
            case NestHostAttribute ignored -> element instanceof NestHostAttribute;
            case NestMembersAttribute ignored -> element instanceof NestMembersAttribute;
            case EnclosingMethodAttribute ignored -> element instanceof EnclosingMethodAttribute;
            default -> false;
        };
    }

    /**
     * The flags of the original self entry with the modifiers a handler changed laid over them. A change shows
     * against what the reader takes from the original class header, which cannot say {@code static},
     * {@code private}, {@code protected} or the kind of an entry.
     */
    private static int handlerChanged(
            int entryFlags, @NotNull ClassModel original, @NotNull KekropClass<?> model) {
        int header = original.flags().flagsMask();
        // The modifiers the reader leaves out because the kind implies them (BYTECODE-MODIFIERS-5).
        int implied = 0;
        if ((header & ClassFile.ACC_INTERFACE) != 0) {
            implied = ClassFile.ACC_ABSTRACT;
        } else if ((header & ClassFile.ACC_ENUM) != 0) {
            implied = ClassFile.ACC_FINAL;
        }
        int read =
                ModifierMapper.toAccessFlags(
                        ModifierMapper.fromAccessFlags(header, AccessContext.TYPE));
        return overlay(
                entryFlags,
                read & ~implied,
                ModifierMapper.toAccessFlags(model.getModifierList()) & ~implied);
    }

    /** {@code entryFlags} with each bit that differs between {@code before} and {@code after} taken from the latter. */
    private static int overlay(int entryFlags, int before, int after) {
        int changed = before ^ after;
        if ((changed & VISIBILITY_FLAGS) != 0) {
            changed |= VISIBILITY_FLAGS;
        }
        return (entryFlags & ~changed) | (after & changed);
    }

    @NotNull
    private static InnerClassInfo withFlags(@NotNull InnerClassInfo entry, int flags) {
        return InnerClassInfo.of(entry.innerClass(), entry.outerClass(), entry.innerName(), flags);
    }

    private static @Nullable InnerClassInfo entryOf(
            @NotNull List<InnerClassInfo> entries, @NotNull String inner, @NotNull String outer) {
        return entries.stream()
                .filter(e -> isInner(e, inner) && isOuter(e, outer))
                .findFirst()
                .orElse(null);
    }

    /** The entry of a member class; its inner name is the segment after the last {@code $}. */
    @NotNull
    private static InnerClassInfo memberEntry(
            @NotNull String inner, @NotNull String outer, int flags) {
        int nameStart = Math.max(inner.lastIndexOf('$'), inner.lastIndexOf('/')) + 1;
        return InnerClassInfo.of(
                Jvm.ofInternalName(inner),
                Optional.of(Jvm.ofInternalName(outer)),
                Optional.of(inner.substring(nameStart)),
                flags);
    }

    /**
     * Adds the original's entries that only reference a nested class (JVMS 4.7.6), which the model does not hold.
     * An entry naming this class or having it as the outer class is the model's own nesting (a handler may have
     * removed it); a class the generated entries already describe is skipped.
     */
    private static void carryReferencedEntries(
            @NotNull List<InnerClassInfo> originalEntries,
            @NotNull List<InnerClassInfo> generated,
            @NotNull String self) {
        Set<String> described = new LinkedHashSet<>();
        generated.forEach(e -> described.add(e.innerClass().asInternalName()));
        for (InnerClassInfo entry : originalEntries) {
            if (!isInner(entry, self)
                    && !isOuter(entry, self)
                    && described.add(entry.innerClass().asInternalName())) {
                generated.add(entry);
            }
        }
    }

    private static boolean isInner(@NotNull InnerClassInfo entry, @NotNull String name) {
        return entry.innerClass().asInternalName().equals(name);
    }

    private static boolean isOuter(@NotNull InnerClassInfo entry, @NotNull String name) {
        return entry.outerClass().map(o -> o.asInternalName().equals(name)).orElse(false);
    }

    @NotNull
    private static List<InnerClassInfo> entriesOf(@NotNull ClassModel model) {
        return model.findAttribute(Attributes.innerClasses())
                .map(InnerClassesAttribute::classes)
                .orElse(List.of());
    }

    @NotNull
    private static List<String> nestMembersOf(@NotNull ClassModel model) {
        return model.findAttribute(Attributes.nestMembers())
                .map(a -> a.nestMembers().stream().map(ClassEntry::asInternalName).toList())
                .orElse(List.of());
    }

    @NotNull
    private static NestMembersAttribute nestMembers(@NotNull Set<String> names) {
        List<ClassDesc> descs = names.stream().map(Jvm::ofInternalName).toList();
        return NestMembersAttribute.ofSymbols(descs);
    }

    /** A comparable form of the entries: they hold constant-pool entries of different pools. */
    @NotNull
    private static List<String> describe(@NotNull List<InnerClassInfo> entries) {
        return entries.stream()
                .map(e ->
                        e.innerClass().asInternalName()
                                + ' '
                                + e.outerClass().map(ClassEntry::asInternalName)
                                + ' '
                                + e.innerName().map(Utf8Entry::stringValue)
                                + ' '
                                + e.flagsMask())
                .toList();
    }
}
