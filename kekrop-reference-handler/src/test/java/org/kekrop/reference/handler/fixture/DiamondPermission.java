package org.kekrop.reference.handler.fixture;

/**
 * Reaches {@code KekropReference} along two paths (through both arms below); the hierarchy walk must
 * still terminate and succeed.
 */
public interface DiamondPermission extends DiamondArms.Left, DiamondArms.Right {}
