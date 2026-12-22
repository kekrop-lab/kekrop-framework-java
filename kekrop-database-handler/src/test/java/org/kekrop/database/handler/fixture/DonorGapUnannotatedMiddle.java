package org.kekrop.database.handler.fixture;

/**
 * validation 2: a plain, unannotated class sitting BETWEEN a {@link
 * org.kekrop.database.TableSuperclass @TableSuperclass} donor ({@link AttributeDonorBase}) and {@link
 * DonorGapEntity} — the fixture that makes the intervening class's own (absent, here) {@code @Attribute}
 * fields "silently droppable" if the gap walk did not fire.
 */
public class DonorGapUnannotatedMiddle extends AttributeDonorBase {}
