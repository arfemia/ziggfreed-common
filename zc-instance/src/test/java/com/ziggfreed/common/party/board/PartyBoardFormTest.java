package com.ziggfreed.common.party.board;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The Party Board form's lift: the announce command lines are one text (so a comma inside a line is never a split) and
 * are written back as the file's list. Pure.
 */
class PartyBoardFormTest {

    @Test
    void theListReadsAsOneTextAndAWriteOfTheTextIsTheList() {
        JsonObject root = JsonParser.parseString(
                "{ \"Default\": { \"Announce\": { \"Commands\": [\"say hi, {player}\", \"give {player} Item\"] } } }")
                .getAsJsonObject();

        String text = PartyBoardForm.view(root).getAsJsonObject("Default").getAsJsonObject("Announce")
                .get("CommandLines").getAsString();
        assertEquals("say hi, {player} | give {player} Item", text);

        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put("Default." + PartyBoardForm.LINES, text);
        leaves.put("Default.Notices.Minutes", 45);
        Map<String, Object> written = PartyBoardForm.written(leaves);
        assertEquals(List.of("say hi, {player}", "give {player} Item"), written.get("Default.Announce.Commands"));
        assertEquals(45, written.get("Default.Notices.Minutes"));
        assertEquals(2, written.size(), "the lifted path itself is never written");
    }

    @Test
    void anEmptyTextOrAResetTakesTheOwnersListOut() {
        Map<String, Object> reset = new LinkedHashMap<>();
        reset.put("Default." + PartyBoardForm.LINES, null);
        Map<String, Object> blank = new LinkedHashMap<>();
        blank.put("Default." + PartyBoardForm.LINES, " | ");
        assertNull(PartyBoardForm.written(reset).get("Default.Announce.Commands"));
        assertEquals(true, PartyBoardForm.written(reset).containsKey("Default.Announce.Commands"));
        assertNull(PartyBoardForm.written(blank).get("Default.Announce.Commands"));
        assertEquals(true, PartyBoardForm.written(blank).containsKey("Default.Announce.Commands"));
    }
}
