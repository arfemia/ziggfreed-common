package com.ziggfreed.common.i18n;

import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.ziggfreed.common.world.BlockStates;

/**
 * Native-namespace item display-name resolution, shared by any consumer mod that must show a
 * VANILLA (or another mod's) item name without owning a per-player locale seam of its own - the
 * two-tier {@code server.items.<id>.name} (vanilla/base-game) then {@code items.<id>.name}
 * (mod/pack-shipped {@code items.lang}) probe-then-fallback shape a consumer's own name lookup
 * pioneered, lifted here (out of the RPG Stations extraction) so a second consumer does not
 * re-derive it minus the existence-check/raw-fallback safety net that first consumer already
 * proved necessary - a bare {@link Msg#key} with no existence probe hands the client an
 * unresolvable translation key for any item that isn't in the FIRST namespace tried.
 *
 * <p><b>The item asset names itself first.</b> An {@code Item} carries its own
 * {@code TranslationProperties.Name}, the translation key its author actually wrote, and the engine
 * resolves that key for every other surface that shows the item. {@link #itemNameMsg} and
 * {@link #targetNameMsg} therefore ASK the asset ({@link Item#getTranslationMessage()}, which also
 * folds the item's {@code NameArguments}) before falling back to the two namespace conventions
 * below. Guessing {@code server.items.<id>.name} happens to be right for a vanilla item, which
 * leaves its {@code Name} unset and relies on exactly that convention, but it is wrong for any item
 * that names a key of its own - such an item read as a prettified id here while showing its real
 * name everywhere else in the game.
 *
 * <p><b>A block in one of its states is named as its block.</b> The engine registers each state a block authors (a
 * crop's growth stages, a lit furnace, a fence's corner) as a block type of its own under a generated id that no item
 * and no lang key carries ({@code *Plant_Crop_Wheat_Block_State_Definitions_StageFinal}). {@link #itemNameMsg} and
 * {@link #targetNameMsg} read such an id as its block first ({@link BlockStates#shownAs}, the engine's own link), so
 * a grown crop reads as the crop, and the last-resort fallback spells out a state's block without the engine's
 * prefix. Any other id, a generated one that is no block state included, is spelled out exactly as given.
 *
 * <p>Existence is probed against the English catalog only, through the shared {@link LangCatalog}
 * (this library carries no per-player locale seam - the server never reads/caches/persists one, per
 * the MMO's own display-text convention). The returned {@link Message} still resolves in the
 * VIEWER's own locale client-side; the probe only decides WHICH namespace's key to hand the client.
 */
public final class NativeNames {

    private NativeNames() {
    }

    /**
     * Resolves {@code itemId} to a client-resolved item display {@link Message}: the name the item
     * ASSET gives itself when the asset store knows the id and its key is loaded, else the native
     * {@code server.items.<id>.name} key (a vanilla/base-game item), else the
     * {@code items.<id>.name} namespace a mod's own/pack-shipped {@code items.lang} loads under,
     * else a prettified raw fallback ({@link #prettify}) so the client is NEVER handed an
     * unresolvable translation key.
     */
    @Nonnull
    public static Message itemNameMsg(@Nonnull String itemId) {
        return itemNameMsg(itemId, LangCatalog::has);
    }

    /**
     * {@link #itemNameMsg(String)} over an explicit key-existence probe - the decision core a unit
     * test drives, and what a caller composing its own ladder threads its probe through.
     */
    @Nonnull
    public static Message itemNameMsg(@Nonnull String itemId, @Nonnull Predicate<String> keyExists) {
        if (itemId.isBlank()) {
            return Msg.raw("");
        }
        // A block in one of its states (a grown crop, a lit furnace) is named as its block: the state has no item.
        String shown = BlockStates.shownAs(itemId);
        Message authored = assetNameMsg(shown, keyExists);
        if (authored != null) {
            return authored;
        }
        String nativeKey = "server.items." + shown + ".name";
        if (keyExists.test(nativeKey)) {
            return Msg.key(nativeKey);
        }
        String modKey = "items." + shown + ".name";
        if (keyExists.test(modKey)) {
            return Msg.key(modKey);
        }
        return Msg.raw(prettify(spelledOut(itemId, shown)));
    }

    /**
     * The id a name's last resort spells out: for a block in one of its states ({@link BlockStates#isState}) its block
     * without the engine's prefix, so a player never reads the mark or its State Definitions path; any other id exactly
     * as given, a generated one that is no block state included.
     */
    @Nonnull
    private static String spelledOut(@Nonnull String id, @Nonnull String shown) {
        return BlockStates.isState(id) ? BlockStates.withoutPrefix(shown) : id;
    }

