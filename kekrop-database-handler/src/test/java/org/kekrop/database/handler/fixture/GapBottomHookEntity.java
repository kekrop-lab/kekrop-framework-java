package org.kekrop.database.handler.fixture;

import org.kekrop.database.KekropEntity;
import org.kekrop.database.Table;

/**
 * The BOTTOM ({@code @Table}) entity of {@link GapBottomHookBaseDonor}'s
 * chain, deliberately declaring NO hook of any kind: {@code hooks.beforeInsert == null} on this class,
 * yet the visible donor chain carries one (at TWO levels), so {@code TableHandler} must still generate
 * this entity's own {@code kekropBeforeInsert} (relay-only — {@code chainsBeforeInsert == true},
 * {@code hooks.beforeInsert == null}) and wire the shell's {@code beforeInsert(KekropEntity)} override
 * to call it, exactly as it would for an entity that declares its own hook.
 */
@Table
public class GapBottomHookEntity extends GapBottomHookMiddleDonor implements KekropEntity {}
