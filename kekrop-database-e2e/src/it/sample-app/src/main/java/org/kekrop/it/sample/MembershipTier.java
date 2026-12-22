package org.kekrop.it.sample;

/**
 * A small sample enum backing {@link MembershipEntity#tier}: the e2e oracle's
 * own {@code ColumnType.ENUM}-typed field, woven by the real build-time codegen and run against a real
 * PostgreSQL. {@code SILVER}/{@code BRONZE} at 6 characters is the longest {@link Enum#name},
 * comfortably inside {@link MembershipEntity#tier}'s declared {@code length = 10}.
 */
public enum MembershipTier {
    BRONZE, SILVER, GOLD
}
