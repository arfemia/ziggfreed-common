package com.ziggfreed.common.objectives.settings;

import java.util.List;

import com.ziggfreed.common.achievement.asset.AchievementOwnerLayer;
import com.ziggfreed.common.objectives.bonus.BonusFindSettings;
import com.ziggfreed.common.objectives.hud.TrackerSettings;
import com.ziggfreed.common.objectives.runtime.ProgressionDefaults;
import com.ziggfreed.common.objectives.title.TitleOwnerForm;
import com.ziggfreed.common.objectives.title.TitleSettings;
import com.ziggfreed.common.quest.asset.QuestOwnerEntries;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.progress.asset.GeneratorRowAsset;
import com.ziggfreed.common.progress.asset.GeneratorRowConfig;
import com.ziggfreed.common.settings.page.SettingsSlot;
import com.ziggfreed.common.settings.page.ZigSettings;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * This module's three sections of the Settings tab (the quest tracker, the lucky finds note and the title), filled
 * once from the wiring root's {@code setup()} the way its menu tabs are, and the owner file of the quest engine's own
 * settings ({@code progression.json}) as one the owner forms may write. Registration only
 * ({@code RootRegistrationOnlyTest}).
 */
@Internal
public final class ObjectivesSettingsBootstrap {

    private ObjectivesSettingsBootstrap() {
    }

    public static void registerSections() {
        try {
            ZigSettings.fill(SettingsSlot.QUEST_TRACKER, TrackerSettings::section);
            ZigSettings.fill(SettingsSlot.BONUS_FINDS, BonusFindSettings::section);
            ZigSettings.fill(SettingsSlot.TITLE, TitleSettings::section);
        } catch (Throwable t) {
            SafeLog.warn("[progression] the quest tracker, lucky finds and title settings could not be registered", t);
        }
    }

    /**
     * {@code mods/ziggfreedcommon/progression.json} as one an in-game editor may write
     * ({@link ProgressionSettingsOwnerLayers#BINDING}): its Default read off the record under the owner's layer, its
     * reload the record's own owner read. The quest settings form ({@code OwnerForms/Quest_Settings.json}) writes
     * through it. Beside it the progression stores' own owner files: the generator rows ({@code generator-rows.json},
     * a row's values read as {@code token=value} words on the Generator Rows form, settled again after a write) and
     * the achievements ({@code achievements.json}, the Achievements form, published again after a write).
     */
    public static void registerOwnerFiles() {
        try {
            OwnerFileBindings.register(OwnerFileBinding.keyedStore(ProgressionSettingsOwnerLayers.BINDING,
                    ProgressionSettingsOwnerLayers::file, ProgressionSettingsConfig.getInstance(),
                    ProgressionSettingsAsset.CODEC, ProgressionSettingsOwnerLayers::reload));
        } catch (Throwable t) {
            SafeLog.warn("[progression] progression.json could not be bound, so the quest settings form writes nothing",
                    t);
        }
        try {
            OwnerFileBindings.register(OwnerFileBinding.keyedStore(GeneratorRowConfig.BINDING,
                    GeneratorRowConfig::file, GeneratorRowConfig.getInstance(), GeneratorRowAsset.CODEC,
                    GeneratorRowConfig::reloadOwner, List.of(OwnerLifts.mapWords(GeneratorRowConfig.VALUE_LIST,
                            "Values", null))));
        } catch (Throwable t) {
            SafeLog.warn("[progression] generator-rows.json could not be bound, so the Generator Rows form writes "
                    + "nothing", t);
        }
        try {
            OwnerFileBindings.register(AchievementOwnerLayer.binding(ProgressionDefaults::republishAssetContent));
        } catch (Throwable t) {
            SafeLog.warn("[progression] achievements.json could not be bound, so the Achievements form writes nothing",
                    t);
        }
        try {
            OwnerFileBindings.register(QuestOwnerEntries.binding(ProgressionDefaults::republishAssetContent));
        } catch (Throwable t) {
            SafeLog.warn("[progression] the quests owner folder could not be bound, so the Quests forms write nothing",
                    t);
        }
        try {
            OwnerFileBindings.register(TitleOwnerForm.binding());
        } catch (Throwable t) {
            SafeLog.warn("[title] titles.json could not be bound, so the Titles form writes nothing", t);
        }
    }
}
