package com.ziggfreed.common.stats.condition;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BinaryOperator;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.condition.HasEffectCondition;
import com.hypixel.hytale.server.core.modules.entity.condition.InFluidCondition;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.ListText;
import com.ziggfreed.common.i18n.Msg;

/**
 * The words an act-scoped grant reads with on a page ({@link ActCondition#words}): every line a keyed sentence in
 * {@code ziggfreedcommon.act.lang}, its numbers typed, so a grant reads "Damage: +5% on hits against Undead" in the
 * reader's own language. A condition asked of an act's target (a heal's or a hit's) names itself three ways, first
 * found: a mod's own words for its kind ({@link #contribute}), the condition's own ({@link Described}: the library's
 * foe family, effect family, health share and ground conditions), else the line keyed by its registered id,
 * {@code ziggfreedcommon.act.target.<id>} lower-cased ({@code target.isplayer}: "a player"), so a mod names its own
 * kind by shipping that one key; with none, a plain line.
 */
public final class ActWords {

    /** The key family every line here resolves under. */
    public static final String PREFIX = "ziggfreedcommon.act.";

    /** A target condition that names itself ("a burning target", "Undead"), its {@code Inverse} included. */
    public interface Described {
        @Nonnull
        Message words();

        /**
         * What someone it holds on is, after "if they are" or "each" ("Undead"), its {@code Inverse} included; null
         * when it has only words that call them a target.
         */
        @Nullable
        default Message beingWords() {
            return null;
        }
    }

    /**
     * A condition asked of its holder that names the state it asks for, as the words after a grant's amount ("while
     * you hold a hatchet", "with 3 or more foes within 6 blocks"), its {@code Inverse} included.
     */
    public interface Holding {
        /** The words, or null when this one asks for something it has none for. */
        @Nullable
        Message holdingWords();
    }

    /** Each mod's words for a condition kind of its own, by the condition's class. */
    private static final Map<Class<?>, Function<Condition, Message>> CONTRIBUTED = new ConcurrentHashMap<>();

    /** Each mod's words for a condition kind of its own asked of the holder, by the condition's class. */
    private static final Map<Class<?>, Function<Condition, Message>> HOLDING = new ConcurrentHashMap<>();

    private ActWords() {
    }

    /**
     * Name a condition kind of a mod's own where it is asked of an act's target (registering again replaces). Setup.
     */
    public static void contribute(@Nonnull Class<? extends Condition> kind, @Nonnull Function<Condition, Message> words) {
        CONTRIBUTED.put(kind, words);
    }

    /**
     * Name a condition kind of a mod's own where a grant asks it of its holder ("while you hold a hatchet"),
     * registering again replaces. Setup. A kind named nowhere reads its id's key, else the plain line
     * ({@link #holdingWord}).
     */
    public static void contributeHolding(@Nonnull Class<? extends Condition> kind,
            @Nonnull Function<Condition, Message> words) {
        HOLDING.put(kind, words);
    }

    /**
     * Does {@code condition} say itself what it asks of a grant's holder, its own words ({@link Holding}) or a mod's
     * for its kind ({@link #contributeHolding})? So it can hold as the holder stands, whatever a hit may also answer.
     */
    static boolean namesHolding(@Nonnull Condition condition) {
        return condition instanceof Holding || HOLDING.containsKey(condition.getClass());
    }

    /**
     * One condition asked of a grant's holder, in words ({@link #holdingNamed}); with none, the plain line that says
     * only that it counts under a condition, so a grant bound to a state never reads as one that always counts.
     */
    @Nonnull
    public static Message holdingWord(@Nonnull Condition condition) {
        Message words = holdingNamed(condition);
        return words != null ? words : line("while.other");
    }

    /**
     * One condition asked of a holder, in words of its own, first found: a mod's for its kind
     * ({@link #contributeHolding}), the condition's own ({@link Holding}), else the line keyed by its registered id,
     * {@code ziggfreedcommon.act.while.<id>} lower-cased ({@code while.zigmoving}: "while you move"), its
     * {@code Inverse} reading {@code while.<id>.not}. A native kind that names what it asks for says it: the liquid of
     * an {@code InFluid} ({@code while.influid.<liquid>}), the effect of a {@code HasEffect} by the effect's own name
     * ({@code while.haseffect}). Null when nothing words it, so a caller that must say the condition or nothing can.
     */
    @Nullable
    public static Message holdingNamed(@Nonnull Condition condition) {
        Function<Condition, Message> contributed = HOLDING.get(condition.getClass());
        if (contributed != null) {
            try {
                Message words = contributed.apply(condition);
                if (words != null) {
                    return words;
                }
            } catch (Throwable t) {
                // A mod's words that throw: the lines below.
            }
        }
        if (condition instanceof Holding holding) {
            return holding.holdingWords();
        }
        String id = idOf(condition);
        BsonDocument written = id == null ? null : written(condition);
        if (written == null) {
            return null;
        }
        String key = PREFIX + "while." + id.toLowerCase(Locale.ROOT);
        String not = isTrue(written.get("Inverse")) ? ".not" : "";
        if (condition instanceof HasEffectCondition) {
            BsonValue effectId = written.get("EffectId");
            EntityEffect effect = effectId == null || !effectId.isString() ? null
                    : EntityEffect.getAssetMap().getAsset(effectId.asString().getValue());
            return effect == null || effect.getName() == null || effect.getName().isBlank() ? null
                    : Msg.key(key + not, ContentKeys.tr(effect.getName()));
        }
        if (condition instanceof InFluidCondition) {
            String liquid = liquid(written);
            key = liquid == null ? key : key + "." + liquid;
        }
        return LangCatalog.has(key + not) ? Msg.key(key + not) : null;
    }

