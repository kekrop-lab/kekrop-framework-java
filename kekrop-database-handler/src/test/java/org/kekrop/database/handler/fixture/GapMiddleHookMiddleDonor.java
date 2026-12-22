package org.kekrop.database.handler.fixture;

import org.kekrop.database.TableSuperclass;

/**
 * The MIDDLE link of {@link GapMiddleHookBaseDonor}'s chain, deliberately
 * declaring NO hook of any kind. Its own generated {@code kekropBeforeInsert} must still exist (it
 * chains into {@link GapMiddleHookBaseDonor}'s own via {@code super}) so {@link GapMiddleHookEntity}'s own
 * {@code super} call resolves — a donor contributing nothing of its own is still a link in the chain, not
 * a hole in it.
 */
@TableSuperclass
public class GapMiddleHookMiddleDonor extends GapMiddleHookBaseDonor {}
