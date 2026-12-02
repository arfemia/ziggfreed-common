package com.ziggfreed.common.stats.gearset;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.owner.OwnerRowLeaves;

/**
 * The Gear Sets owner form's binding ({@code Server/ZiggfreedCommon/OwnerForms/Gear_Sets.json}, an Entries form over
 * {@code mods/ziggfreedcommon/gear-sets.json}): a set's switch, and the numbers of each of its tiers read as words
 * ({@link OwnerRowLeaves}): {@code 2 Armor 3:Max_Health=5} is the amount the second tier adds to a stat, and
 * {@code 2 Armor 3:HoldSeconds=2} how long its conditions must hold. {@code Bonuses} replaces whole under an owner
 * file, so a write puts every tier back with only the changed numbers different.
 */
public final class GearSetOwnerForm {

    /** The form's path for the tier words. */
    public static final String TIERS = "TierWords";

    /** The groups an entry's Reset can leave empty. None: a set's Reset takes the whole list out. */
    private static final List<String> NO_GROUPS = List.of();

    private GearSetOwnerForm() {
    }

    /** The binding of {@code gear-sets.json}, one set at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OwnerLifts.keyedStore(GearSetOwnerLayers.BINDING, GearSetOwnerLayers::file,
                GearSetConfig.getInstance(), GearSetAsset.CODEC, GearSetOwnerLayers::reload,
                List.<OwnerLift>of(tiers()), NO_GROUPS);
    }

    /** The lift that reads a set's tiers as words at {@link #TIERS}. */
    @Nonnull
    public static OwnerLift tiers() {
        return OwnerRowLeaves.of(TIERS, "Bonuses", TIER_ROWS);
    }

    private static final OwnerRowLeaves.Rows TIER_ROWS = new OwnerRowLeaves.Rows() {
        @Override
        @Nonnull
        public String label(@Nonnull JsonObject row) {
            String pieces = OwnerLifts.text(row.get("Pieces"));
            if (pieces != null) {
                return "Pieces " + pieces;
            }
            String armor = OwnerLifts.text(row.get("Armor"));
            if (armor != null) {
                return "Armor " + armor;
            }
            return row.has("Held") ? "Held" : row.has("Utility") ? "Utility" : "";
        }

        @Override
        @Nonnull
        public List<OwnerRowLeaves.Leaf> leaves(@Nonnull JsonObject row) {
            List<OwnerRowLeaves.Leaf> out = new ArrayList<>();
            JsonElement mods = row.get("StatModifiers");
            if (mods != null && mods.isJsonObject()) {
                for (Map.Entry<String, JsonElement> stat : mods.getAsJsonObject().entrySet()) {
                    if (stat.getKey().startsWith("$") || !stat.getValue().isJsonArray()) {
                        continue;
                    }
                    JsonArray list = stat.getValue().getAsJsonArray();
                    for (int k = 0; k < list.size(); k++) {
                        if (list.get(k).isJsonObject()) {
                            out.add(new OwnerRowLeaves.Leaf(stat.getKey() + (k == 0 ? "" : "#" + (k + 1)),
                                    "StatModifiers." + stat.getKey() + "." + k + ".Amount",
                                    OwnerRowLeaves.Kind.NUMBER, null));
                        }
                    }
                }
            }
            if (row.has("While")) {
                out.add(new OwnerRowLeaves.Leaf("HoldSeconds", "HoldSeconds", OwnerRowLeaves.Kind.NUMBER, 0.0));
            }
            return out;
        }
    };
}
