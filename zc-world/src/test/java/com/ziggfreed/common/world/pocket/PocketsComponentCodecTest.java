package com.ziggfreed.common.world.pocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.ziggfreed.common.testing.EngineAssetStores;

/**
 * {@link PocketsComponent}: what a player keeps in a pocket survives the save the engine puts it through, whole and in
 * its own slot; a pocket only ever grows, keeping every stack where it was; a copy for a save never shares a container
 * with the live record; and the filters an open sets (whole up to the size, take-only past it or for a player who
 * cannot use the pocket) refuse only adds, so taking out is never refused.
 *
 * <p>Tagged {@code engine-items}: a real {@link ItemStack} can only be built under the engine's own log manager, which
 * only the {@code engineItemTest} task starts its JVM with. The item store is swapped for an empty one, so every id here
 * is one the server does not have, exactly as for a stack whose mod was removed.
 */
@Tag("engine-items")
class PocketsComponentCodecTest {

    private static final String POCKET = "Test_Pocket";

    @Test
    void everyStackComesBackWholeInItsOwnSlot_andAnEmptyPocketIsNotWritten() {
        try (EngineAssetStores.Swap items = EngineAssetStores.emptyItems()) {
            ItemStack marked = new ItemStack("Test_Item_Alpha", 3, new BsonDocument("Test_Mark", new BsonString("kept")));
            ItemStack plain = new ItemStack("Test_Item_Beta", 1, null);
            PocketsComponent record = new PocketsComponent();
            SimpleItemContainer pocket = record.sized(POCKET, 4);
            pocket.setItemStackForSlot((short) 0, marked, false);
            pocket.setItemStackForSlot((short) 3, plain, false);
            record.sized("Test_Empty", 2);

            BsonDocument saved = PocketsComponent.CODEC.encode(record, new ExtraInfo());
            assertEquals(new BsonInt32(PocketsComponent.VERSION), saved.get("Version"));
            assertEquals(Set.of("test_pocket"), saved.getDocument("Pockets").keySet(),
                    "a pocket holding nothing is not written, and ids are kept in one case");

            PocketsComponent restored = PocketsComponent.CODEC.decode(saved, new ExtraInfo());
            SimpleItemContainer back = restored.get("TEST_POCKET");
            assertNotNull(back, "a pocket reads back under its id in any case");
            assertEquals(4, back.getCapacity());
            assertEquals(marked, back.getItemStack((short) 0), "a stack comes back whole, its count included");
            assertEquals("kept", back.getItemStack((short) 0).getFromMetadataOrNull("Test_Mark", Codec.STRING));
            assertNull(back.getItemStack((short) 1));
            assertEquals(plain, back.getItemStack((short) 3), "a stack keeps its slot");
            assertEquals(Set.of("test_pocket"), restored.heldIds());
            assertEquals(2, restored.stacks(POCKET));
        }
    }

    @Test
    void aPocketOnlyGrows_andEveryStackKeepsItsSlot() {
        try (EngineAssetStores.Swap items = EngineAssetStores.emptyItems()) {
            ItemStack stack = new ItemStack("Test_Item_Alpha", 2, null);
            PocketsComponent record = new PocketsComponent();
            SimpleItemContainer small = record.sized(POCKET, 3);
            small.setItemStackForSlot((short) 2, stack, false);

            SimpleItemContainer grown = record.sized(POCKET, 6);
            assertEquals(6, grown.getCapacity());
            assertEquals(stack, grown.getItemStack((short) 2), "the stack moved with its slot");
            assertTrue(small.isEmpty(), "the old container is let go empty, so it can hand nothing out again");
            assertSame(grown, record.get(POCKET));

            SimpleItemContainer kept = record.sized(POCKET, 2);
            assertSame(grown, kept, "a smaller size never shrinks the container");
            assertEquals(6, kept.getCapacity());
            assertEquals(stack, kept.getItemStack((short) 2));
        }
    }

    @Test
    void aCopyForASaveSharesNoContainerWithTheLiveRecord() {
        try (EngineAssetStores.Swap items = EngineAssetStores.emptyItems()) {
            ItemStack stack = new ItemStack("Test_Item_Alpha", 1, null);
            PocketsComponent record = new PocketsComponent();
            record.sized(POCKET, 2).setItemStackForSlot((short) 0, stack, false);

            PocketsComponent copy = record.clone();
            record.get(POCKET).removeAllItemStacks();
            assertEquals(stack, copy.get(POCKET).getItemStack((short) 0), "the copy holds what was there when made");
            assertTrue(copy.get(POCKET) instanceof PocketContainer);
        }
    }

    @Test
    void anOpensFiltersRefuseOnlyAdds_andSayWhenTheyDo() {
        try (EngineAssetStores.Swap items = EngineAssetStores.emptyItems()) {
            ItemStack stack = new ItemStack("Test_Item_Alpha", 1, null);
            PocketsComponent record = new PocketsComponent();
            PocketContainer pocket = record.sized(POCKET, 5);
            AtomicInteger refusals = new AtomicInteger();
            pocket.onRefused = refusals::incrementAndGet;

            Pockets.applyFilters(pocket, 3);
            assertFalse(pocket.cantAddToSlot((short) 0, stack, null), "a slot inside the size takes");
            assertFalse(pocket.cantAddToSlot((short) 2, stack, null));
            assertTrue(pocket.cantAddToSlot((short) 3, stack, null), "a slot past a smaller size only gives");
            assertEquals(1, refusals.get(), "a refused add asks for the client to be sent the truth again");
            pocket.setItemStackForSlot((short) 3, stack, false);
            assertTrue(pocket.removeItemStackFromSlot((short) 3).succeeded(),
                    "what a slot past the size holds can be taken out");

            Pockets.applyFilters(pocket, 0);
            assertTrue(pocket.cantAddToSlot((short) 0, stack, null), "a player who cannot use it puts nothing in");
            pocket.setItemStackForSlot((short) 0, stack, false);
            assertTrue(pocket.removeItemStackFromSlot((short) 0).succeeded(), "but takes everything out");

            Pockets.applyFilters(pocket, 5);
            assertFalse(pocket.cantAddToSlot((short) 4, stack, null), "a later open as its user takes again");
        }
    }
}
