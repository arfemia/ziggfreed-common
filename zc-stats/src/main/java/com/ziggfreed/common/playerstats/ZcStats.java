package com.ziggfreed.common.playerstats;

import com.ziggfreed.common.util.Internal;

/**
 * The ids of the stats the library counts in code rather than off a {@code From} list, each shipped as
 * its own {@code Server/ZiggfreedCommon/Stats/<Id>.json}. The spellings are the ones every save already
 * holds, so a stat that moves here from a consumer keeps its tallies.
 */
@Internal
public final class ZcStats {

    /** How many times the player has died. */
    public static final String DEATHS = "Deaths";

    /** Seconds spent in the world, committed in whole seconds. */
    public static final String PLAYTIME_SECONDS = "Playtime_Seconds";

    /** Boss fights won, one line per fight (its bucket string), a Sum. */
    public static final String ENCOUNTERS_WON = "Encounters_Won";

    /** A fight's fastest win in whole seconds, one line per fight, a Min. */
    public static final String ENCOUNTER_BEST_TIME = "Encounter_Best_Time";

    /** The best share of a fight's damage credit in whole percent (the top contributor reads 100), one line per fight, a Max. */
    public static final String ENCOUNTER_BEST_SHARE = "Encounter_Best_Share";

    /** Raw damage dealt to a fight's boss on its wins, one line per fight, a Sum. */
    public static final String ENCOUNTER_DAMAGE_DEALT = "Encounter_Damage_Dealt";

    /** Boss fights won without dying in the fight, one line per fight, a Sum. */
    public static final String ENCOUNTER_DEATHLESS_WINS = "Encounter_Deathless_Wins";

    /** Boss fights won with the player landing the boss's last hit, one line per fight, a Sum. */
    public static final String ENCOUNTER_KILLING_BLOWS = "Encounter_Killing_Blows";

    /**
     * When a fight was first won, in seconds since the epoch on the server's clock, one line per fight, a Min:
     * the total is the first win of any fight.
     */
    public static final String ENCOUNTER_FIRST_WIN = "Encounter_First_Win";

    /** Boss fights lost (a wipe), one line per fight, a Sum. */
    public static final String ENCOUNTER_WIPES = "Encounter_Wipes";

    /**
     * A dungeon run's fastest clear in whole seconds, one line per difficulty and dungeon
     * ({@code dungeon:<difficulty>@<dungeon id>}), a Min, timed off each won dungeon round.
     */
    public static final String DUNGEON_BEST_TIME = "Dungeon_Best_Time";

    /**
     * An endless dungeon run's best reach, the most waves a player cleared standing in one run, one line per difficulty
     * and dungeon ({@code dungeon:<difficulty>@<dungeon id>}), a Max, counted as each player's part in a run ends.
     */
    public static final String DUNGEON_BEST_WAVE = "Dungeon_Best_Wave";

    /**
     * Dungeon milestones a player was in the room for ({@code DungeonMilestoneEvent}: a room cleared, a puzzle solved,
     * a secret found), one line per milestone id, a Sum, counted for every member in the run's area as each fires.
     */
    public static final String DUNGEON_MILESTONES = "Dungeon_Milestones";

    private ZcStats() {
    }
}
