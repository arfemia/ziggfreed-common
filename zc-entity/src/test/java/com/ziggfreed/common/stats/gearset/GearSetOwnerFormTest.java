package com.ziggfreed.common.stats.gearset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziggfreed.common.owner.OwnerLift;

/** {@link GearSetOwnerForm}: a tier's amounts read as words, and a changed one writes the whole list back. */
class GearSetOwnerFormTest {

    private static JsonObject set() {
        return JsonParser.parseString("""
                {"Bonuses":[
                  {"Pieces":2,"StatModifiers":{"DamageBonus":[{"Amount":5.0,"CalculationType":"Additive"}]}},
                  {"Armor":4,"While":[{"Id":"X"}],"HoldSeconds":1.5,
                   "StatModifiers":{"Armor":[{"Amount":0.10000000149011612},{"Amount":2.0}]}}]}
                """).getAsJsonObject();
    }

    @Test
    void readsEachAmountAndHoldTimeAsAWord() {
        JsonObject entry = set();
        GearSetOwnerForm.tiers().lift(entry);
        List<String> words = entry.getAsJsonArray(GearSetOwnerForm.TIERS).asList().stream()
                .map(e -> e.getAsString()).toList();
        assertEquals(List.of("1 Pieces 2:DamageBonus=5", "2 Armor 4:Armor=0.1", "2 Armor 4:Armor#2=2",
                "2 Armor 4:HoldSeconds=1.5"), words);
    }

    @Test
    void aChangedAmountKeepsTheTiersOtherLeaves() {
        OwnerLift lift = GearSetOwnerForm.tiers();
        JsonObject below = set();
        Map<String, Object> out = lift.lower(GearSetOwnerForm.TIERS,
                List.of("1 Pieces 2:DamageBonus=9", "2 Armor 4:Armor=0.1", "2 Armor 4:Armor#2=2"),
                new OwnerLift.Entry(new JsonObject(), below, below));
        List<?> tiers = (List<?>) out.get("Bonuses");
        Map<?, ?> first = (Map<?, ?>) tiers.get(0);
        Map<?, ?> mods = (Map<?, ?>) first.get("StatModifiers");
        Map<?, ?> row = (Map<?, ?>) ((List<?>) mods.get("DamageBonus")).get(0);
        assertEquals(9.0, ((Number) row.get("Amount")).doubleValue());
        assertEquals("Additive", row.get("CalculationType"));
        assertEquals(2, ((Number) first.get("Pieces")).intValue());
        assertTrue(((Map<?, ?>) tiers.get(1)).containsKey("While"), "the other tier keeps its conditions");
        JsonArray untouched = below.getAsJsonArray("Bonuses");
        assertEquals(5.0, untouched.get(0).getAsJsonObject().getAsJsonObject("StatModifiers")
                .getAsJsonArray("DamageBonus").get(0).getAsJsonObject().get("Amount").getAsDouble());
    }
}
