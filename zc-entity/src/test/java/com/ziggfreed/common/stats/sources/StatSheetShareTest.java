package com.ziggfreed.common.stats.sources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Instant;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.Act;
import com.ziggfreed.common.stats.condition.ActCondition;
import com.ziggfreed.common.stats.condition.ActShare;

/**
 * A mod's own act condition that throws when a stat sheet asks its share costs that share alone: every read of a grant
 * goes through the one guarded helper, so neither the grant's row nor the rest of the sheet goes with it.
 */
class StatSheetShareTest {

    @Test
    void aConditionThatThrowsNamesNoShare() {
        Condition throwing = new Sharing(null);
        Condition naming = new Sharing(ActShare.of("Foe_Undead", 50.0));

        assertNull(StatSheet.shareOf(List.of(throwing)), "it is read as naming none");
        assertEquals("Foe_Undead", StatSheet.shareOf(List.of(throwing, naming)).id(), "the next condition is still asked");
    }

    /** An act condition paying under {@code share}, or throwing when asked with none. */
    private static final class Sharing extends Condition implements ActCondition {
        @Nullable
        private final ActShare share;

        Sharing(@Nullable ActShare share) {
            super(false);
            this.share = share;
        }

        @Nonnull
        @Override
        public ActShare share() {
            if (share == null) {
                throw new IllegalStateException("a mod's own condition");
            }
            return share;
        }

        @Override
        public boolean eval0(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
                @Nonnull Instant now) {
            return false;
        }

        @Nonnull
        @Override
        public String actKind() {
            return HIT;
        }

        @Override
        public boolean holdsOnAct(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> holder,
                @Nonnull Act act, @Nonnull Instant now) {
            return false;
        }

        @Nonnull
        @Override
        public Message words() {
            return Message.raw("");
        }
    }
}
