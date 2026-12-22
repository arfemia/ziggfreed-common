package com.ziggfreed.common.loot.stamp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.factor.FactorNames;

/**
 * A stamped stat nobody ships a tooltip row for (the game's own Health has its row in the client alone) reads by its
 * name, as every other surface reads it; one nobody named reads as its id, so a misspelt one shows.
 */
class DefaultStatNamesTest {

    @Test
    void aNamedStatReadsItsNameAndAnUnnamedOneItsId() {
        FactorNames.registerParamNamer("hytale:stat",
                param -> "Fixture_Named".equals(param) ? Message.raw("Fixture Name") : null);

        assertEquals("ziggfreedcommon.stamp.stat.row",
                DefaultStatNames.name("Fixture_Named", 3).getFormattedMessage().messageId);
        assertEquals("Fixture_Unnamed +3", DefaultStatNames.name("Fixture_Unnamed", 3).getRawText());
    }
}
