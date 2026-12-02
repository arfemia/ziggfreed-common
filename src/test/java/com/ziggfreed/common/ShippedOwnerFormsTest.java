package com.ziggfreed.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziggfreed.common.achievement.asset.AchievementOwnerLayer;
import com.ziggfreed.common.calendar.CalendarOwnerForm;
import com.ziggfreed.common.commerce.fold.CommerceOwnerBindings;
import com.ziggfreed.common.damage.weakspot.WeakSpotSettingsConfig;
import com.ziggfreed.common.encounter.EncounterOwnerForm;
import com.ziggfreed.common.instance.reward.DropRarityOwnerLayers;
import com.ziggfreed.common.loot.LootableOwnerLayers;
import com.ziggfreed.common.loot.stamp.RollPoolOwnerLayers;
import com.ziggfreed.common.loot.trigger.BonusRowOwnerLayers;
import com.ziggfreed.common.stats.StatCeilings;
import com.ziggfreed.common.stats.condition.ConditionalStatConfig;
import com.ziggfreed.common.stats.condition.EffectFamilyConfig;
import com.ziggfreed.common.stats.gearset.GearSetOwnerLayers;
import com.ziggfreed.common.world.gather.GatherRulesConfig;
import com.ziggfreed.common.world.gather.GatherShapeOwnerLayers;
import com.ziggfreed.common.encounter.EncounterOwnerForm;
import com.ziggfreed.common.instance.claims.RewardChestForm;
import com.ziggfreed.common.instance.dungeon.DungeonOwnerForm;
import com.ziggfreed.common.instance.hub.HubDistrictOwnerLayers;
import com.ziggfreed.common.instance.leaderboard.statboard.StatPeriodForm;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementOwnerForm;
import com.ziggfreed.common.objectives.title.TitleOwnerForm;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.party.PartySettingsOwnerLayers;
import com.ziggfreed.common.party.board.PartyBoardConfig;
import com.ziggfreed.common.party.board.PartyNoteConfig;
import com.ziggfreed.common.proc.ProcOwnerLayers;
import com.ziggfreed.common.progress.asset.GeneratorRowConfig;
import com.ziggfreed.common.quest.asset.QuestOwnerEntries;
import com.ziggfreed.common.reputation.ReputationOwnerForm;
import com.ziggfreed.common.settings.PlayerSettingsOwnerLayers;
import com.ziggfreed.common.shop.asset.ShopEntryOwnerLayer;
import com.ziggfreed.common.track.asset.TrackOwnerLayers;
import com.ziggfreed.common.track.pick.TrackPickOwnerLayers;
import com.ziggfreed.common.track.pick.TrackPickRespecConfig;
import com.ziggfreed.common.track.stance.TrackStanceConfig;
import com.ziggfreed.common.ui.form.OwnerFormAsset;
import com.ziggfreed.common.ui.form.OwnerFormKind;

/**
 * Every owner form the library ships (each module's {@code Server/ZiggfreedCommon/OwnerForms/*.json}, found by walking
 * the modules, never a named list) is a screen an owner can read (R1199): every setting carries a label and a line of
 * help, every word it shows is a key an en-US lang file ships, every path is one a form may write, every kind is one
 * of the list with its bounds the right way round and a choice's choices written, and no two forms of one section of
 * the owner menu share a place. The forms this table names edit exactly the owner file their store binds, one line
 * each.
 */
class ShippedOwnerFormsTest {

    /** A form and the binding id of the owner file it must name. */
    private static final Map<String, String> BOUND = new LinkedHashMap<>();

