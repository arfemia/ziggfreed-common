package com.ziggfreed.common.ui.name;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.i18n.PlainText;

/**
 * The one way a menu names a player: the plain-name ladder (live, stored, the start of the id), the
 * decorator a higher module fills, and the guard that keeps a failing decorator from costing a row
 * its name.
 */
class PlayerDisplayNamesTest {

    private static final UUID ZIG = UUID.fromString("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0");

    private final Map<UUID, String> online = new HashMap<>();

    @BeforeEach
    void setUp() {
        PlayerDisplayNames.fillLiveNames(online::get);
    }

    @AfterEach
    void tearDown() {
        PlayerDisplayNames.fillLiveNames(null);
        PlayerDisplayNames.fillDecorator(null);
    }

    @Test
    void aLiveUsernameWinsOverTheStoredOne() {
        online.put(ZIG, "Ziggfreed");
        assertEquals("Ziggfreed", PlayerDisplayNames.plainName(ZIG, "OldName"), "a rename shows at once");
    }

    @Test
    void anOfflinePlayerReadsTheStoredNameElseTheStartOfTheirId() {
        assertEquals("OldName", PlayerDisplayNames.plainName(ZIG, "OldName"));
        assertEquals("0f1e2d3c", PlayerDisplayNames.plainName(ZIG, "  "));
        assertEquals("0f1e2d3c", PlayerDisplayNames.plainName(ZIG, null));
    }

    @Test
    void withNothingFilledANameIsItsPlainText() {
        online.put(ZIG, "Ziggfreed");

        Message name = PlayerDisplayNames.displayName(ZIG, null);

        assertEquals("Ziggfreed", name.getRawText());
        assertNull(name.getMessageId());
    }

    @Test
    void aFilledDecoratorIsAskedWithThePlainNameAndItsAnswerShows() {
        online.put(ZIG, "Ziggfreed");
        List<String> asked = new ArrayList<>();
        PlayerDisplayNames.fillDecorator((id, plain) -> {
            asked.add(id + "=" + plain);
            return Message.translation("test.title.display");
        });

        assertEquals("test.title.display", PlayerDisplayNames.displayName(ZIG, "OldName").getMessageId());
        assertEquals(List.of(ZIG + "=Ziggfreed"), asked);
    }

    @Test
    void aDecoratorWithNoAnswerLeavesThePlainName() {
        PlayerDisplayNames.fillDecorator((id, plain) -> null);
        assertEquals("OldName", PlayerDisplayNames.displayName(ZIG, "OldName").getRawText());
    }

    @Test
    void aThrowingDecoratorNeverCostsTheRowItsName() {
        PlayerDisplayNames.fillDecorator((id, plain) -> {
            throw new IllegalStateException("boom");
        });

        assertEquals("OldName", PlayerDisplayNames.displayName(ZIG, "OldName").getRawText());
        assertEquals("OldName", PlayerDisplayNames.displayName(ZIG, "OldName").getRawText(), "and again");
    }

    @Test
    void contributionsWrapLowestOrderFirstAndOneThatThrowsIsSkippedAlone() {
        online.put(ZIG, "Ziggfreed");
        LangCatalog.overrideForTests(Map.of("test.outer", "[{0}]", "test.inner", "{0} the Bold"));
        try {
            PlayerDisplayNames.contribute("test:outer", 10, (id, name) -> Msg.key("test.outer", name));
            PlayerDisplayNames.contribute("test:broken", 5, (id, name) -> {
                throw new IllegalStateException("boom");
            });
            PlayerDisplayNames.contribute("test:inner", -10, (id, name) -> Msg.raw("replaced"));
            PlayerDisplayNames.contribute("test:inner", -10, (id, name) -> Msg.key("test.inner", name));

            assertEquals("[Ziggfreed the Bold]", PlainText.of(PlayerDisplayNames.displayName(ZIG, null)),
                    "the lower order wraps first, the same owner's second call replaces its first, and the"
                            + " throwing one costs only its own wrap");
        } finally {
            PlayerDisplayNames.contribute("test:outer", 10, null);
            PlayerDisplayNames.contribute("test:broken", 5, null);
            PlayerDisplayNames.contribute("test:inner", -10, null);
            LangCatalog.overrideForTests(null);
        }
    }

    @Test
    void eachSurfaceAsksEveryContributionAndTheNameplateTakesPlainTextOnly() {
        online.put(ZIG, "Ziggfreed");
        LangCatalog.overrideForTests(Map.of("test.outer", "[{0}]", "ziggfreedcommon.fmt.cat", "{0}{1}"));
        PlayerDisplayNames.Contribution chatShy = new PlayerDisplayNames.Contribution() {
            @Override
            public Message wrap(UUID playerId, Message name) {
                return Msg.key("test.outer", name);
            }

            @Override
            public Message wrap(PlayerDisplayNames.Surface surface, UUID playerId, Message name) {
                return surface == PlayerDisplayNames.Surface.CHAT ? null : wrap(playerId, name);
            }

            @Override
            public String plate(UUID playerId, String name) {
                return name + " *";
            }
        };
        try {
            PlayerDisplayNames.contribute("test:shy", 10, chatShy);
            PlayerDisplayNames.contribute("test:menu", 20, (id, name) -> Msg.cat(name, Msg.raw("!")));
            PlayerDisplayNames.contribute("test:broken", 5, new PlayerDisplayNames.Contribution() {
                @Override
                public Message wrap(UUID playerId, Message name) {
                    return null;
                }

                @Override
                public String plate(UUID playerId, String name) {
                    throw new IllegalStateException("boom");
                }
            });

            assertEquals("[Ziggfreed]!", PlainText.of(PlayerDisplayNames.displayName(ZIG, null)));
            assertEquals("Ziggfreed!", PlainText.of(PlayerDisplayNames.displayName(PlayerDisplayNames.Surface.CHAT,
                    ZIG, null)), "a contribution may stay out of chat; one that writes no surface wraps both");
            assertEquals("Ziggfreed *", PlayerDisplayNames.plateName(ZIG, "Ziggfreed"),
                    "only a contribution that writes plate text adds to the nameplate, and a throwing one costs only"
                            + " itself");
        } finally {
            PlayerDisplayNames.contribute("test:shy", 10, null);
            PlayerDisplayNames.contribute("test:menu", 20, null);
            PlayerDisplayNames.contribute("test:broken", 5, null);
            LangCatalog.overrideForTests(null);
        }
        assertEquals("Ziggfreed", PlayerDisplayNames.plateName(ZIG, "Ziggfreed"), "nothing contributed: as written");
    }

    @Test
    void aThrowingLiveLookupFallsBackToTheStoredName() {
        PlayerDisplayNames.fillLiveNames(id -> {
            throw new IllegalStateException("no universe here");
        });
        assertEquals("OldName", PlayerDisplayNames.plainName(ZIG, "OldName"));
    }
}
