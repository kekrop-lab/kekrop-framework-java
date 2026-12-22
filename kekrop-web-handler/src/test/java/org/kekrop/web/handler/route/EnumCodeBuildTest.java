package org.kekrop.web.handler.route;

import org.jetbrains.annotations.NotNull;

/** The enum-code oracle ({@link AbstractEnumCodeTest}) over an enum that is a type of this build. */
class EnumCodeBuildTest extends AbstractEnumCodeTest {

    @NotNull
    @Override
    Origin origin() {
        return Origin.BUILD;
    }
}
