package com.ziggfreed.common.world.growth;

import java.nio.file.Path;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.factor.HytaleFactors;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of {@link FertilizerReachAsset}, keyed by rule id, and the one reading of how
 * far a player's fertilizer reaches ({@link #acrossFor}). The owner layer, from {@code mods/ziggfreedcommon/}{@value
 * #OWNER_FILE}, wins over the packs, and the Fertilizer Reach screen on {@code /zigadmin} writes it ({@link #BINDING}).
 * A top-level {@code Requires} naming a missing mod keeps a pack's rule out ({@link #MOD_GATE_STORE}).
 */
@Internal
public final class FertilizerReachConfig extends AbstractKeyedAssetConfig<FertilizerReachAsset> {

    /** The owner file over the rules. */
    public static final String OWNER_FILE = "fertilizer-reach.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    /** The store's name in the mod gate's drop lines. */
    public static final String MOD_GATE_STORE = "FertilizerReach";

    /** The widest square a rule may reach, in blocks across. */
    public static final int MAX_ACROSS = 9;

    /**
     * What starts a pick-text word quoting a rule's width: {@code "@fertilizer:<rule id>.Across"}, the {@code
     * Across.Base} of the resolved rule (an owner's retune included), so a line saying how far the fertilizer covers
     * follows the rule and quotes no copied number.
     */
    public static final String WORD = "@fertilizer:";

    private static final String ACROSS_LEAF = ".Across";

    private static final FertilizerReachConfig INSTANCE = new FertilizerReachConfig();

    private static final FactorRegistry FACTORS = factors();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private FertilizerReachConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static FertilizerReachConfig getInstance() {
        return INSTANCE;
    }

    private static FactorRegistry factors() {
        FactorRegistry registry = new FactorRegistry("fertilizer_reach");
        HytaleFactors.registerInto(registry, "ziggfreedcommon");
        return registry;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file, for the binding that writes it. */
    @Nonnull
    public static Path file() {
        return directory.resolve(OWNER_FILE);
    }

    /** (Re)read the owner file into the owner layer. From the store's own load event, after the packs. */
    public static void reloadOwner() {
        OwnerLayerReader.apply("fertilizer reach", file(), FertilizerReachAsset.class, FertilizerReachAsset.CODEC,
                INSTANCE, "fertilizer reach rules", r -> GateSpec.missingMod(r.requires()));
    }

    /**
     * How many blocks across the square the player's one use of fertilizer covers: the widest of the switched-on rules
     * they meet, read about them, held between 1 and {@value #MAX_ACROSS}; 1 (the block used on alone, as the game
     * does) when they meet none. World thread.
     */
    public static int acrossFor(@Nonnull Ref<EntityStore> player, @Nullable World world) {
        try {
            if (!player.isValid()) {
                return 1;
            }
            FactorContext about = FactorContext.builder().store(player.getStore()).subject(player).world(world)
                    .build();
            int widest = 1;
            for (FertilizerReachAsset rule : INSTANCE.all().values()) {
                FactorFormula across = rule == null || !rule.enabled() ? null : rule.across();
                if (across == null) {
                    continue;
                }
                if (rule.liveRequires() != null && !StoreGates.passes(rule.liveRequires(),
                        GateQuery.builder().context(about).local(FACTORS).build())) {
                    continue;
                }
                double value = across.evaluate(FACTORS, about);
                if (Double.isFinite(value)) {
                    widest = Math.max(widest, held(value));
                }
            }
            return widest;
        } catch (Throwable t) {
            return 1;
        }
    }

    /**
     * The pick-text word's answer: {@code rest} is what follows {@value #WORD}, {@code <rule id>.Across}, answered with
     * that rule's {@code Across.Base} as a whole number held as {@link #acrossFor} holds it; null for any other word or
     * a rule with no width, so the authored text stays as written.
     */
    @Nullable
    public static Object word(@Nullable String rest) {
        if (rest == null || !rest.endsWith(ACROSS_LEAF)) {
            return null;
        }
        String id = rest.substring(0, rest.length() - ACROSS_LEAF.length()).trim();
        FertilizerReachAsset rule = id.isEmpty() ? null : INSTANCE.resolve(id);
        FactorFormula across = rule == null ? null : rule.across();
        Double base = across == null ? null : across.getBase();
        if (base == null || !Double.isFinite(base)) {
            return null;
        }
        return Long.valueOf(held(base));
    }

    /** A width held to a whole number of blocks between 1 and {@value #MAX_ACROSS}. */
    static int held(double across) {
        return (int) Math.max(1, Math.min(MAX_ACROSS, Math.round(across)));
    }
}
