package com.ziggfreed.common.instance.leaderboard.statboard;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.owner.OwnerLeafChecks;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;

/**
 * The Record Periods owner form's binding ({@code Server/ZiggfreedCommon/OwnerForms/Record_Periods.json}, an Entries form
 * over {@code mods/ziggfreedcommon/stats.json}, a row per period: the Records board's tabs). A period whose
 * zone or dates the codec cannot read loses its tab, so the three typed words are read before anything is written, the
 * way the period itself reads them: a zone id ({@code UTC}, {@code America/New_York}) and a date and time such as
 * {@code 2026-10-12T00:00}. A blank word is a Reset. A change reads back through {@link StatPeriodOwnerLayers#reload}.
 */
@Internal
public final class StatPeriodForm {

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + StatPeriodOwnerLayers.FILE;

    private StatPeriodForm() {
    }

    /** The binding of {@code stats.json}'s periods, edited one period at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OwnerLifts.keyedStore(BINDING, () -> StatPeriodOwnerLayers.directory().resolve(StatPeriodOwnerLayers.FILE),
                StatPeriodConfig.getInstance(), StatPeriodAsset.CODEC, StatPeriodOwnerLayers::reload,
                List.of(OwnerLeafChecks.checked("Zone", StatPeriodForm::isZone,
                                "is not a time zone such as UTC or America/New_York"),
                        OwnerLeafChecks.checked("From", StatPeriodForm::isDateTime,
                                "is not a date and time like 2026-10-12T00:00"),
                        OwnerLeafChecks.checked("To", StatPeriodForm::isDateTime,
                                "is not a date and time like 2026-10-19T00:00")));
    }

    static boolean isZone(@Nonnull String word) {
        try {
            ZoneId.of(word);
            return true;
        } catch (DateTimeException bad) {
            return false;
        }
    }

    static boolean isDateTime(@Nonnull String word) {
        try {
            LocalDateTime.parse(word);
            return true;
        } catch (DateTimeException bad) {
            return false;
        }
    }
}
