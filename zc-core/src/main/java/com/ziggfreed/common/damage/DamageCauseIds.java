package com.ziggfreed.common.damage;

import java.util.List;

/**
 * The game's own damage cause ids that code names, each spelled once here (the game ships them as
 * {@code Server/Entity/Damage/<Id>.json}). The engine offers no constant for them: its {@code DamageCause.PHYSICAL}
 * and the rest are deprecated, so a reader takes the id from here and looks the cause up in
 * {@code DamageCause.getAssetMap()}. Ids only: each reader still matches, folds and falls back exactly as it does.
 */
public final class DamageCauseIds {

    /** The root of a weapon hit's cause: the game's {@code Bludgeoning}, {@code Slashing}, {@code Crush} inherit it. */
    public static final String PHYSICAL = "Physical";

    /** A projectile striking a creature: a root cause of its own, inheriting nothing. */
    public static final String PROJECTILE = "Projectile";

    /** The root of the elemental causes ({@code Fire}, {@code Ice}, {@code Lightning} and the rest inherit it). */
    public static final String ELEMENTAL = "Elemental";

    /** A fall's damage, under the game's {@code Environment} root. */
    public static final String FALL = "Fall";

    /** The three roots one creature's hit on another descends from, in this order: physical, projectile, elemental. */
    public static final List<String> ENTITY_ROOTS = List.of(PHYSICAL, PROJECTILE, ELEMENTAL);

    private DamageCauseIds() {
    }
}
