package com.ziggfreed.common.objectives.title;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonParser;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.entity.title.ActiveTitles;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.i18n.PlainText;
import com.ziggfreed.common.track.prestige.PrestigeMarks;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;
import com.ziggfreed.common.ui.name.PlayerDisplayNames.Surface;

/**
 * The one composed name, on every surface the game lets a server write one, with the three things that stand beside
 * a name: a mark (after the name), a prestige rank (after the mark) and a title (around both, never above the head).
 * Each alone and all three together, the owner's switches for marks on each surface, and a mark no file defines,
 * which shows nothing anywhere rather than its id. The prestige rank is a stand-in contribution at prestige's own
 * order, since a real one needs a prestiging track; what it adds is zc-track's own business.
 */
class MarkDisplayTest {

    private static final UUID ZIG = UUID.randomUUID();

    private static final Path FILE = Path.of("marks.json");

    @TempDir
    Path dir;

    /** Who holds a prestige rank in this test; the stand-in adds "[III]" for them. */
    private boolean prestiged;

    private final PlayerDisplayNames.Contribution prestige = new PlayerDisplayNames.Contribution() {
        @Override
        @Nullable
        public Message wrap(@Nonnull UUID playerId, @Nonnull Message name) {
            return prestiged ? Msg.cat(name, Msg.raw(" [III]")) : null;
        }

        @Override
        @Nullable
        public String plate(@Nonnull UUID playerId, @Nonnull String name) {
            return prestiged ? name + " [III]" : null;
        }
    };

    @BeforeEach
    void seam() throws Exception {
        TitleConfig.getInstance().mergePackLayer(Map.of("the_bold", TitleAssetTest.title("{}", "The_Bold")));
        MarkConfig.getInstance().mergePackLayer(Map.of(
                "gold", MarkAssetTest.mark("{ \"Look\": { \"Symbol\": \"¤\", \"Colour\": \"#ffd700\" } }", "Gold"),
                "off", MarkAssetTest.mark("{ \"Enabled\": false, \"Look\": { \"Symbol\": \"§\" } }", "Off")));
        LangCatalog.overrideForTests(Map.of(
                "ziggfreedcommon.fmt.cat", "{0}{1}",
                "ziggfreedcommon.mark.name", "{0} {1}",
                "ziggfreedcommon.title.display", "{0}, {1}",
                "testmod.title.the_bold.display", "{0} the Bold"));
        PlayerDisplayNames.fillLiveNames(id -> "Ziggfreed");
        PlayerDisplayNames.contribute(MarkDisplay.OWNER, MarkDisplay.ORDER, MarkDisplay.CONTRIBUTION);
        PlayerDisplayNames.contribute("test:prestige", PrestigeMarks.NAME_ORDER, prestige);
        PlayerDisplayNames.contribute(TitleDisplay.OWNER, TitleDisplay.ORDER, TitleDisplay.contribution());
        TitleOwnerLayers.setDirectory(dir);
    }

    @AfterEach
    void clear() {
        PlayerDisplayNames.contribute(MarkDisplay.OWNER, MarkDisplay.ORDER, null);
        PlayerDisplayNames.contribute("test:prestige", PrestigeMarks.NAME_ORDER, null);
        PlayerDisplayNames.contribute(TitleDisplay.OWNER, TitleDisplay.ORDER, null);
        PlayerDisplayNames.fillLiveNames(null);
        ActiveTitles.clear();
        TitleConfig.getInstance().mergePackLayer(Map.of());
        MarkConfig.getInstance().mergePackLayer(Map.of());
        LangCatalog.overrideForTests(null);
        MarkOwnerLayers.applySwitches(null, FILE);
        TitleOwnerLayers.setDirectory(TitleOwnerLayers.DEFAULT_DIRECTORY);
        TitleOwnerLayers.reload();
    }

