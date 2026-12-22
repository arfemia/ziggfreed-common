package com.ziggfreed.common.stats.sources;

import java.util.Locale;
import java.util.Objects;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;

/**
 * What sort of thing a {@link Giver} is: a worn piece, an effect, a talent. An open value, so a module or a mod whose
 * engine gives stats makes its own and no list of kinds is kept here; a surface that sorts givers compares the kinds it
 * knows and takes any other as it reads.
 *
 * @param id      the kind's id, {@code Is_Like_This}; two kinds are the same when it is, whatever the case
 * @param nameKey the full lang key of what a player reads it as ("Set Bonus")
 */
public record GiverKind(@Nonnull String id, @Nonnull String nameKey) {

    /** A piece of armor's own stats. */
    public static final GiverKind WORN = own("Worn", "kind.worn");

    /** The held or offhand item's own stats. */
    public static final GiverKind HELD = own("Held", "kind.held");

    /** What was added to an item since it was made: rolls, stamps, enchantments. */
    public static final GiverKind ADDED = own("Added_To_Item", "kind.added");

    /** A gear set's bonus, worded as its tile on the buff bar is. */
    public static final GiverKind SET = new GiverKind("Gear_Set", "ziggfreedcommon.gearset.default.name");

    /** A live effect. */
    public static final GiverKind EFFECT = own("Effect", "kind.effect");

    /** A stat paying onto another while its conditions hold. */
    public static final GiverKind TURNED = own("Turned_Stat", "kind.turned");

    /** Nobody says. */
    public static final GiverKind OTHER = own("Other", "other");

    public GiverKind {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(nameKey, "nameKey");
    }

    @Nonnull
    private static GiverKind own(@Nonnull String id, @Nonnull String key) {
        return new GiverKind(id, StatGivers.PREFIX + key);
    }

    /** What a player reads this kind as. */
    @Nonnull
    public Message words() {
        return Msg.key(nameKey);
    }

    /** Two kinds are one when their ids are, whatever the case or the words. */
    @Override
    public boolean equals(Object other) {
        return other instanceof GiverKind kind && id.equalsIgnoreCase(kind.id);
    }

    @Override
    public int hashCode() {
        return id.toLowerCase(Locale.ROOT).hashCode();
    }
}
