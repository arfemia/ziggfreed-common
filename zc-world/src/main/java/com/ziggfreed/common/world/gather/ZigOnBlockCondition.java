package com.ziggfreed.common.world.gather;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.match.MatchSets;
import com.ziggfreed.common.stats.condition.Act;
import com.ziggfreed.common.stats.condition.ActCondition;
import com.ziggfreed.common.stats.condition.ActConditions;
import com.ziggfreed.common.stats.condition.ActShare;
import com.ziggfreed.common.stats.condition.ActWords;

/**
 * An act condition ({@link ActCondition}) that holds only on a block its holder breaks, harvests or places
 * ({@link BlockAct}) that meets every knob, and never as the holder stands, whatever its {@code Inverse} says:
 * the block one of its {@code Blocks} (zc-core's {@link MatchKey}: a {@code BlockFamily:}, an {@code ItemTag:} or a
 * name pattern over the block's id), the moment one of its {@code On}, placed by a player or not, a log of a tall tree
 * or not, a placement continuing a straight run or in the flow after one. Registered into the engine's entity
 * condition map as {@value #TYPE_NAME}. A grant of {@code GatherSpeed}, {@code GatherYield} or {@code BuildThrift}
 * bound {@code While} it counts only on those blocks, read by the gather steps beside the stats they already read and
 * held under the same caps, so a block family's bonus is the shared stat bound to the act, never a
 * {@code GatherSpeed_<Family>} stat per family. {@code Inverse} turns the act's answer around: a block it does not
 * name. A knob the moment cannot answer (a placement's shape asked of a break, a tall tree asked where the step reads
 * no position) never holds.
 *
 * <pre>{@code
 * { "Kind": "Stat", "Stat": "GatherSpeed", "Add": 15,
 *   "While": [ { "Id": "ZigOnBlock", "Blocks": [ "BlockFamily:Ore" ] } ] }
 * { "Kind": "Stat", "Stat": "GatherSpeed", "Add": 20, "While": [ { "Id": "ZigOnBlock", "TallTree": true } ] }
 * { "Kind": "Stat", "Stat": "BuildThrift", "Add": 10, "While": [ { "Id": "ZigOnBlock", "Shaped": true } ] }
 * }</pre>
 */
