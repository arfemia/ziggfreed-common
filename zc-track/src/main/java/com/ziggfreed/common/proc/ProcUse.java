package com.ziggfreed.common.proc;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionType;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * A HandUse proc's {@code Use} group: which press of the holder's counts ({@link HandUses}). The press is the holder's
 * own input of {@code Press} (the use key unless written); {@code Hand} asks what they hold, {@code Block} what block
 * the press aims at, {@code Entity} that it aims at someone (and whether an ally); the proc's own {@code Holder} and
 * {@code Target} conditions ask the rest (crouching, a foe family, an effect family on the one touched). A proc that
 * runs on a press keeps it from going on to the game's own use there ({@code Consume}, true unless written), so a
 * talent's touch never also opens a bench or harvests a plant.
 *
 * <pre>{@code
 * "Trigger": "HandUse",
 * "Use": { "Hand": { "Empty": true }, "Entity": { "Ally": true } },
 * "Target": [ { "Id": "ZigEffectFamily", "Family": "Poisoned" } ],
 * "Actions": [ { "RemoveEffect": { "Families": [ "Poisoned" ] } } ]
 * }</pre>
 */
@Internal
public final class ProcUse {

    /** The input a press is unless {@code Press} names another. */
    public static final String DEFAULT_PRESS = "Use";

    /** The inputs a {@code Press} may name: the use key, and the secondary (right) press. */
    static final String[] PRESSES = {"Use", "Secondary"};

    /** The Hand group: what the holder's hand must hold. Any hand when unauthored. */
    public static final class Hand {

        @Nullable protected Boolean empty;
        @Nullable protected String[] items;
        @Nullable protected Integer take;

