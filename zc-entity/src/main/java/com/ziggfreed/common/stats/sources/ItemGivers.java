package com.ziggfreed.common.stats.sources;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.DefaultModifiers;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.NativeNames;
import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.icon.Textures;
import com.ziggfreed.common.stats.gearset.GearSetEvents;
import com.ziggfreed.common.stats.gearset.GearSetKeys;
import com.ziggfreed.common.stats.sources.StatGivers.Ask;
import com.ziggfreed.common.util.Internal;

/**
 * This module's own givers for {@link StatGivers}: what a player wears and holds, what was added to it, the sets it
 * makes and the effects on them, with what the sheet could name no giver for. (A stat turned into another is named
 * where it is written, {@code condition/ConditionalStats}.)
 */
@Internal
public final class ItemGivers {

    private ItemGivers() {
    }

    /**
     * Claim this module's prefixes for {@code owner}, once, at setup. {@code bridge} is the namespace the equip bridge
     * writes an item's added stats under.
     */
    public static void register(@Nonnull String owner, @Nonnull String bridge) {
        StatGivers.register(StatContribution.WORN, owner, ItemGivers::worn);
        StatGivers.register(DefaultModifiers.WEAPON_MODIFIER_PREFIX, owner, ItemGivers::held);
        StatGivers.register(DefaultModifiers.UTILITY_MODIFIER_PREFIX, owner, ItemGivers::held);
        StatGivers.register(bridge + ":", owner, ItemGivers::added);
        StatGivers.register(GearSetKeys.PREFIX, owner, ItemGivers::set);
        StatGivers.register(StatContribution.EFFECT, owner, ItemGivers::effect);
        StatGivers.register(StatContribution.REST, owner, ask -> StatGivers.somethingElse());
    }

    @Nonnull
    private static Giver worn(@Nonnull Ask ask) {
        return StatContribution.WORN_REST.equals(ask.row().giver())
                ? Giver.of(GiverKind.WORN, StatGivers.line("worn.rest")) : item(GiverKind.WORN, ask);
    }

    @Nonnull
    private static Giver held(@Nonnull Ask ask) {
        return item(GiverKind.HELD, ask);
    }

    @Nonnull
    private static Giver added(@Nonnull Ask ask) {
        return item(GiverKind.ADDED, ask);
    }

    /** The row's own item by its name and picture; one that left between the read and the paint is only an item. */
    @Nonnull
    private static Giver item(@Nonnull GiverKind kind, @Nonnull Ask ask) {
        String id = ask.row().itemId();
        return id == null ? Giver.of(kind, StatGivers.line("item"))
                : Giver.of(kind, NativeNames.itemNameMsg(id)).pictured(IconSpec.ofItem(id));
    }

    /** {@code <set>:<tier>:...}: the set by its title, else as its tile reads a set with none. */
    @Nonnull
    private static Giver set(@Nonnull Ask ask) {
        int colon = ask.rest().indexOf(':');
        Message name = GearSetEvents.nameOf(colon < 0 ? ask.rest() : ask.rest().substring(0, colon));
        return name == null ? Giver.unnamed(GiverKind.SET) : Giver.of(GiverKind.SET, name);
    }

    /**
     * {@code <effect id>}, first that answers: its own {@code Name}; what put it on, as a module that knows its own
     * files says ({@link StatGivers#registerEffectSource}); else only that it is an effect. Its status icon pictures it
     * where the server ships one.
     */
    @Nonnull
    private static Giver effect(@Nonnull Ask ask) {
        if (StatContribution.EFFECT_REST.equals(ask.row().giver())) {
            return Giver.of(GiverKind.EFFECT, StatGivers.line("effect.rest"));
        }
        EntityEffect effect = EntityEffect.getAssetMap().getAsset(ask.rest());
        String name = effect == null ? null : effect.getName();
        if (name != null && !name.isBlank() && ContentKeys.known(name)) {
            return Giver.of(GiverKind.EFFECT, ContentKeys.tr(name)).pictured(iconOf(effect));
        }
        Giver putOnBy = StatGivers.effectGiver(ask.rest());
        return putOnBy != null ? putOnBy
                : Giver.of(GiverKind.EFFECT, StatGivers.line("effect")).pictured(iconOf(effect));
    }

    @Nullable
    private static IconSpec iconOf(@Nullable EntityEffect effect) {
        String path = effect == null ? null : effect.getStatusEffectIcon();
        return Textures.ships(path) ? IconSpec.ofTexture(path) : null;
    }
}