    /**
     * The display name an ITEM ASSET gives itself, or null when this id stands no item up, the item
     * named no key of its own, or that key is not loaded. {@link Item#getTranslationKey()} answers
     * the item's authored {@code TranslationProperties.Name} and otherwise the
     * {@code server.items.<id>.name} convention, so the probe here also settles the convention rung
     * for any id the asset store knows; {@link Item#getTranslationMessage()} is what carries the
     * item's {@code NameArguments} across with it.
     *
     * <p>Guarded like every other engine read in this package: an asset store that is not standing
     * (a unit JVM, a lookup before the registry came up) reads as "no item", so a caller falls
     * through to its own ladder rather than seeing an exception.
     */
    @Nullable
    private static Message assetNameMsg(@Nonnull String itemId, @Nonnull Predicate<String> keyExists) {
        try {
            Item item = Item.getAssetMap().getAsset(itemId);
            if (item == null) {
                return null;
            }
            return keyExists.test(item.getTranslationKey()) ? item.getTranslationMessage() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * The display name for an id whose CATEGORY is unknown - an objective's target, a loot
     * subject - asked of the item asset first, then probed across the namespaces the engine ships
     * names in: the two item families, then the two character/creature families, then the
     * prettified raw fallback. One ladder, so every surface that has to name "whatever this id is"
     * reads the same answer.
     */
    @Nonnull
    public static Message targetNameMsg(@Nonnull String id) {
        return targetNameMsg(id, LangCatalog::has);
    }

    /**
     * {@link #targetNameMsg(String)} over an explicit key-existence probe - the decision core a
     * unit test drives, and what a caller composing its own ladder threads its probe through.
     */
    @Nonnull
    public static Message targetNameMsg(@Nonnull String id, @Nonnull Predicate<String> keyExists) {
        if (id.isBlank()) {
            return Msg.raw("");
        }
        // A block broken in one of its states is named as its block, as itemNameMsg names it.
        String shown = BlockStates.shownAs(id);
        Message authored = assetNameMsg(shown, keyExists);
        if (authored != null) {
            return authored;
        }
        for (String key : new String[] {
                "server.items." + shown + ".name", "items." + shown + ".name",
                "server.npcRoles." + shown + ".name", "npcs." + shown + ".name"}) {
            if (keyExists.test(key)) {
                return Msg.key(key);
            }
        }
        return Msg.raw(prettify(spelledOut(id, shown).replace(':', ' ')));
    }

    /**
     * Resolves {@code entityId} to a client-resolved character / creature display {@link Message}:
     * the native {@code server.npcRoles.<id>.name} key when it exists, else the
     * {@code npcs.<id>.name} namespace a mod's own {@code npcs.lang} loads under, else the
     * prettified raw fallback - the same probe-then-fallback shape {@link #itemNameMsg} ends with,
     * over the two namespaces the engine registers role names in. A ROLE carries no self-naming
     * asset field to ask ahead of them, so this ladder starts at the conventions.
     */
    @Nonnull
    public static Message entityNameMsg(@Nonnull String entityId) {
        if (entityId.isBlank()) {
            return Msg.raw("");
        }
        String nativeKey = "server.npcRoles." + entityId + ".name";
        if (LangCatalog.has(nativeKey)) {
            return Msg.key(nativeKey);
        }
        String modKey = "npcs." + entityId + ".name";
        if (LangCatalog.has(modKey)) {
            return Msg.key(modKey);
        }
        return Msg.raw(prettify(entityId));
    }

    /**
     * Resolves {@code zoneId} to a client-resolved place display {@link Message}: the native
     * {@code server.map.zone.<id>} key when it exists, else {@code server.map.region.<id>}, else
     * the prettified raw fallback. The two map namespaces are the engine's own zone and region
     * catalogues, so a vanilla place reads with its shipped name in the viewer's own language.
     */
    @Nonnull
    public static Message zoneNameMsg(@Nonnull String zoneId) {
        if (zoneId.isBlank()) {
            return Msg.raw("");
        }
        String zoneKey = "server.map.zone." + zoneId;
        if (LangCatalog.has(zoneKey)) {
            return Msg.key(zoneKey);
        }
        String regionKey = "server.map.region." + zoneId;
        if (LangCatalog.has(regionKey)) {
            return Msg.key(regionKey);
        }
        return Msg.raw(prettify(zoneId));
    }

    /**
     * Turn a Hytale-style {@code Category_Type_Material} id into spaced, title-cased words,
     * preserving any existing intra-word casing (so {@code Trork_Chieftain} -> "Trork
     * Chieftain", {@code zombie} -> "Zombie"). Ported verbatim from the MMO's {@code
     * content.objective.TargetNameResolver#prettify} (generic, license-free logic, not
     * MMO-specific).
     */
    @Nonnull
    public static String prettify(@Nullable String id) {
        if (id == null || id.isEmpty()) {
            return "";
        }
        String[] words = id.replace('_', ' ').trim().split("\\s+");
        StringBuilder sb = new StringBuilder(id.length());
        for (String w : words) {
            if (w.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(w.charAt(0)));
            if (w.length() > 1) {
                sb.append(w.substring(1));
            }
        }
        return sb.length() > 0 ? sb.toString() : id;
    }
}