    @Test
    void allThreeOnEachSurfaceInTheStatedOrder() throws IOException {
        showAll();
        assertEquals("Ziggfreed ¤ [III] the Bold", menu(), "the mark, then the rank, then the title around them");
        assertEquals("Ziggfreed ¤ [III]", plate(), "a title never shows above the head");
        assertEquals("Ziggfreed [III]", chat(), "chat shows a title or a mark only where its own switch is on");

        marksSay("{ \"$Show\": { \"Chat\": true } }");
        assertEquals("Ziggfreed ¤ [III]", chat());
        titleChatOn();
        assertEquals("Ziggfreed ¤ [III] the Bold", chat());
    }

    @Test
    void eachAlone() {
        ActiveTitles.refreshMarks(ZIG, "gold", Set.of("gold"));
        assertEquals("Ziggfreed ¤", menu());
        assertEquals("Ziggfreed ¤", plate());

        ActiveTitles.refreshMarks(ZIG, null, Set.of("gold"));
        prestiged = true;
        assertEquals("Ziggfreed [III]", menu());
        assertEquals("Ziggfreed [III]", plate());

        prestiged = false;
        ActiveTitles.refresh(ZIG, "Ziggfreed", "the_bold", Set.of("the_bold"));
        assertEquals("Ziggfreed the Bold", menu());
        assertEquals("Ziggfreed", plate(), "a title alone leaves the nameplate as the engine wrote it");
    }

    @Test
    void nothingBesideTheNameIsThePlainNameEverywhere() {
        assertEquals("Ziggfreed", menu());
        assertEquals("Ziggfreed", plate());
        assertEquals("Ziggfreed", chat());
    }

    @Test
    void aMarkNoFileDefinesOrSwitchedOffShowsNothingAndNeverItsId() throws IOException {
        marksSay("{ \"$Show\": { \"Chat\": true } }");
        ActiveTitles.refreshMarks(ZIG, "never_defined", Set.of("never_defined"));
        for (String shown : new String[] {menu(), plate(), chat()}) {
            assertEquals("Ziggfreed", shown);
            assertFalse(shown.toLowerCase(Locale.ROOT).contains("never"), "no raw id beside a name");
        }
        ActiveTitles.refreshMarks(ZIG, "off", Set.of("off"));
        assertEquals("Ziggfreed", menu());
        assertEquals("Ziggfreed", plate());
        assertEquals("off", ActiveTitles.markOf(ZIG), "the choice is kept for when the mark comes back");
    }

    @Test
    void theOwnersSwitchesTakeTheMarkOffOneSurfaceAtATime() {
        showAll();
        marksSay("{ \"$Show\": { \"Menus\": false } }");
        assertEquals("Ziggfreed [III] the Bold", menu());
        assertEquals("Ziggfreed ¤ [III]", plate());

        marksSay("{ \"$Show\": { \"Nameplate\": false } }");
        assertEquals("Ziggfreed ¤ [III] the Bold", menu());
        assertEquals("Ziggfreed [III]", plate());
    }

    private void showAll() {
        prestiged = true;
        ActiveTitles.refreshMarks(ZIG, "gold", Set.of("gold"));
        ActiveTitles.refresh(ZIG, "Ziggfreed", "the_bold", Set.of("the_bold"));
    }

    private static void marksSay(@Nonnull String json) {
        MarkOwnerLayers.applySwitches(JsonParser.parseString(json).getAsJsonObject(), FILE);
    }

    private void titleChatOn() throws IOException {
        Files.writeString(dir.resolve(TitleOwnerLayers.TITLES_FILE), "{ \"$Chat\": true }");
        TitleOwnerLayers.reload();
    }

    @Nonnull
    private static String menu() {
        return PlainText.of(PlayerDisplayNames.displayName(ZIG, "Ziggfreed"));
    }

    @Nonnull
    private static String chat() {
        return PlainText.of(PlayerDisplayNames.displayName(Surface.CHAT, ZIG, "Ziggfreed"));
    }

    @Nonnull
    private static String plate() {
        return PlayerDisplayNames.plateName(ZIG, "Ziggfreed");
    }
}
