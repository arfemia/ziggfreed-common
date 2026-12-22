package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.builtin.tagset.TagSetPlugin;
import com.hypixel.hytale.builtin.tagset.config.NPCGroup;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition: is the entity a creature of a foe family, a member of any of the game's own NPC groups
 * ({@code Server/NPC/Groups/}) named under {@code Groups}? Read as the engine's own kill objectives read it: the
 * creature's role index in the group's flattened member set ({@code TagSetPlugin}, two hash lookups, no allocation).
 * Registered into the engine's entity condition map as {@value #TYPE_NAME} (R700).
 *
 * <p>A family is a native NPC group: the library ships one per foe family ({@code Zig_Foe_Undead} includes vanilla's
 * {@code Undead} and the undead roles outside it), so a pack retunes or extends a family by overriding that group's
 * file. A role has no {@code Tags} of its own to opt in with, so a group is the one handle. A family never holds a
 * boss or an elite (R672): every shipped one excludes vanilla's boss, elite and encounter-target groups
 * ({@code ExcludeGroups}) and their role names ({@code ExcludeRoles}, applied last, so a family's own
 * {@code IncludeRoles} cannot bring one back), and an override keeps both lists.
 *
 * <pre>{@code
 * { "Id": "ZigFoeFamily", "Groups": [ "Zig_Foe_Undead" ] }
 * }</pre>
 */
@Internal
public final class ZigFoeFamilyCondition extends Condition implements ActWords.Described {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigFoeFamily";

    /** The library's NPC group of every boss and elite the foe families leave out. */
    public static final String BOSS_OR_ELITE_GROUP = "Zig_Boss_Or_Elite";

    @Nullable
    private String[] groups;

    /** Each named group's index once found ({@link AssetMapWithIndexes#NOT_FOUND} until then). */
    @Nullable
    private volatile int[] resolved;

    private static final class Holder {
        static final BuilderCodec<ZigFoeFamilyCondition> CODEC = BuilderCodec.builder(
                        ZigFoeFamilyCondition.class, ZigFoeFamilyCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the entity is a creature in any of the NPC groups named.")
                .append(new KeyedCodec<>("Groups", Codec.STRING_ARRAY, false), (c, v) -> c.groups = v, c -> c.groups)
                .metadata(EditorSchema.assetRef(NPCGroup.class))
                .documentation("NPC group ids (Server/NPC/Groups file names): the library ships one per foe family, "
                        + "Zig_Foe_<Family>. A group this server does not have counts nothing.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigFoeFamilyCondition> codec() {
        return Holder.CODEC;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        if (groups == null || groups.length == 0) {
            return false;
        }
        try {
            NPCComponent npc = componentAccessor.getComponent(ref, NPCComponent.getComponentType());
            if (npc == null) {
                return false;
            }
            int role = npc.getNPCTypeIndex();
            int[] indexes = indexes();
            for (int index : indexes) {
                if (inSet(index, role)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Is {@code ref} a creature in the NPC group {@code groupId} (a player, or a group this server does not have:
     * no)? The same read as the condition's, for code that asks one group without an authored condition.
     */
    public static boolean inGroup(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull String groupId) {
        try {
            NPCComponent npc = accessor.getComponent(ref, NPCComponent.getComponentType());
            return npc != null && inSet(NPCGroup.getAssetMap().getIndex(groupId), npc.getNPCTypeIndex());
        } catch (Throwable t) {
            return false;
        }
    }

    /** The groups as written, trimmed, blanks dropped. */
    @Nonnull
    public List<String> groupIds() {
        List<String> out = new ArrayList<>();
        if (groups != null) {
            for (String group : groups) {
                if (group != null && !group.isBlank()) {
                    out.add(group.trim());
                }
            }
        }
        return out;
    }

    /**
     * As an act's target: each group's own line ({@code ziggfreedcommon.act.foe.<group>}, "Undead"), else the plain one
     * naming its id, joined by "or", turned around by Inverse.
     */
    @Nonnull
    @Override
    public Message words() {
        List<Message> names = new ArrayList<>();
        for (String id : groupIds()) {
            String key = ActWords.PREFIX + "foe." + id.toLowerCase(Locale.ROOT);
            names.add(LangCatalog.has(key) ? Msg.key(key) : ActWords.line("foe.other", id));
        }
        Message words = names.isEmpty() ? ActWords.line("target.other") : ActWords.either(names);
        return inverse ? ActWords.not(words) : words;
    }

    /** The groups' own lines ({@link #words}), or null when one of them has none and would read by its id. */
    @Nullable
    @Override
    public Message beingWords() {
        List<String> ids = groupIds();
        return !ids.isEmpty() && ids.stream().allMatch(
                id -> LangCatalog.has(ActWords.PREFIX + "foe." + id.toLowerCase(Locale.ROOT))) ? words() : null;
    }

    /** Is the role {@code role} in the group at {@code groupIndex} (not found: no)? */
    static boolean inSet(int groupIndex, int role) {
        return groupIndex != AssetMapWithIndexes.NOT_FOUND && TagSetPlugin.get(NPCGroup.class).tagInSet(groupIndex, role);
    }

    /** The groups' indexes, looked up again while any is still missing (a group a later pack ships). */
    @Nonnull
    private int[] indexes() {
        int[] current = resolved;
        if (current != null) {
            return current;
        }
        String[] named = groups == null ? new String[0] : groups;
        int[] out = new int[named.length];
        boolean all = true;
        for (int i = 0; i < named.length; i++) {
            out[i] = named[i] == null || named[i].isBlank() ? AssetMapWithIndexes.NOT_FOUND
                    : NPCGroup.getAssetMap().getIndex(named[i].trim());
            all &= out[i] != AssetMapWithIndexes.NOT_FOUND;
        }
        if (all) {
            resolved = out;
        }
        return out;
    }
}
