package com.ziggfreed.common.commerce.fold;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziggfreed.common.owner.OwnerLift;

/**
 * An owner form reads what a reward list pays into wallets as one whole amount per wallet, and a write sets that
 * wallet's row and keeps every other row as it reads: a row added where none paid the wallet, taken out at 0, and the
 * owner's list taken out once it reads as the packs' again.
 */
class CurrencyRewardLiftsTest {

    private static final JsonArray ROWS = JsonParser.parseString("["
            + "{ \"Kind\": \"Currency\", \"Params\": { \"Currency\": \"Your_Coin\", \"Amount\": \"3\" } },"
            + "{ \"Kind\": \"Item\", \"Params\": { \"Item\": \"Ore_Iron\", \"Count\": \"2\" } } ]").getAsJsonArray();

    @Test
    void theWalletRowsReadAsOneAmountPerWallet() {
        JsonObject entry = JsonParser.parseString("{ \"Prestige\": { \"Rewards\": " + ROWS + " } }").getAsJsonObject();
        OwnerLift lift = CurrencyRewardLifts.at("Prestige.Rewards", "Prestige.RewardCurrencies");
        lift.lift(entry);
        assertEquals(3, entry.getAsJsonObject("Prestige").getAsJsonObject("RewardCurrencies").get("YourCoin").getAsInt(),
                "a wallet's amount at its id spelled without underscores");
        assertTrue(lift.owns("Prestige.RewardCurrencies.YourCoin"));
        assertFalse(lift.owns("Prestige.RewardCurrencies"), "the map itself is no setting");
        assertFalse(lift.owns("Prestige.Rewards"));
        assertEquals("Your_Coin", CurrencyRewardLifts.walletOf(ROWS.get(0)));
        assertNull(CurrencyRewardLifts.walletOf(ROWS.get(1)), "an item row pays no wallet");
    }

    @Test
    void aWriteSetsTheWalletsRowAndKeepsEveryOtherRow() {
        List<Object> five = CurrencyRewardLifts.written(ROWS, "Your_Coin", 5, null);
        assertEquals(2, five.size());
        assertEquals("5", params(five.get(0)).get("Amount"), "the wallet's row pays the new amount");
        assertEquals("Ore_Iron", params(five.get(1)).get("Item"), "the item row stays as it reads");

        List<Object> added = CurrencyRewardLifts.written(ROWS, "Other_Coin", 2, null);
        assertEquals(3, added.size(), "a wallet no row paid gets a row of its own");
        assertEquals("Other_Coin", params(added.get(2)).get("Currency"));

        List<Object> none = CurrencyRewardLifts.written(ROWS, "your_coin", 0, null);
        assertEquals(1, none.size(), "0 takes the wallet's row out, whatever the case of its id");
    }

    @Test
    void aRowPutBackIsThePacksRowWithEveryLeafItWrites() {
        JsonArray packs = JsonParser.parseString("[ { \"Kind\": \"Currency\", \"Params\": { \"Currency\": "
                + "\"Your_Coin\", \"Amount\": \"3\" }, \"Requires\": { \"Permission\": \"yours.coin\" } } ]")
                .getAsJsonArray();
        List<Object> back = CurrencyRewardLifts.written(new JsonArray(), "Your_Coin", 3, packs.get(0));
        assertTrue(CurrencyRewardLifts.sameRows(back, packs),
                "a Reset where the owner took the row out puts the packs' row back whole, its Requires kept");
    }

    @Test
    void aListThatReadsAsThePacksIsTakenOut() {
        assertTrue(CurrencyRewardLifts.sameRows(CurrencyRewardLifts.written(ROWS, "Your_Coin", 3, null), ROWS),
                "the amount written back as the packs pay it reads the same, \"3\" and 3 alike");
        assertFalse(CurrencyRewardLifts.sameRows(CurrencyRewardLifts.written(ROWS, "Your_Coin", 4, null), ROWS));
        assertTrue(CurrencyRewardLifts.sameRows(List.of(), new JsonArray()), "nothing over nothing");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> params(Object row) {
        return (Map<String, Object>) ((Map<String, Object>) row).get("Params");
    }
}