    static {
        BOUND.put("Track_Stances", TrackStanceConfig.BINDING);
        BOUND.put("Track_Pick_Respecs", TrackPickRespecConfig.BINDING);
        BOUND.put("Track_Pick_Prices", TrackPickOwnerLayers.BINDING);
        BOUND.put("Track_Builds", TrackOwnerLayers.BINDING);
        BOUND.put("Track_Respec", TrackOwnerLayers.BINDING);
        BOUND.put("Track_Levels", TrackOwnerLayers.BINDING);
        BOUND.put("Track_Gain", TrackOwnerLayers.BINDING);
        BOUND.put("Procs", ProcOwnerLayers.PROCS_BINDING);
        BOUND.put("Counters", ProcOwnerLayers.COUNTERS_BINDING);
        BOUND.put("Generator_Rows", GeneratorRowConfig.BINDING);
        BOUND.put("Achievements", AchievementOwnerLayer.BINDING);
        BOUND.put("Shop_Offers", ShopEntryOwnerLayer.BINDING);
        BOUND.put("Shops", CommerceOwnerBindings.SHOPS);
        BOUND.put("Shop_Pools", CommerceOwnerBindings.SHOP_POOLS);
        BOUND.put("Boards", CommerceOwnerBindings.BOARDS);
        BOUND.put("Wallets", CommerceOwnerBindings.CURRENCIES);
        BOUND.put("Bounties", CommerceOwnerBindings.BOUNTIES);
        BOUND.put("Party_Board", PartyBoardConfig.BINDING);
        BOUND.put("Party_Settings", PartySettingsOwnerLayers.BINDING);
        BOUND.put("Party_Notes", PartyNoteConfig.BINDING);
        BOUND.put("Hub_Districts", HubDistrictOwnerLayers.BINDING);
        BOUND.put("Reward_Chests", RewardChestForm.BINDING);
        BOUND.put("Calendar_Events", CalendarOwnerForm.BINDING);
        BOUND.put("Reputations", ReputationOwnerForm.BINDING);
        BOUND.put("Dungeons", DungeonOwnerForm.BINDING);
        BOUND.put("Encounters", EncounterOwnerForm.BINDINGS);
        BOUND.put("Encounter_Participation", EncounterOwnerForm.PARTICIPATION);
        BOUND.put("Record_Periods", StatPeriodForm.BINDING);
        BOUND.put("Quests", QuestOwnerEntries.BINDING);
        BOUND.put("Quest_Repeats", QuestOwnerEntries.BINDING);
        BOUND.put("Quest_Resets", QuestOwnerEntries.BINDING);
        BOUND.put("Quest_Runs", QuestOwnerEntries.BINDING);
        BOUND.put("Titles", TitleOwnerForm.BINDING);
        BOUND.put("Player_Defaults", PlayerSettingsOwnerLayers.BINDING);
        BOUND.put("Npc_Placement_Details", NpcPlacementOwnerForm.BINDING);
        BOUND.put("Npc_Trainer_Reach", NpcPlacementOwnerForm.BINDING);
        BOUND.put("Lootables", LootableOwnerLayers.BINDING);
        BOUND.put("Roll_Pools", RollPoolOwnerLayers.BINDING);
        BOUND.put("Bonus_Rows", BonusRowOwnerLayers.BINDING);
        BOUND.put("Drop_Rarities", DropRarityOwnerLayers.BINDING);
        BOUND.put("Gear_Sets", GearSetOwnerLayers.BINDING);
        BOUND.put("Conditional_Stats", ConditionalStatConfig.BINDING);
        BOUND.put("Effect_Families", EffectFamilyConfig.BINDING);
        BOUND.put("Conditional_Foes", ConditionalStatConfig.BINDING);
        BOUND.put("Conditional_Hit_Min", ConditionalStatConfig.BINDING);
        BOUND.put("Conditional_Hit_Max", ConditionalStatConfig.BINDING);
        BOUND.put("Stat_Ceilings", StatCeilings.BINDING);
        BOUND.put("Weak_Spots", WeakSpotSettingsConfig.BINDING);
        BOUND.put("Gather_Shapes", GatherShapeOwnerLayers.BINDING);
        BOUND.put("Gather_Rules", GatherRulesConfig.BINDING);
        BOUND.put("Npc_Trainer_Takes", NpcPlacementOwnerForm.BINDING);
    }

    private static final Path FORMS = Path.of("src", "main", "resources", "Server", "ZiggfreedCommon", "OwnerForms");
    private static final Path LANGS = Path.of("src", "main", "resources", "Server", "Languages", "en-US");

