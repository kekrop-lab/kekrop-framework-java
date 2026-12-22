package org.kekrop.database.it;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import org.kekrop.database.KekropEntity;

/**
 * A hand-written {@link KekropEntity} for {@link ColumnTypeWriteRoundTripIT}: one table row
 * carrying exactly one nullable attribute per {@link org.kekrop.database.ColumnType} constant, standing
 * in for what the handler (a build-time codegen step this module never runs) would generate. Only the
 * plain field accessors are used — {@code save}/{@code delete} are never invoked directly (the suite
 * drives {@link org.kekrop.database.core.crud.CrudExecutor} instead, exactly like the handler-generated
 * contract methods would).
 */
final class ColumnTypeRoundTripEntity implements KekropEntity {

    /** A small sample enum for the {@code ColumnType.ENUM} round trip — nothing
     * about its own constants matters, only that a real Java {@code enum} value round-trips through the
     * ordinary {@link org.kekrop.database.core.crud.CrudExecutor} write/read path. */
    enum SampleEnumVal {
        FIRST,
        SECOND
    }

    private @Nullable Long id;
    private @Nullable String strVal;
    private @Nullable String textVal;
    private @Nullable Integer intVal;
    private @Nullable Long longVal;
    private @Nullable Boolean boolVal;
    private @Nullable BigDecimal decimalVal;
    private @Nullable Instant timestampVal;
    private @Nullable LocalDate dateVal;
    private @Nullable SampleEnumVal enumVal;
    private @Nullable String jsonbVal;
    private @Nullable UUID uuidVal;
    private byte @Nullable [] bytesVal;

    @Override
    public @Nullable Long id() {
        return id;
    }

    void setId(long id) {
        this.id = id;
    }

    @Nullable
    String strVal() {
        return strVal;
    }

    void setStrVal(@Nullable String strVal) {
        this.strVal = strVal;
    }

    @Nullable
    String textVal() {
        return textVal;
    }

    void setTextVal(@Nullable String textVal) {
        this.textVal = textVal;
    }

    @Nullable
    Integer intVal() {
        return intVal;
    }

    void setIntVal(@Nullable Integer intVal) {
        this.intVal = intVal;
    }

    @Nullable
    Long longVal() {
        return longVal;
    }

    void setLongVal(@Nullable Long longVal) {
        this.longVal = longVal;
    }

    @Nullable
    Boolean boolVal() {
        return boolVal;
    }

    void setBoolVal(@Nullable Boolean boolVal) {
        this.boolVal = boolVal;
    }

    @Nullable
    BigDecimal decimalVal() {
        return decimalVal;
    }

    void setDecimalVal(@Nullable BigDecimal decimalVal) {
        this.decimalVal = decimalVal;
    }

    @Nullable
    Instant timestampVal() {
        return timestampVal;
    }

    void setTimestampVal(@Nullable Instant timestampVal) {
        this.timestampVal = timestampVal;
    }

    @Nullable
    LocalDate dateVal() {
        return dateVal;
    }

    void setDateVal(@Nullable LocalDate dateVal) {
        this.dateVal = dateVal;
    }

    @Nullable
    SampleEnumVal enumVal() {
        return enumVal;
    }

    void setEnumVal(@Nullable SampleEnumVal enumVal) {
        this.enumVal = enumVal;
    }

    @Nullable
    String jsonbVal() {
        return jsonbVal;
    }

    void setJsonbVal(@Nullable String jsonbVal) {
        this.jsonbVal = jsonbVal;
    }

    @Nullable
    UUID uuidVal() {
        return uuidVal;
    }

    void setUuidVal(@Nullable UUID uuidVal) {
        this.uuidVal = uuidVal;
    }

    byte @Nullable [] bytesVal() {
        return bytesVal;
    }

    void setBytesVal(byte @Nullable [] bytesVal) {
        this.bytesVal = bytesVal;
    }
}
