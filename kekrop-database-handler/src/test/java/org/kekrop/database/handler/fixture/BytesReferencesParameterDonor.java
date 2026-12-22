package org.kekrop.database.handler.fixture;

import org.kekrop.database.Attribute;
import org.kekrop.database.ColumnType;
import org.kekrop.database.TableSuperclass;

/** A generic donor with a {@code BYTES} attribute declaring {@code referencesParameter}. */
@TableSuperclass
public abstract class BytesReferencesParameterDonor<E> {

    @SuppressWarnings("unused")
    @Attribute(type = ColumnType.BYTES, referencesParameter = "E")
    private byte[] ownerRef;
}