    @Test
    void everyShippedFormIsReadableAndInItsOwnPlace() throws IOException {
        Set<String> keys = shippedKeys();
        Map<String, JsonObject> forms = shippedForms();
        assertTrue(forms.keySet().containsAll(BOUND.keySet()), "every bound form ships: " + forms.keySet());
        List<String> problems = new ArrayList<>();
        Map<String, String> places = new HashMap<>();
        for (Map.Entry<String, JsonObject> entry : forms.entrySet()) {
            String id = entry.getKey();
            JsonObject form = entry.getValue();
            String place = text(form, "Section", OwnerFormAsset.DEFAULT_SECTION) + "#"
                    + text(form, "Order", String.valueOf(OwnerFormAsset.DEFAULT_ORDER));
            String other = places.put(place, id);
            if (other != null) {
                problems.add(id + " shares its place on the owner menu (" + place + ") with " + other);
            }
            known(problems, keys, id, form.get("Title"));
            known(problems, keys, id, form.get("Description"));
            for (JsonElement section : form.getAsJsonArray("Sections")) {
                JsonObject group = section.getAsJsonObject();
                known(problems, keys, id, group.get("Heading"));
                known(problems, keys, id, group.get("Note"));
                for (JsonElement field : group.getAsJsonArray("Fields")) {
                    field(problems, keys, id, field.getAsJsonObject());
                }
            }
        }
        assertEquals(List.of(), problems);
        BOUND.forEach((id, binding) -> assertEquals(binding, forms.get(id).get("File").getAsString(),
                id + " edits the owner file its store binds"));
    }

    private static void field(List<String> problems, Set<String> keys, String form, JsonObject field) {
        String path = text(field, "Path", null);
        String where = form + " " + path;
        if (!OwnerFormAsset.isPath(path) && !OwnerFileBinding.isReservedPath(path)) {
            // A $ path is its file's one reserved setting, which the boot's form audit holds to its binding.
            problems.add(where + ": not a path a form may write");
        }
        OwnerFormKind kind = OwnerFormKind.of(text(field, "Kind", null));
        if (kind == null) {
            problems.add(where + ": no kind of the list");
        } else if (kind == OwnerFormKind.CHOICE && (!field.has("Choices") || field.getAsJsonArray("Choices").isEmpty())) {
            problems.add(where + ": a choice with no choices");
        }
        if (field.has("Min") && field.has("Max") && field.get("Min").getAsDouble() > field.get("Max").getAsDouble()) {
            problems.add(where + ": its bounds the wrong way round");
        }
        if (!field.has("Label") || !field.has("Hint")) {
            problems.add(where + ": no label or no line of help");
        }
        known(problems, keys, where, field.get("Label"));
        known(problems, keys, where, field.get("Hint"));
        if (field.has("Choices")) {
            for (JsonElement choice : field.getAsJsonArray("Choices")) {
                known(problems, keys, where, choice.getAsJsonObject().get("Label"));
            }
        }
    }

    private static void known(List<String> problems, Set<String> keys, String where, JsonElement key) {
        if (key != null && !key.isJsonNull() && !keys.contains(key.getAsString())) {
            problems.add(where + ": no en-US lang file ships " + key.getAsString());
        }
    }

    private static String text(JsonObject object, String key, String fallback) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? fallback : value.getAsString();
    }

    /** Every module's shipped forms, by file id. */
    private static Map<String, JsonObject> shippedForms() throws IOException {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        for (Path module : modules()) {
            Path dir = module.resolve(FORMS);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> files = Files.list(dir)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                    String name = file.getFileName().toString();
                    out.put(name.substring(0, name.length() - ".json".length()),
                            JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject());
                }
            }
        }
        assertFalse(out.isEmpty(), "found the shipped forms");
        return out;
    }

    /** Every key the modules' en-US lang files ship, each with its file's prefix. */
    private static Set<String> shippedKeys() throws IOException {
        Set<String> out = new HashSet<>();
        for (Path module : modules()) {
            Path dir = module.resolve(LANGS);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> files = Files.list(dir)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".lang")).toList()) {
                    String name = file.getFileName().toString();
                    String prefix = name.substring(0, name.length() - ".lang".length()) + ".";
                    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                        String trimmed = line.strip();
                        int eq = trimmed.indexOf('=');
                        if (!trimmed.isEmpty() && !trimmed.startsWith("#") && eq > 0) {
                            out.add(prefix + trimmed.substring(0, eq).strip());
                        }
                    }
                }
            }
        }
        return out;
    }

    /** The library's modules (each a folder of this project holding a source tree), found by listing. */
    private static List<Path> modules() throws IOException {
        try (Stream<Path> top = Files.list(Path.of("."))) {
            return top.filter(dir -> Files.isDirectory(dir.resolve("src"))).sorted().toList();
        }
    }
}