        public static final BuilderCodec<Hand> CODEC = BuilderCodec.builder(Hand.class, Hand::new)
                .appendInherited(new KeyedCodec<>("Take", Codec.INTEGER, false),
                        (o, v) -> o.take = v, o -> o.take, (o, p) -> o.take = p.take)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How many of the held item the proc takes from the stack in the holder's hand when it "
                        + "runs (never past 64). The press counts only while the hand holds at least that many. "
                        + "Nothing taken when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Empty", Codec.BOOLEAN, false),
                        (o, v) -> o.empty = v, o -> o.empty, (o, p) -> o.empty = p.empty)
                .documentation("True: an empty hand counts. Written alone, only an empty hand counts.").add()
                .appendInherited(new KeyedCodec<>("Items", Codec.STRING_ARRAY, false),
                        (o, v) -> o.items = v, o -> o.items, (o, p) -> o.items = p.items)
                .documentation("The held items that count, by item id, any case, a * matching any run of letters "
                        + "(Ore_* for every ore; * for any item held). Written beside Empty true, either counts.")
                .add()
                .build();

        public Hand() {
        }

        /** How many of the held item the proc takes when it runs, held to [0, 64]. */
        public int take() {
            return take == null ? 0 : Math.max(0, Math.min(64, take));
        }

        /** Does an empty hand count? */
        public boolean empty() {
            return Boolean.TRUE.equals(empty);
        }

        /** The item patterns that count, trimmed; empty for none. */
        @Nonnull
        public List<String> items() {
            return ProcAction.trimmed(items);
        }

        /** Does a hand holding {@code itemId} (null or blank: an empty hand) count? Pure. */
        public boolean holds(@Nullable String itemId) {
            boolean bare = itemId == null || itemId.isBlank() || "Empty".equalsIgnoreCase(itemId.trim());
            List<String> wanted = items();
            if (bare) {
                return empty() || (empty == null && wanted.isEmpty());
            }
            if (wanted.isEmpty()) {
                return empty == null;
            }
            return ProcAsset.namesId(wanted, itemId);
        }
    }

    /** The Block group: the block the press must aim at. */
    public static final class Block {

        @Nullable protected String[] families;
        @Nullable protected String[] ids;
        @Nullable protected String stage;

        public static final BuilderCodec<Block> CODEC = BuilderCodec.builder(Block.class, Block::new)
                .appendInherited(new KeyedCodec<>("Stage", Codec.STRING, false),
                        (o, v) -> o.stage = v, o -> o.stage, (o, p) -> o.stage = p.stage)
                .metadata(EditorSchema.oneOfDocumented(
                        SenseAsset.Where.GROWING, "A farming block still growing: a sapling, a crop not yet ripe",
                        SenseAsset.Where.READY, "A farming block whose growth is over (ripe, full, grown), or any "
                                + "block that is no farming block"))
                .documentation("The growth stage the block must be at, as a sense's Where.Stage reads it. A press "
                        + "on a block at the other stage does not answer the proc, so it stamps none of its waits. "
                        + "The words read are Growing and Ready (any case); a proc naming another word is a "
                        + "validator warning and never runs. Any when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("Block families (Server/ZiggfreedCommon/BlockFamilies) the block may be of.").add()
                .appendInherited(new KeyedCodec<>("Ids", Codec.STRING_ARRAY, false),
                        (o, v) -> o.ids = v, o -> o.ids, (o, p) -> o.ids = p.ids)
                .documentation("Block ids the block may be, any case, a * matching any run of letters (a state of a "
                        + "block reads under its own id, so Bench_Campfire* takes every state of the campfire).")
                .add()
                .build();

        public Block() {
        }

        @Nonnull
        public List<String> families() {
            return ProcAction.trimmed(families);
        }

        @Nonnull
        public List<String> ids() {
            return ProcAction.trimmed(ids);
        }

        /** The stage as written, trimmed, or null when unwritten: the audit reads it to name an unknown word. */
        @Nullable
        public String rawStage() {
            return stage == null || stage.isBlank() ? null : stage.trim();
        }

        /** The stage named, {@link SenseAsset.Where#GROWING} or {@link SenseAsset.Where#READY}; null for any. */
        @Nullable
        public String stage() {
            if (stage == null) {
                return null;
            }
            String s = stage.trim();
            return SenseAsset.Where.GROWING.equalsIgnoreCase(s) ? SenseAsset.Where.GROWING
                    : SenseAsset.Where.READY.equalsIgnoreCase(s) ? SenseAsset.Where.READY : null;
        }
    }

    /** The Entity group: the press must aim at someone. */
    public static final class Entity {

        @Nullable protected Boolean ally;

        public static final BuilderCodec<Entity> CODEC = BuilderCodec.builder(Entity.class, Entity::new)
                .appendInherited(new KeyedCodec<>("Ally", Codec.BOOLEAN, false),
                        (o, v) -> o.ally = v, o -> o.ally, (o, p) -> o.ally = p.ally)
                .documentation("True: only an ally of the holder (a party member, or any player while PvP is off). "
                        + "False: only someone who is not (a creature, a player they may fight). Anyone when "
                        + "unauthored.").add()
                .build();

        public Entity() {
        }

        /** True: only an ally; false: only someone who is not; null: anyone. */
        @Nullable
        public Boolean ally() {
            return ally;
        }
    }

    @Nullable protected String press;
    @Nullable protected Hand hand;
    @Nullable protected Block block;
    @Nullable protected Entity entity;
    @Nullable protected Boolean consume;

    public static final BuilderCodec<ProcUse> CODEC = BuilderCodec.builder(ProcUse.class, ProcUse::new)
            .appendInherited(new KeyedCodec<>("Press", Codec.STRING, false),
                    (o, v) -> o.press = v, o -> o.press, (o, p) -> o.press = p.press)
            .metadata(EditorSchema.oneOf(PRESSES))
            .metadata(EditorSchema.defaultValue(DEFAULT_PRESS))
            .documentation("The press that counts: Use (the use key) or Secondary. Use when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Hand", Hand.CODEC, false),
                    (o, v) -> o.hand = v, o -> o.hand, (o, p) -> o.hand = p.hand)
            .documentation("What the hand must hold: Empty, or Items. Any hand when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Block", Block.CODEC, false),
                    (o, v) -> o.block = v, o -> o.block, (o, p) -> o.block = p.block)
            .documentation("The press must aim at a block of these Families or Ids. Written, a press at no such block "
                    + "never runs the proc.").add()
            .appendInherited(new KeyedCodec<>("Entity", Entity.CODEC, false),
                    (o, v) -> o.entity = v, o -> o.entity, (o, p) -> o.entity = p.entity)
            .documentation("The press must aim at someone within reach (the moment's target; Target conditions ask "
                    + "more of them), an ally or not by Ally. Written, a press at no one never runs the proc.").add()
            .appendInherited(new KeyedCodec<>("Consume", Codec.BOOLEAN, false),
                    (o, v) -> o.consume = v, o -> o.consume, (o, p) -> o.consume = p.consume)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("True: a press this proc ran on goes no further, so the game's own use there (a bench "
                    + "opening, a plant harvested) does not happen too. True when unauthored.").add()
            .build();

    public ProcUse() {
    }

    /** The press that counts, as the engine's input type; the use key unless another is written. */
    @Nonnull
    public InteractionType press() {
        if (press != null && press.trim().toLowerCase(Locale.ROOT).equals("secondary")) {
            return InteractionType.Secondary;
        }
        return InteractionType.Use;
    }

    @Nullable
    public Hand hand() {
        return hand;
    }

    @Nullable
    public Block block() {
        return block;
    }

    @Nullable
    public Entity entity() {
        return entity;
    }

    /** Does a press this proc ran on go no further (true unless written false)? */
    public boolean consumes() {
        return consume == null || consume;
    }
}
