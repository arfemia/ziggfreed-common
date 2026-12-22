package com.ziggfreed.common.proc;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;

import com.ziggfreed.common.progress.runtime.Moment;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The seam a proc's {@code RerollBonus} rolls through: the library's bonus rows live in zc-objectives, which sits above
 * this module, so the module that rolls them fills this at setup ({@code BonusRowBootstrap}) with its own pass over a
 * moment's rows. Until it is filled (a test, a server where that part never set up) a reroll does nothing, and says so
 * once. World thread, inside the moment's own dispatch.
 */
@Internal
public final class BonusRerolls {

    /** What rolls a moment's bonus rows again. */
    @FunctionalInterface
    public interface Roller {

        /**
         * Roll the bonus rows that answer {@code moment} (a block broken, a harvest) {@code times} more times, each
         * through its own {@code Requires} and chance; only rows of {@code groups} when it names any (any case).
         */
        void rollAgain(@Nonnull Moment moment, @Nonnull List<String> groups, int times);
    }

    private static final AtomicBoolean UNFILLED_WARNED = new AtomicBoolean();

    private static final Roller UNFILLED = (moment, groups, times) -> {
        if (UNFILLED_WARNED.compareAndSet(false, true)) {
            SafeLog.warn("[proc] a RerollBonus ran, but no bonus rows are set up to roll again on this server");
        }
    };

    private static volatile Roller roller = UNFILLED;

    private BonusRerolls() {
    }

    /** Fill the seam; the module that owns the bonus rows calls it once at setup. */
    public static void register(@Nonnull Roller filled) {
        roller = Objects.requireNonNull(filled, "roller");
    }

    /** Roll {@code moment}'s bonus rows {@code times} more times (of {@code groups} only, when it names any). */
    static void rollAgain(@Nonnull Moment moment, @Nonnull List<String> groups, int times) {
        if (times <= 0) {
            return;
        }
        try {
            roller.rollAgain(moment, groups, times);
        } catch (Throwable t) {
            Procs.failed("rolling a moment's bonus rows again", t);
        }
    }
}
