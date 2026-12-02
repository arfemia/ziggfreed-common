package com.ziggfreed.common.loot;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.owner.OwnerRowLeaves;

/**
 * What an owner may retune on the rows of a loot table, as {@link OwnerRowLeaves} reads them: a roll's chance and
 * switch, a pool entry's weight. Used by the Loot Tables screen over {@code lootables.json}.
 */
public final class LootOwnerLifts {

    /** The form path every table's roll words sit at. */
    public static final String ROLLS = "RollWords";

    /** The form path every table's pool entry words sit at. */
    public static final String ENTRIES = "EntryWords";

    private LootOwnerLifts() {
    }

    /** The roll words of the list at {@code listPath} ({@code Rolls}). */
    @Nonnull
    public static OwnerLift rolls(@Nonnull String formPath, @Nonnull String listPath) {
        return OwnerRowLeaves.of(formPath, listPath, ROLL_ROWS);
    }

    /** The pool entry words of the list at {@code listPath} ({@code Pool.Entries}). */
    @Nonnull
    public static OwnerLift entries(@Nonnull String formPath, @Nonnull String listPath) {
        return OwnerRowLeaves.of(formPath, listPath, ENTRY_ROWS);
    }

    /** The weight words of a stat roll pool's {@code Entries}. */
    @Nonnull
    public static OwnerLift poolEntries(@Nonnull String formPath, @Nonnull String listPath) {
        return OwnerRowLeaves.of(formPath, listPath, new OwnerRowLeaves.Rows() {
            @Override
            @Nonnull
            public String label(@Nonnull JsonObject row) {
                String stat = OwnerLifts.text(row.get("Stat"));
                return stat == null ? "" : stat;
            }

            @Override
            @Nonnull
            public List<OwnerRowLeaves.Leaf> leaves(@Nonnull JsonObject row) {
                return List.of(new OwnerRowLeaves.Leaf("Weight", "Weight", OwnerRowLeaves.Kind.NUMBER, 1.0));
            }
        });
    }

    /** A roll: its chance in percent (a roll with no chance always fires, so it reads 100) and whether it is on. */
    private static final OwnerRowLeaves.Rows ROLL_ROWS = new OwnerRowLeaves.Rows() {
        @Override
        @Nonnull
        public String label(@Nonnull JsonObject row) {
            return describe(row.get("Grants"), OwnerLifts.text(row.get("NameKey")));
        }

        @Override
        @Nonnull
        public List<OwnerRowLeaves.Leaf> leaves(@Nonnull JsonObject row) {
            // A written chance with no Base reads 0 (its Base default); no chance group at all always fires.
            Double base = OwnerLifts.elementAt(row, "Chance") == null ? 100.0 : 0.0;
            return List.of(
                    new OwnerRowLeaves.Leaf("Chance", "Chance.Base", OwnerRowLeaves.Kind.NUMBER, base),
                    new OwnerRowLeaves.Leaf("Enabled", "Enabled", OwnerRowLeaves.Kind.SWITCH, Boolean.TRUE));
        }
    };

    /** A pool entry: its weight (1 when unwritten; 0 parks it, which is how an entry is switched off). */
    private static final OwnerRowLeaves.Rows ENTRY_ROWS = new OwnerRowLeaves.Rows() {
        @Override
        @Nonnull
        public String label(@Nonnull JsonObject row) {
            return describe(row.get("Grants"), null);
        }

        @Override
        @Nonnull
        public List<OwnerRowLeaves.Leaf> leaves(@Nonnull JsonObject row) {
            return List.of(new OwnerRowLeaves.Leaf("Weight", "Weight", OwnerRowLeaves.Kind.NUMBER, 1.0));
        }
    };

    /** What a row's grants hand over, in a word or two: its first item, drop list or command, else its name key. */
    @Nonnull
    static String describe(@Nullable JsonElement grants, @Nullable String nameKey) {
        if (grants != null && grants.isJsonObject()) {
            JsonObject g = grants.getAsJsonObject();
            String first = firstOf(g, "Items", "Item");
            if (first == null) {
                first = firstOf(g, "DropLists", null);
            }
            if (first == null) {
                first = firstOf(g, "Lootables", null);
            }
            if (first != null) {
                return first;
            }
            if (g.has("Commands")) {
                return "a command";
            }
        }
        return nameKey == null ? "" : nameKey;
    }

    @Nullable
    private static String firstOf(@Nonnull JsonObject grants, @Nonnull String list, @Nullable String leaf) {
        JsonElement found = grants.get(list);
        if (found == null || !found.isJsonArray()) {
            return null;
        }
        JsonArray array = found.getAsJsonArray();
        if (array.isEmpty()) {
            return null;
        }
        JsonElement first = array.get(0);
        if (leaf != null && first.isJsonObject()) {
            return OwnerLifts.text(first.getAsJsonObject().get(leaf));
        }
        return OwnerLifts.text(first);
    }
}
