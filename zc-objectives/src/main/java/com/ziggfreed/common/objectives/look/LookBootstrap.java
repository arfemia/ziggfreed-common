package com.ziggfreed.common.objectives.look;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.objectives.look.command.ZigLookCommand;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.ui.form.OwnerFormAudits;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Wires the look surface at plugin {@code setup()}, right after the entity module registers the record: the
 * {@code Look} reward kind, its chip reading and the {@code /ziglook} family, the owner file and the Looks screen's
 * audit count, and the {@code ziggfreedcommon:look_worn} factor ({@link LookFactors}) a look's held effect is gated on.
 * The login pass that hands over the looks earned content owes rides the title's ({@code TitleBackfill}). Registration
 * only: {@code RootRegistrationOnlyTest} scans every {@code *Bootstrap}.
 */
@Internal
public final class LookBootstrap {

    private LookBootstrap() {
    }

    /** Register the kind and its chip, the command family, the owner file and its audit, and the factor. */
    public static void registerLooks(@Nonnull PluginBase plugin) {
        try {
            LookRewardKind.registerInto(RewardKinds.shared());
            RewardChips.contribute(LookChipReading.source());
            plugin.getCommandRegistry().registerCommand(new ZigLookCommand());
        } catch (Throwable t) {
            SafeLog.warn("[look] could not wire the Look reward kind and the /ziglook family;"
                    + " a look reward reads as an unregistered kind this boot", t);
        }
        try {
            OwnerFileBindings.register(LookOwnerLayers.binding());
            OwnerFormAudits.register(LookValidator.FORM_AUDIT, LookValidator::auditForcingBuild);
        } catch (Throwable t) {
            SafeLog.warn("[look] could not wire the Looks screen; the owner menu shows no looks this boot", t);
        }
        try {
            LookFactors.contribute();
        } catch (Throwable t) {
            SafeLog.warn("[look] could not contribute the look_worn factor; no look shows this boot", t);
        }
    }
}