    /**
     * A reading of the moment a bonus needs above nothing ({@code hytale:held_tag} of {@code Family:Spear}), as the
     * words after it ("with a spear in hand"): the line {@code ziggfreedcommon.act.while.factor.<factor>.<param>},
     * each lower-cased with every mark an underscore ({@code while.factor.hytale_held_tag.family_spear}), so a mod
     * words its own by shipping that key. Null where no file ships it.
     */
    @Nullable
    public static Message factorNamed(@Nonnull String factorId, @Nullable String param) {
        String key = PREFIX + "while.factor." + segment(factorId)
                + (param == null || param.isBlank() ? "" : "." + segment(param));
        return LangCatalog.has(key) ? Msg.key(key) : null;
    }

    @Nonnull
    private static String segment(@Nonnull String id) {
        return id.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
    }

    /**
     * The one liquid every {@code FluidIds} entry of an {@code InFluid} is a form of, by the word its id starts with
     * ({@code Water}, {@code Water_Source} and {@code Water_Finite} are {@code water}); null for more than one, or for
     * tags.
     */
    @Nullable
    private static String liquid(@Nonnull BsonDocument inFluid) {
        BsonValue ids = inFluid.get("FluidIds");
        BsonValue tags = inFluid.get("Tags");
        Set<String> liquids = new HashSet<>();
        if (ids != null && ids.isArray() && (tags == null || !tags.isArray() || tags.asArray().isEmpty())) {
            for (BsonValue id : ids.asArray()) {
                liquids.add(id.isString()
                        ? id.asString().getValue().trim().split("_", 2)[0].toLowerCase(Locale.ROOT) : "");
            }
        }
        return liquids.size() == 1 ? liquids.iterator().next() : null;
    }

    /**
     * How many of {@code who} ({@code foes}, {@code allies}) a holder condition asks to be near, as its words: "with 3 or
     * more foes within 6 blocks", "with 1 to 2 allies within 8 blocks", "with exactly 2 foes within 4 blocks", "with no
     * foe within 4 blocks", "with any number of foes within 6 blocks" (a {@code Min} of 0 and no {@code Max}, which
     * always holds), followed by what each must be when {@code such} asks anything of them ("each sprinting",
     * {@link #being}, else as a target reads), and turned around by {@code inverse}. Each line is {@code while.near.<who>.<min|max|range|exactly|none|any>}, its plurals written in
     * the lang value.
     */
    @Nonnull
    public static Message near(@Nonnull String who, int min, @Nullable Integer max, double radius,
            @Nullable Condition[] such, boolean inverse) {
        String base = "while.near." + who + ".";
        Message words;
        if (max != null && max <= 0) {
            words = line(base + "none", radius);
        } else if (max == null) {
            words = min <= 0 ? line(base + "any", radius) : line(base + "min", min, radius);
        } else if (min <= 0) {
            words = line(base + "max", max, radius);
        } else if (min == max) {
            words = line(base + "exactly", min, radius);
        } else {
            words = line(base + "range", min, max, radius);
        }
        if (such != null && such.length > 0) {
            Message being = being(such);
            words = line("while.near.such", words, being != null ? being : targetWords(such));
        }
        return inverse ? not(words) : words;
    }

    /**
     * What a bonus asks of those it reaches besides its holder, as the words after its amount ("if they are not
     * sprinting and not guarding"); null where one of {@code conditions} has no words for them ({@link #being}).
     */
    @Nullable
    public static Message reached(@Nonnull Condition[] conditions) {
        Message being = being(conditions);
        return being == null ? null : line("while.reached", being);
    }

