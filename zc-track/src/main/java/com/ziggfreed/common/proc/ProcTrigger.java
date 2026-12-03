package com.ziggfreed.common.proc;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The moments a proc ({@link ProcAsset}) answers, a closed vocabulary: each is produced in one place, for players
 * only ({@link ProcSystems}, {@link ProcMoments}, {@link GuardBreaks}, {@link ThrownLandings},
 * {@link ProjectileMisses}, {@link AnimalCares}, and {@link Procs#crit}, {@link Procs#finisher}, {@link Procs#dodge}
 * and {@link Procs#animalCare} for the ones a consumer decides).
 */
public enum ProcTrigger {

    HIT("Hit", "A direct hit the holder lands on a creature (zc's DEAL_DAMAGE moment)", true, false),
    CRIT("Crit", "A hit the holder lands that a mod decided was critical (never on a server with no crit roll)",
            true, false),
    KILL("Kill", "A creature the holder is credited with killing (the moment's amount is the overkill: how much "
            + "more the killing blow dealt than the health it took)", false, false),
    DODGE("Dodge", "The holder's own dodge once it went through (a dodge effect landed after their dodge key: a "
            + "refused dodge, or a forward or back press, never counts; or a mod's own dodge as it goes off)", false,
            false),
    GUARD_START("GuardStart", "The holder's guard goes up (they start wielding a block)", false, false),
    BLOCKED("Blocked", "A hit on the holder that their guard blocked", true, true),
    HIT_TAKEN("HitTaken", "A hit a foe lands on the holder", true, true),
    SPRINT_HIT("SprintHit", "A direct hit the holder lands while sprinting", true, false),
    LANDING("Landing", "The holder lands after a fall (the moment's amount is the fall in blocks)", false, false),
    CROUCH_STILL("CrouchStill", "The holder crouches and stands still (asked a few times a second while they do; "
            + "the moment's amount is the seconds held)", false, false),
    CAST("Cast", "The holder casts an ability: a mod's own cast as it goes off, or an Ability1 to Ability4 chain "
            + "from their input once it got past its opening (it finished, or still runs half a second on)",
            false, false),
    BLOCK_BREAK("BlockBreak", "A block the holder broke (zc's BREAK_BLOCK moment)", false, false),
    BLOCK_PLACE("BlockPlace", "A block the holder placed (zc's PLACE_BLOCK moment: Match names the item placed, its "
            + "place the block's)", false, false),
    HARVEST("Harvest", "Something the holder harvested (zc's PICKUP_ITEM moment)", false, false),
    DODGED("Dodged", "A foe's hit that came to nothing because the holder's dodge made them invulnerable",
            true, true),
    EFFECT_LANDED("EffectLanded", "An effect the proc names lands: on the holder, or with Effect OnFoe, the "
            + "holder's own on a foe they struck", false, false),
    EFFECT_ENDED("EffectEnded", "An effect the proc names comes off (it ran out, or was taken off): the holder's, "
            + "or with Effect OnFoe, the holder's own on a foe they struck", false, false),
    HIT_INCOMING("HitIncoming", "A hit about to land on the holder, asked after every armor, guard and resistance "
            + "step and just before it comes off their health, so a Soak can still lower or stop it (the moment's "
            + "amount is the damage it would deal, its target the attacker; a fall or a burn has none)", true, true),
    ALLY_HIT_INCOMING("AllyHitIncoming", "A hit about to land on one of the holder's allies within the proc's "
            + "AllyRadius, asked the same way (the moment's target is the ally, its amount the damage it would "
            + "deal)", false, false),
    HEAL_GIVEN("HealGiven", "A heal the holder gives through CommonLib's heal (a talent's, an ability's), as it "
            + "lands (the moment's amount is the health it restores, its target the one healed; none when the holder "
            + "heals themselves); a tick of a heal over time never counts", false, false),
    GUARD_BROKE("GuardBroke", "A foe's guard broken under the holder: a hit of theirs it blocked drained it (the "
            + "engine's guard break landed on it soon after), or a proc of theirs broke it (the foe is the moment's "
            + "target)", false, false),
    FINISHER("Finisher", "A hit the holder lands that a mod decided closed a combo, the last swing of a chain (never "
            + "on a server with no mod deciding combos)", true, false),
    COMPANION_HIT("CompanionHit", "A hit a creature acting for the holder lands (their companion, summon or an "
            + "animal they tamed, as zc-core's creature owners say), the holder in that creature's world (the moment's "
            + "target is the one it struck, its amount the damage; Companion asks conditions of the creature)", true,
            false),
    JUMP("Jump", "The holder jumps (ask ZigCrouching in Holder for a jump made crouching, or with Inverse for one "
            + "made standing)", false, false),
    THROWN_LANDING("ThrownLanding", "A creature the holder struck or pushed into the air lands again (the moment's "
            + "target is that creature, its amount the blocks it dropped; Thrown reads where it landed)", false,
            false),
    PROJECTILE_MISS("ProjectileMiss", "A projectile the holder launched lands without striking a creature (heard "
            + "the moment it meets the ground or a wall; Projectiles names which count)", false, false),
    GUARD_HIT("GuardHit", "A hit the holder lands that a foe's guard blocks (the foe is the moment's target, the "
            + "amount the hit before the guard took it; a GuardCost here changes what that foe's guard pays)", true,
            false),
    BUMP("Bump", "The holder runs into a foe with no hit: their body meets it while they move toward it (the foe is "
            + "the moment's target, the amount the holder's speed in blocks a second); once per foe until they part",
            false, false),
    THROWN_IMPACT("ThrownImpact", "A creature the holder struck or pushed slams into a wall or another creature while "
            + "it flies (the moment's target is the thrown creature, its amount the speed it hit at in blocks a "
            + "second; Thrown OnCreature tells a creature from a wall)", false, false),
    HAND_USE("HandUse", "The holder presses the use key (or, by its Use group, the secondary press) at a block or "
            + "someone within reach, or at nothing: the Use group asks what the hand holds and what the press aims at "
            + "(the moment's target is the one aimed at); a proc that runs on it keeps the press from the game's own "
            + "use", false, false),
    SHAPE_DONE("ShapeDone", "A gather shape finished breaking for the holder (a vein mined out, a tree felled: Match "
            + "names the shape's id; the moment's amount is the blocks it broke, its place the block it started "
            + "from)", false, false),
    DIVE("Dive", "The holder goes into water from out of it (the moment's amount is the blocks they fell before they "
            + "met it, 0 for a walk in)", false, false),
    RIPENED("Ripened", "A farming block the holder placed comes ready (a crop ripens, a trap fills: Match names the "
            + "block; its place is the moment's), heard while the holder is in that block's world", false, false),
    CONSUME("Consume", "The holder eats or drinks something (zc's CONSUME_ITEM moment: Match names the item)", false,
            false),
    SPRINT_END("SprintEnd", "The holder stops sprinting (the moment's amount is the seconds the sprint lasted)", false,
            false),
    ANIMAL_CARE("AnimalCare", "An animal the holder cared for: fed, harvested (milked, sheared) or petted it, as the "
            + "game's own livestock answered, or bred it, as a mod that keeps animals says (a breeding is one moment "
            + "for each parent; the animal is the moment's target, its amount the animal's maximum health; Care "
            + "names which count)", false, false),
    BONUS_FIND("BonusFind", "A bonus row's roll that names a Cue paid the holder (a relic find, a rare drop: Match names "
            + "the Cue; the place is the block the find came from, none for a kill's)", false, false),
    RELEASE("Release", "The holder sets free a creature an item stands up: one comes into the world (a spawn egg "
            + "hatched, a live fish placed; the creature is the moment's target), or one is let go with no body (a "
            + "TakeHeld with Release took the item; no target). Match names its role, its place the moment's",
            false, false),
    ITEM_WORE("ItemWore", "A tool or a piece of the holder's lost durability (the moment's amount is the durability "
            + "it has left as a percent of its maximum, 0 once it broke; Match names the item)", false, false),
    HAND_EMPTIED("HandEmptied", "The stack in the holder's hand ran out: used up or placed, never one they asked to "
            + "drop (Match names the item; the moment's amount is how many it held)", false, false),
    WORK_NOTICE("WorkNotice", "A mod's work place tells the holder their work reached a point: a round finished, the "
            + "work ended, work going on with nobody there ran dry, or a queue moved on with pieces waiting (Match names "
            + "the work by its id, a station's; the moment's amount is the pieces still waiting; Notice names which "
            + "count and how near the holder must be)", false, false),
    WOKE("Woke", "The holder wakes from a night in a bed: the game's sleep state goes back to awake after the world "
            + "slept, or, where another player stayed up so the world never slept, after the holder lay in a bed for a "
            + "minute that began in the sleeping hours (at most once a game night; the moment's amount is the seconds "
            + "in bed, a slept night at least an hour, MinAmount raises the minute); the moment is at the place they "
            + "wake, so a Holder condition such as ZigRoom reads the room they slept in", false, false),
    HEAL_PAST_FULL("HealPastFull", "A heal the holder gives through CommonLib's heal that carries more than the one "
            + "healed has room for, as it lands (the moment's amount is the part past full, what the heal carried less "
            + "the room it found; its target the one healed, the holder on a heal they give themselves), whoever or "
            + "whatever hurt them, at full health too; a tick of a heal over time counts too, so a proc that must not "
            + "answer every tick keeps a wait", false, false);

    @Nonnull private final String id;
    @Nonnull private final String meaning;
    private final boolean struck;
    private final boolean taken;

    ProcTrigger(@Nonnull String id, @Nonnull String meaning, boolean struck, boolean taken) {
        this.id = id;
        this.meaning = meaning;
        this.struck = struck;
        this.taken = taken;
    }

    /** The authored spelling. */
    @Nonnull
    public String id() {
        return id;
    }

    /** Does the moment carry a hit (so a proc's {@code Hit} group and {@code Like} are read)? */
    public boolean struck() {
        return struck;
    }

    /** Is the hit one the holder took (its attacker is the moment's target)? */
    public boolean taken() {
        return taken;
    }

    /** Is the moment about an effect landing or ending (so a proc's {@code Effect} group is read)? */
    public boolean aboutEffect() {
        return this == EFFECT_LANDED || this == EFFECT_ENDED;
    }

    /** Can the moment name the move behind it (so a proc's {@code Ability} group is read): a hit, or a cast? */
    public boolean namesMove() {
        return struck || this == CAST;
    }

    /**
     * Is the moment a hit that has not landed yet (so a {@code Soak} may still lower it and {@code LeavesUnder} reads
     * it): one on the holder, or on an ally of theirs?
     */
    public boolean incoming() {
        return this == HIT_INCOMING || this == ALLY_HIT_INCOMING;
    }

    /** The trigger {@code raw} names (any case), or null when blank or unknown. */
    @Nullable
    public static ProcTrigger parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String folded = raw.trim().toLowerCase(Locale.ROOT);
        for (ProcTrigger trigger : values()) {
            if (trigger.id.toLowerCase(Locale.ROOT).equals(folded)) {
                return trigger;
            }
        }
        return null;
    }

    /** Every spelling with its meaning, alternating, for the Asset Editor's dropdown. */
    @Nonnull
    static String[] documented() {
        ProcTrigger[] all = values();
        String[] out = new String[all.length * 2];
        for (int i = 0; i < all.length; i++) {
            out[i * 2] = all[i].id;
            out[i * 2 + 1] = all[i].meaning;
        }
        return out;
    }

    /** Every spelling, for a string-array leaf's closed set. */
    @Nonnull
    static String[] ids() {
        ProcTrigger[] all = values();
        String[] out = new String[all.length];
        for (int i = 0; i < all.length; i++) {
            out[i] = all[i].id;
        }
        return out;
    }
}
