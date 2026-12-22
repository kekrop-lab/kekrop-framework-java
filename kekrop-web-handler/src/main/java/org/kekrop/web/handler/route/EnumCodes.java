package org.kekrop.web.handler.route;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.kekrop.model.ast.annotation.KekropAnnotation;
import org.kekrop.model.ast.annotation.map.ReadOnlyKekropAnnotationMap;
import org.kekrop.model.ast.annotation.parameter.KekropAnnotationParameter;
import org.kekrop.model.ast.class_.enum_.KekropEnum;
import org.kekrop.model.ast.class_.enum_.KekropEnumConstant;

/**
 * The wire code of every constant of an enum (WEB-HANDLER-ENUMCODE-1..4): the {@code value} of the constant's
 * {@code org.kekrop.enum_.code.Code} annotation, else the constant's Java name.
 *
 * <p>{@link #codesOf} is the single entry point: it reads the annotation by {@link #CODE_QNAME} and
 * validates the result, so no generator can obtain codes unchecked (WEB-HANDLER-ENUMCODE-4,
 * WEB-HANDLER-ENUMCODE-2).
 */
final class EnumCodes {

    /** Qualified name of the code annotation, matched by name only (WEB-HANDLER-ENUMCODE-4). */
    static final String CODE_QNAME = "org.kekrop.enum_.code.Code";

    private EnumCodes() {}

    /**
     * The codes of {@code enumClass}'s constants in declaration order.
     *
     * @param enumClass the enum, a type of this build or a classpath neighbour, never {@code null}
     * @return one code per constant, never {@code null}, never blank, pairwise distinct
     * @throws RouteTableException if a code is blank, if two constants share a code, or if a {@code @Code}
     *                             carries no string value
     */
    @NotNull
    static List<String> codesOf(@NotNull KekropEnum enumClass) {
        List<String> codes = new ArrayList<>();
        Map<String, String> constantByCode = new HashMap<>();
        for (KekropEnumConstant constant : enumClass.getEnumConstantList()) {
            String code = codeOf(enumClass, constant);
            if (code.isBlank()) {
                throw new RouteTableException(
                        "enum "
                                + enumClass.getQName()
                                + ": constant "
                                + constant.getName()
                                + " has a blank code '"
                                + code
                                + "' (WEB-HANDLER-ENUMCODE-2)");
            }
            String first = constantByCode.putIfAbsent(code, constant.getName());
            if (first != null) {
                throw new RouteTableException(
                        "enum "
                                + enumClass.getQName()
                                + ": constants "
                                + first
                                + " and "
                                + constant.getName()
                                + " have the same code '"
                                + code
                                + "' (WEB-HANDLER-ENUMCODE-2)");
            }
            codes.add(code);
        }
        return codes;
    }

    /**
     * The name of the constant of {@code enumClass} whose code equals {@code code}, or {@code null} when
     * none does. Exact and case-sensitive, like {@code ValueParsers.parseEnumByCode}.
     *
     * @param enumClass the enum, never {@code null}
     * @param code      the code to look up, never {@code null}
     * @return the Java name of the constant, or {@code null}
     * @throws RouteTableException as {@link #codesOf}: the enum is validated first, so a lookup in a broken
     *                             enum fails instead of returning a possibly ambiguous name
     */
    @Nullable
    static String constantNameOfCode(@NotNull KekropEnum enumClass, @NotNull String code) {
        int index = codesOf(enumClass).indexOf(code);
        return index < 0 ? null : enumClass.getEnumConstantList().get(index).getName();
    }

    /**
     * The code of one constant: its {@code @Code} value, else its Java name. The annotation is found by
     * its qualified name (never by class), so this module needs no dependency on the annotation's module.
     *
     * @param enumClass the enum owning the constant, named in the message, never {@code null}
     * @param constant  the constant to read, never {@code null}
     * @return the code, never {@code null}; it may still be blank, which the caller refuses
     * @throws RouteTableException if the {@code @Code} of the constant carries no string {@code value}
     */
    @NotNull
    private static String codeOf(
            @NotNull KekropEnum enumClass, @NotNull KekropEnumConstant constant) {
        ReadOnlyKekropAnnotationMap annotations = constant.getAnnotationMap();
        // Iterate the values, not keySet() + get(): a looked-up annotation is nullable by the map's
        // contract,
        // a listed one is not. The annotation's type is the map key by construction.
        for (KekropAnnotation annotation : annotations.values()) {
            if (CODE_QNAME.equals(annotation.getType().getName())) {
                KekropAnnotationParameter value = annotation.getValues().get("value");
                if (value != null && value.getValue() instanceof String code) {
                    return code;
                }
                throw new RouteTableException(
                        "enum "
                                + enumClass.getQName()
                                + ": constant "
                                + constant.getName()
                                + " carries @Code without a string value (WEB-HANDLER-ENUMCODE-1)");
            }
        }
        return constant.getName();
    }
}
