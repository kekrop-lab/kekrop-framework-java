package org.kekrop.bytecode.write;

import org.jetbrains.annotations.NotNull;
import org.kekrop.bytecode.type.TypeMapper;
import org.kekrop.model.ast.class_.KekropClass;
import org.kekrop.model.ast.class_.plain.KekropPlainClass;
import org.kekrop.model.ast.expression.KekropExpression;
import org.kekrop.model.ast.expression.fieldaccessor.FieldAccessorExpression;
import org.kekrop.model.ast.expression.staticclassref.StaticClassReference;
import org.kekrop.model.ast.expression.super_.SuperExpression;
import org.kekrop.model.ast.expression.this_.ThisExpression;
import org.kekrop.model.ast.field.KekropField;
import org.kekrop.model.ast.type.complex.KekropComplexType;

/**
 * Shared write-side helper resolving the <strong>owner internal name</strong> of a field access,
 * used by both the read side ({@link ExpressionEmitter}, {@code getfield}/{@code getstatic}) and the write
 * side ({@link StatementEmitter}, {@code putfield}/{@code putstatic}).
 * <p>
 * The model field ({@link KekropField}) does <em>not</em> record its declaring class, so the owner is
 * derived from the access's receiver:
 * <ul>
 * <li>a static field qualified by a {@link StaticClassReference} is owned by the referenced class;</li>
 * <li>an instance field on a {@code this} receiver is owned by the current class (from the
 * {@link LoweringContext});</li>
 * <li>an instance field on a {@code super} receiver is owned by the current class's superclass —
 * using the direct superclass as the owner is valid because field resolution walks up from it;</li>
 * <li>an instance field on any other receiver (a local or an arbitrary expression) is owned by that
 * receiver's static reference type.</li>
 * </ul>
 * A static access without a class reference, or an instance access with no receiver, fails fast.
 * <p>
 * <strong>Not part of the published API</strong> — an internal of the write pipeline.
 */
final class FieldAccess {

    private static final String OBJECT_INTERNAL_NAME = "java/lang/Object";

    private FieldAccess() {
        // Pure utility: no instances.
    }

    /**
     * The internal name of the class that owns {@code access}'s field.
     *
     * @param access  the field access whose owner is resolved
     * @param context the body's lowering context (supplies the current class for a {@code this}/{@code super}
     *                receiver)
     * @return the owner's JVM internal name
     */
    @NotNull
    static String ownerInternalName(
            @NotNull FieldAccessorExpression access, @NotNull LoweringContext context) {
        KekropField field = access.getField();
        KekropExpression target = access.getTarget();
        if (field.isStatic()) {
            if (target instanceof StaticClassReference reference) {
                return TypeMapper.toInternalName(reference.getType());
            }
            throw new UnsupportedOperationException(
                    "a static field access must be qualified by a class reference; got "
                            + describe(target));
        }
        if (target instanceof ThisExpression) {
            return TypeMapper.toInternalName(context.owner().getType());
        }
        if (target instanceof SuperExpression) {
            return superInternalName(context);
        }
        if (target == null) {
            throw new UnsupportedOperationException(
                    "an instance field access requires a receiver; got no receiver");
        }
        return receiverOwnerInternalName(target);
    }

    /**
     * The internal name of the current class's superclass for a {@code super.field} access: the
     * declared superclass, or {@code java/lang/Object} when none is set (the model carries {@code null} for the
     * implicit {@code Object} superclass). Only a {@link KekropPlainClass} carries a superclass / body, so any
     * other owner kind is a contract violation and fails fast.
     */
    @NotNull
    private static String superInternalName(@NotNull LoweringContext context) {
        KekropClass<?> owner = context.owner();
        if (!(owner instanceof KekropPlainClass plainOwner)) {
            throw new UnsupportedOperationException(
                    "super.field is only supported on a plain class, not "
                            + owner.getClass().getName());
        }
        KekropComplexType superType = plainOwner.getSuperClassType();
        return superType != null ? TypeMapper.toInternalName(superType) : OBJECT_INTERNAL_NAME;
    }

    /**
     * The owner internal name for an instance field on an arbitrary receiver: the receiver's static
     * reference type. A non-reference receiver (a primitive or an array — {@code array.length} is not modeled)
     * fails fast.
     */
    @NotNull
    private static String receiverOwnerInternalName(@NotNull KekropExpression target) {
        String descriptor = ExpressionTypes.descriptorOf(target);
        if (descriptor.charAt(0) != 'L') {
            throw new UnsupportedOperationException(
                    "an instance field receiver must be a reference type, got descriptor '"
                            + descriptor
                            + "'");
        }
        // Strip the leading 'L' and trailing ';' of an object descriptor to recover its internal
        // name.
        return descriptor.substring(1, descriptor.length() - 1);
    }

    private static String describe(KekropExpression target) {
        return target == null ? "no receiver" : target.getClass().getName();
    }
}
