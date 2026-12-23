package com.ziggfreed.common.stats.condition;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.ziggfreed.common.i18n.LangCatalog;

/**
 * The lang gate of the act conditions' words: every key a hit's or a heal's words can reach, every knob written both
 * ways and the library's own target conditions among them, is a line {@code ziggfreedcommon.act.lang} ships in
 * en-US, so a grant's line never shows a raw key. The keys are read off the words themselves, never listed here.
 */
class ActWordsLangTest {

    private static final String FILE = "Server/Languages/en-US/ziggfreedcommon.act.lang";

    private static Map<String, String> shipped;

    @BeforeAll
    static void loadTheFile() throws IOException {
        ActScopedConditionTest.registerTheConditions();
        shipped = read();
        Map<String, String> catalogue = new HashMap<>();
        shipped.forEach((key, value) -> catalogue.put(ActWords.PREFIX + key, value));
        LangCatalog.overrideForTests(catalogue);
    }

    @AfterAll
    static void dropTheFile() {
        LangCatalog.overrideForTests(null);
    }

    @Test
    void everyKeyAHitsWordsReachIsShipped() throws IOException {
        Condition[] targets = {
                ActScopedConditionTest.condition("{ \"Id\": \"ZigFoeFamily\", \"Groups\": [ \"Zig_Foe_Undead\", \"Zig_Foe_Other\" ] }"),
                ActScopedConditionTest.condition("{ \"Id\": \"ZigEffectFamily\", \"Family\": \"Burning\" }"),
                ActScopedConditionTest.condition("{ \"Id\": \"ZigEffectFamily\", \"Family\": \"Unshipped\", \"Inverse\": true }")};
        for (boolean value : new boolean[] {true, false}) {
            String flag = Boolean.toString(value);
            Condition hit = ActScopedConditionTest.condition("{ \"Id\": \"ZigOnHit\", \"Types\": [ \"Fire\", \"Other\" ],"
                    + " \"Hit\": { \"FirstHit\": " + flag + ", \"NotTargeted\": " + flag + ", \"MinDistance\": 2.5,"
                    + " \"MaxDistance\": 9, \"MinHeightAbove\": 3, \"Classes\": [ \"Light\", \"Charged\", \"Signature\" ],"
                    + " \"Projectile\": " + flag + ", \"OverTime\": " + flag + ", \"Headshot\": " + flag + ","
                    + " \"WeakSpot\": " + flag + ", \"LaterTarget\": " + flag + ", \"Basic\": " + flag + ","
                    + " \"Crit\": " + flag + " },"
                    + " \"Inverse\": " + flag + " }");
            assertShipped(((ActCondition) hit).words());
        }
        assertShipped(ZigOnHitCondition.of(targets, null, null, null).words());
        assertShipped(ZigOnHitCondition.of(null, null, null, null).words());
    }

    @Test
    void everyKeyAHealsWordsReach_isShipped() {
        Condition[] targets = {new ZigFoeFamilyCondition()};
        for (Boolean onSelf : new Boolean[] {null, true, false}) {
            assertShipped(ZigOnHealCondition.of(onSelf, null, null).words());
            assertShipped(ZigOnHealCondition.of(onSelf, targets, null).words());
        }
    }

    @Test
    void anUnshippedTargetKindReadsThePlainLine_andAKindsOwnKeyWins() {
        Set<String> keys = keysOf(ActWords.targetWord(new ZigFoeFamilyCondition()));
        assertFalse(keys.isEmpty());
        assertTrue(shipped.containsKey("target.isplayer"), "the engine's IsPlayer, named by its id's key");
    }

    /** Every {@code ziggfreedcommon.act.} key {@code words} reaches is a line of the file. */
    private static void assertShipped(@Nonnull Message words) {
        assertNotNull(words);
        for (String key : keysOf(words)) {
            if (key.startsWith(ActWords.PREFIX)) {
                String line = key.substring(ActWords.PREFIX.length());
                assertTrue(shipped.containsKey(line), "the words reach '" + key + "', which " + FILE + " lacks");
            }
        }
    }

    @Nonnull
    private static Set<String> keysOf(@Nonnull Message words) {
        Set<String> out = new TreeSet<>();
        collect(words.getFormattedMessage(), out);
        return out;
    }

    private static void collect(FormattedMessage message, @Nonnull Set<String> out) {
        if (message == null) {
            return;
        }
        if (message.messageId != null) {
            out.add(message.messageId);
        }
        if (message.messageParams != null) {
            for (FormattedMessage nested : message.messageParams.values()) {
                collect(nested, out);
            }
        }
    }

    @Nonnull
    private static Map<String, String> read() throws IOException {
        Map<String, String> out = new HashMap<>();
        try (InputStream in = ActWordsLangTest.class.getClassLoader().getResourceAsStream(FILE)) {
            assertNotNull(in, FILE + " ships with the module");
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                int eq = line.indexOf('=');
                if (eq > 0 && !line.startsWith("#")) {
                    out.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
        }
        return out;
    }
}
