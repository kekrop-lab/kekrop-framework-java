package org.kekrop.web.handler.route;

import org.jetbrains.annotations.NotNull;

/** The enum-code oracle ({@link AbstractEnumCodeTest}) over the same enum read as a compile-classpath neighbour. */
class EnumCodeNeighbourTest extends AbstractEnumCodeTest {

    @NotNull
    @Override
    Origin origin() {
        return Origin.NEIGHBOUR;
    }
}
