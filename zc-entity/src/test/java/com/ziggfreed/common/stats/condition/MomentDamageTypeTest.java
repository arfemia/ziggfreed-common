package com.ziggfreed.common.stats.condition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.ziggfreed.common.factor.DerivedFactorAsset;
import com.ziggfreed.common.factor.DerivedFactorValidator;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorTraits;
import com.ziggfreed.common.factor.Volatility;
import com.ziggfreed.common.testing.EngineAssetStores;

/** The shipped Factors file is what keeps a kill's answer out of the next kill, and gets a misplaced one reported. */
class MomentDamageTypeTest {

    private static final String FILE = "/Server/ZiggfreedCommon/Factors/Moment_Damage_Type.json";

    @Test
    void itsShippedFileSaysItIsAReadingOfAKillsMoment() throws IOException {
        String json;
        try (var in = MomentDamageTypeTest.class.getResourceAsStream(FILE)) {
            assertNotNull(in, "missing " + FILE);
            json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<String, DerivedFactorAsset> files = Map.of("Moment_Damage_Type", DerivedFactorAsset.CODEC.decodeJsonAsset(
                RawJsonReader.fromJsonString(json), new AssetExtraInfo<>(
                        new AssetExtraInfo.Data(DerivedFactorAsset.class, "Moment_Damage_Type", null))));

        FactorTraits traits = FactorTraits.of(MomentDamageType.FACTOR, files);
        assertEquals(Volatility.MOMENT, traits.volatility());
        assertNotNull(traits.readsMoment(), "it says which part of the moment it needs");
        assertTrue(traits.readsMoment().kill());
        assertTrue(DerivedFactorValidator.validateAssets(files, null).isEmpty());
    }

    @Test
    void aMomentWithNoKillReadsZeroAndABlankParamIsUnanswerable() {
        assertEquals(0.0, MomentDamageType.resolve(FactorContext.builder().param("Fire").build()));
        assertNull(MomentDamageType.resolve(FactorContext.builder().build()));
    }

    /** The engine's cause store is swapped, so this runs under the engine's own log manager. */
    @Test
    @Tag("engine-items")
    void aFireKillReadsOneForFireAndForTheCauseItInheritsAndZeroForAnother() throws IOException {
        DamageCause[] causes = {cause("Elemental", "{}"), cause("Fire", "{ \"Inherits\": \"Elemental\" }"),
                cause("Ice", "{ \"Inherits\": \"Elemental\" }")};
        try (EngineAssetStores.Swap swap = EngineAssetStores.damageCauseCatalog(causes)) {
            Damage burned = new Damage(new Damage.EnvironmentSource("test"), 1, 5.0f);

            assertEquals(1.0, MomentDamageType.reads(burned, "Fire"));
            assertEquals(1.0, MomentDamageType.reads(burned, "fire"), "any case");
            assertEquals(1.0, MomentDamageType.reads(burned, "Elemental"), "the cause Fire inherits from");
            assertEquals(0.0, MomentDamageType.reads(burned, "Ice"), "a sibling type");

            Damage elemental = new Damage(new Damage.EnvironmentSource("test"), 0, 5.0f);
            assertEquals(0.0, MomentDamageType.reads(elemental, "Fire"), "a parent's hit is no hit of its child");
        }
    }

    private static DamageCause cause(String id, String json) throws IOException {
        return DamageCause.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString(json),
                new AssetExtraInfo<>(new AssetExtraInfo.Data(DamageCause.class, id, null)));
    }
}