    /**
     * What each of {@code conditions} makes of someone it holds on, all of them ("sprinting", "not guarding and
     * Undead"): the condition's own words ({@link Described#beingWords}), else the line keyed by its registered id,
     * {@code ziggfreedcommon.act.being.<id>} lower-cased, its {@code Inverse} reading {@code being.<id>.not}. Null when
     * one has neither, or for none.
     */
    @Nullable
    private static Message being(@Nonnull Condition[] conditions) {
        List<Message> parts = new ArrayList<>();
        for (Condition condition : conditions) {
            Message words;
            if (condition instanceof Described described) {
                words = described.beingWords();
            } else {
                String id = idOf(condition);
                BsonDocument written = id == null ? null : written(condition);
                String key = written == null ? null : PREFIX + "being." + id.toLowerCase(Locale.ROOT)
                        + (isTrue(written.get("Inverse")) ? ".not" : "");
                words = key != null && LangCatalog.has(key) ? Msg.key(key) : null;
            }
            if (words == null) {
                return null;
            }
            parts.add(words);
        }
        return parts.isEmpty() ? null : both(parts);
    }

    /** {@code condition} as its own codec writes it (a native kind keeps its fields to itself); null when unreadable. */
    @Nullable
    private static BsonDocument written(@Nonnull Condition condition) {
        try {
            BsonValue encoded = Condition.CODEC.encode(condition, new ExtraInfo());
            return encoded != null && encoded.isDocument() ? encoded.asDocument() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isTrue(@Nullable BsonValue value) {
        return value != null && value.isBoolean() && value.asBoolean().getValue();
    }

    /** One of this family's lines, its arguments bound as given (a number a typed param). */
    @Nonnull
    public static Message line(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(PREFIX + key, args);
    }

    /** Two parts joined as a clause list ("{0}, {1}"). */
    @Nonnull
    public static Message joined(@Nonnull Message first, @Nonnull Message second) {
        return line("join", first, second);
    }

    /** {@code words} turned around ("not {0}"), for a condition's {@code Inverse}. */
    @Nonnull
    public static Message not(@Nonnull Message words) {
        return line("not", words);
    }

    /** {@code parts} as one "a or b or c"; an empty line for none. */
    @Nonnull
    public static Message either(@Nonnull List<Message> parts) {
        return chained(parts, ListText::or);
    }

    /** {@code parts} as one "a and b and c"; an empty line for none. */
    @Nonnull
    public static Message both(@Nonnull List<Message> parts) {
        return chained(parts, ListText::and);
    }

    /** What the targets {@code conditions} ask for read as: each condition's words, all of them ("a and b"). */
    @Nonnull
    public static Message targetWords(@Nullable Condition[] conditions) {
        List<Message> parts = new ArrayList<>();
        if (conditions != null) {
            for (Condition condition : conditions) {
                if (condition != null) {
                    parts.add(targetWord(condition));
                }
            }
        }
        return parts.isEmpty() ? line("target.any") : both(parts);
    }

    /** One target condition's words: a mod's, its own, its id's key (turned around by Inverse), else the plain line. */
    @Nonnull
    static Message targetWord(@Nonnull Condition condition) {
        Function<Condition, Message> contributed = CONTRIBUTED.get(condition.getClass());
        if (contributed != null) {
            try {
                Message words = contributed.apply(condition);
                if (words != null) {
                    return words;
                }
            } catch (Throwable t) {
                // A mod's words that throw: the plain line below.
            }
        }
        if (condition instanceof Described described) {
            return described.words();
        }
        String id = idOf(condition);
        if (id != null) {
            String key = PREFIX + "target." + id.toLowerCase(Locale.ROOT);
            BsonDocument written = LangCatalog.has(key) ? written(condition) : null;
            if (written != null) {
                return isTrue(written.get("Inverse")) ? not(Msg.key(key)) : Msg.key(key);
            }
        }
        return line("target.other");
    }

    /** The id {@code condition}'s kind is registered under in the engine's condition map, or null. */
    @Nullable
    static String idOf(@Nonnull Condition condition) {
        try {
            return Condition.CODEC.getIdFor(condition.getClass());
        } catch (Throwable t) {
            return null;
        }
    }

    /** {@code key}'s line when the catalogue ships it, else {@code fallback} as written (an id no file names). */
    @Nonnull
    public static Message keyedOr(@Nonnull String fullKey, @Nonnull String fallback) {
        return LangCatalog.has(fullKey) ? Msg.key(fullKey) : Msg.raw(fallback);
    }

    /** {@code parts} each joined to the next by {@code glue}, the library's own "and" or "or" ({@link ListText}). */
    @Nonnull
    private static Message chained(@Nonnull List<Message> parts, @Nonnull BinaryOperator<Message> glue) {
        if (parts.isEmpty()) {
            return Msg.raw("");
        }
        Message out = parts.get(0);
        for (int i = 1; i < parts.size(); i++) {
            out = glue.apply(out, parts.get(i));
        }
        return out;
    }
}