public final class ZigOnBlockCondition extends Condition implements ActCondition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigOnBlock";

    /** The moments an {@code On} entry may name. */
    static final String[] MOMENT_NAMES = {"Break", "Harvest", "Place"};

    @Nullable
    private String[] blocks;

    @Nullable
    private String[] on;

    @Nullable
    private Boolean placed;

    @Nullable
    private Boolean tallTree;

    @Nullable
    private Boolean shaped;

    @Nullable
    private Boolean straight;

    @Nullable
    private Boolean flowing;

    @Nullable
    private ActShare shared;

    /** {@link #blocks} parsed once, on the first read. */
    @Nullable
    private volatile List<MatchKey> keys;

    /** {@link #on} read once, on the first read; empty for every moment. */
    @Nullable
    private volatile Set<BlockAct.On> moments;

    /** Each block id's answer, dropped whenever the match sets move ({@link MatchSets#generation}). */
    private final Map<String, Boolean> byBlock = new ConcurrentHashMap<>();
    private volatile long byBlockGeneration = Long.MIN_VALUE;

    private static final class Holder {
        static final BuilderCodec<ZigOnBlockCondition> CODEC = BuilderCodec.builder(
                        ZigOnBlockCondition.class, ZigOnBlockCondition::new, Condition.BASE_CODEC)
                .documentation("Holds only on a block its holder breaks, harvests or places that meets every knob, "
                        + "never as the holder stands: a GatherSpeed, GatherYield or BuildThrift grant bound While it "
                        + "counts on those blocks alone. Inverse: a block it does not name.")
                .append(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false), (c, v) -> c.blocks = v, c -> c.blocks)
                .documentation("Match keys over the block's id, any of which counts: a block family "
                        + "(BlockFamily:Ore), an item tag (ItemTag:Type=Rock) or a name pattern (Rock_*). Any block "
                        + "when unauthored.")
                .add()
                .append(new KeyedCodec<>("On", Codec.STRING_ARRAY, false), (c, v) -> c.on = v, c -> c.on)
                .metadata(EditorSchema.oneOf(MOMENT_NAMES))
                .documentation("The moments it counts at, any of which: Break, Harvest (by hand), Place. Every "
                        + "moment when unauthored.")
                .add()
                .append(new KeyedCodec<>("Placed", Codec.BOOLEAN, false), (c, v) -> c.placed = v, c -> c.placed)
                .documentation("A break's question. True: only a block a player placed (the placed-block ledger). "
                        + "False: only one nobody placed. Either when unauthored.")
                .add()
                .append(new KeyedCodec<>("TallTree", Codec.BOOLEAN, false),
                        (c, v) -> c.tallTree = v, c -> c.tallTree)
                .documentation("A break's question. True: only a log in a column of one wood as tall as the gather "
                        + "rules' TallTree.Logs. False: only any other block. Either when unauthored.")
                .add()
                .append(new KeyedCodec<>("Shaped", Codec.BOOLEAN, false), (c, v) -> c.shaped = v, c -> c.shaped)
                .documentation("A placement's question. True: only a placement continuing a straight run of three or "
                        + "in the flow after one. False: only any other placement. Either when unauthored.")
                .add()
                .append(new KeyedCodec<>("Straight", Codec.BOOLEAN, false),
                        (c, v) -> c.straight = v, c -> c.straight)
                .documentation("A placement's question. True: only one continuing a straight run of three. False: "
                        + "only any other placement. Either when unauthored.")
                .add()
                .append(new KeyedCodec<>("Flowing", Codec.BOOLEAN, false), (c, v) -> c.flowing = v, c -> c.flowing)
                .documentation("A placement's question. True: only one in the flow after a straight run (the gather "
                        + "rules' Shaped.FlowSeconds). False: only any other placement. Either when unauthored.")
                .add()
                .append(new KeyedCodec<>("Shared", ActShare.CODEC, false), (c, v) -> c.shared = v, c -> c.shared)
                .documentation("Grants naming the same Shared Id pay at most its Max together on one block. None when "
                        + "unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigOnBlockCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet (a unit-test JVM, which
     * never runs setup); on a server the library's setup registered it first, so this does nothing. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigOnBlockCondition.class, codec());
        }
    }

    /** A block condition with these knobs (a test, a consumer's own default); the shape knobs unauthored. */
    @Nonnull
    public static ZigOnBlockCondition of(@Nullable String[] blocks, @Nullable String[] on, @Nullable Boolean placed,
            @Nullable Boolean tallTree, @Nullable Boolean shaped, @Nullable ActShare shared) {
        ZigOnBlockCondition condition = new ZigOnBlockCondition();
        condition.blocks = blocks == null ? null : blocks.clone();
        condition.on = on == null ? null : on.clone();
        condition.placed = placed;
        condition.tallTree = tallTree;
        condition.shaped = shaped;
        condition.shared = shared;
        return condition;
    }

    /** Outside a block's act it never holds, its {@code Inverse} included. */
    @Override
    public boolean eval(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return false;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return false;
    }

    @Nonnull
    @Override
    public String actKind() {
        return BLOCK;
    }

    /** Pure over the act: what costs a world read is read off it, once, only when a knob asks. */
    @Override
    public boolean holdsOnAct(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> holder,
            @Nonnull Act act, @Nonnull Instant now) {
        return act instanceof BlockAct block && inverse != matches(block);
    }

    /** Does {@code act} meet every knob, before {@code Inverse}? The cheapest read first. */
    boolean matches(@Nonnull BlockAct act) {
        Set<BlockAct.On> wanted = moments();
        if ((!wanted.isEmpty() || !unknownMoments().isEmpty()) && !wanted.contains(act.on())) {
            // An On naming only words no moment has counts at no moment, never at every one.
            return false;
        }
        if (!matchesShape(act.shape())) {
            return false;
        }
        if (!asked(placed, act::placed) || !asked(tallTree, act::tallTree)) {
            return false;
        }
        return keys().isEmpty() || remembered(act.blockId());
    }

    /** The shape knobs against a placement's shape; any written one fails a moment with no shape. */
    private boolean matchesShape(@Nullable RecentPlacements.Shape shape) {
        if (shaped == null && straight == null && flowing == null) {
            return true;
        }
        if (shape == null) {
            return false;
        }
        return (shaped == null || shaped == shape.shaped()) && (straight == null || straight == shape.straight())
                && (flowing == null || flowing == shape.flowing());
    }

    /** Does a written knob meet the act's answer (an answer the moment cannot give meets nothing)? */
    private static boolean asked(@Nullable Boolean knob, @Nonnull Supplier<Boolean> answer) {
        if (knob == null) {
            return true;
        }
        Boolean read = answer.get();
        return read != null && knob.booleanValue() == read.booleanValue();
    }

    /** The gather steps read the speed, yield and thrift stats, and a mod's stat of those lines. */
    @Override
    public boolean readsStat(@Nonnull String statId) {
        String id = statId.trim();
        return startsWithIgnoreCase(id, GatherSpeedSystem.SPEED_STAT) || startsWithIgnoreCase(id, GatherYields.YIELD_STAT)
                || startsWithIgnoreCase(id, ThriftSystem.THRIFT_STAT);
    }

    @Nullable
    @Override
    public ActShare share() {
        return shared;
    }

    @Nonnull
    @Override
    public Message words() {
        Message what = blockWords();
        Set<BlockAct.On> wanted = moments();
        Message words;
        if (wanted.size() == 1) {
            words = GatherText.line("act.block." + wanted.iterator().next().name().toLowerCase(Locale.ROOT), what);
        } else {
            words = GatherText.line("act.block.any", what);
        }
        words = flag(words, placed, "act.block.placed");
        words = flag(words, tallTree, "act.block.tall_tree");
        words = flag(words, shaped, "act.block.shaped");
        words = flag(words, straight, "act.block.straight");
        words = flag(words, flowing, "act.block.flowing");
        return inverse ? ActWords.not(words) : words;
    }

    /** What the blocks read as: each family's name, a tag or a pattern's plain line, "or"-joined; "blocks" for any. */
    @Nonnull
    private Message blockWords() {
        List<Message> names = new ArrayList<>();
        for (MatchKey key : keys()) {
            if (key.form() == MatchKey.Form.BLOCK_FAMILY) {
                names.add(GatherText.familyName(key.set()));
            } else if (key.isSet()) {
                names.add(GatherText.line("act.block.tagged", Msg.raw(key.set())));
            } else {
                names.add(GatherText.line("act.block.named", Msg.raw(key.raw)));
            }
        }
        return names.isEmpty() ? GatherText.line("act.block.blocks") : ActWords.either(names);
    }

    @Nonnull
    private static Message flag(@Nonnull Message words, @Nullable Boolean value, @Nonnull String key) {
        return value == null ? words : ActWords.joined(words, GatherText.line(value ? key : key + ".not"));
    }

    @Override
    public void audit(@Nullable String statId, @Nonnull List<ActConditions.Problem> out) {
        for (String word : unknownMoments()) {
            out.add(new ActConditions.Problem(ActConditions.ACT_UNKNOWN_MOMENT, "its On names '" + word
                    + "', which is none of Break, Harvest or Place, so it counts at no such moment"));
        }
        for (MatchKey key : keys()) {
            if (key.form() == MatchKey.Form.BLOCK_FAMILY && Boolean.FALSE.equals(MatchSets.known(key))) {
                out.add(new ActConditions.Problem(ActConditions.ACT_UNKNOWN_BLOCK_FAMILY, "it names the block family '"
                        + key.set() + "', which this server does not have, so no block is in it"));
            }
        }
        boolean breakKnob = placed != null || tallTree != null;
        boolean placeKnob = shaped != null || straight != null || flowing != null;
        Set<BlockAct.On> wanted = moments();
        boolean breaks = wanted.isEmpty() || wanted.contains(BlockAct.On.BREAK);
        boolean places = wanted.isEmpty() || wanted.contains(BlockAct.On.PLACE);
        if ((breakKnob && placeKnob) || (breakKnob && !breaks) || (placeKnob && !places)) {
            out.add(new ActConditions.Problem(ActConditions.ACT_NEVER_HOLDS, "it asks a break's question (Placed, "
                    + "TallTree) and a placement's (Shaped, Straight, Flowing), or one of them at a moment that cannot "
                    + "answer it, so no block meets it"));
        }
    }

    /** {@link #matchesBlock} answered once per block id until the match sets move. */
    private boolean remembered(@Nonnull String blockId) {
        long generation = MatchSets.generation();
        if (generation != byBlockGeneration) {
            byBlock.clear();
            byBlockGeneration = generation;
        }
        return byBlock.computeIfAbsent(blockId, this::matchesBlock);
    }

    /** Does {@code blockId} match one of the keys? Pure over the keys and the shared match sets. */
    boolean matchesBlock(@Nonnull String blockId) {
        String lower = blockId.toLowerCase(Locale.ROOT);
        for (MatchKey key : keys()) {
            if (key.matches(blockId, lower)) {
                return true;
            }
        }
        return false;
    }

    @Nonnull
    private List<MatchKey> keys() {
        List<MatchKey> cached = keys;
        if (cached != null) {
            return cached;
        }
        List<MatchKey> out = new ArrayList<>();
        if (blocks != null) {
            for (String authored : blocks) {
                MatchKey key = MatchKey.parse(authored);
                if (key != null) {
                    out.add(key);
                }
            }
        }
        keys = List.copyOf(out);
        return keys;
    }

    @Nonnull
    private Set<BlockAct.On> moments() {
        Set<BlockAct.On> cached = moments;
        if (cached != null) {
            return cached;
        }
        Set<BlockAct.On> out = EnumSet.noneOf(BlockAct.On.class);
        if (on != null) {
            for (String authored : on) {
                if (authored == null || authored.isBlank()) {
                    continue;
                }
                for (BlockAct.On moment : BlockAct.On.values()) {
                    if (moment.name().equalsIgnoreCase(authored.trim())) {
                        out.add(moment);
                    }
                }
            }
        }
        moments = out;
        return out;
    }

    /** The {@code On} words written that name no moment, trimmed. */
    @Nonnull
    private List<String> unknownMoments() {
        List<String> out = new ArrayList<>();
        if (on != null) {
            for (String authored : on) {
                if (authored == null || authored.isBlank()) {
                    continue;
                }
                boolean known = false;
                for (BlockAct.On moment : BlockAct.On.values()) {
                    known |= moment.name().equalsIgnoreCase(authored.trim());
                }
                if (!known) {
                    out.add(authored.trim());
                }
            }
        }
        return out;
    }

    private static boolean startsWithIgnoreCase(@Nonnull String id, @Nonnull String prefix) {
        return id.regionMatches(true, 0, prefix, 0, prefix.length());
    }
}
