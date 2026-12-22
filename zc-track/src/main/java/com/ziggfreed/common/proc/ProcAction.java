package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.damage.DamageCauseIds;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.common.util.Internal;

/**
 * One entry of a proc's {@code Actions}: one or more of its groups, run in a fixed order: the groups on the moment
 * itself ({@code Soak} on a coming hit, {@code GuardCost} on a block), then those aimed at the holder ({@code OnSelf}
 * true: {@code RemoveEffect}, {@code ApplyEffect}, {@code ChangeStat}, {@code Heal}, {@code Push}), then those aimed at
 * the target ({@code RemoveEffect}, {@code ApplyEffect}, {@code ChangeStat}, {@code Heal}, {@code Push},
 * {@code Taunt}, {@code BreakGuard}, {@code Strike}), then {@code Counter}, then {@code RunInteraction}; entries run in
 * the order written. A group aims at the moment's target unless it writes {@code OnSelf} true; one aimed at a target the
 * moment has none of does nothing. An entry's {@code Area} aims its target groups at every foe (or every ally) in reach
 * instead, each in turn, and runs its {@code RunInteraction} once for each; its {@code OnSelf} groups run once, and its
 * {@code Counter} once too, except a per-foe ({@code PerTarget}) counter's, which changes the stacks about each one
 * reached.
 *
 * <p><b>Strength.</b> The proc's strength scales what an action gives the world, once: an applied effect's damage
 * multiplier, a stat change, a heal and a strike (unless it writes {@code Scaled: false}, as a refund of a cost does). A
 * counter's add is never scaled (a stack counts a moment; a stored share of a hit is scaled where it is spent, by the effect that
 * spends it), nor is a push (a distance), a taunt's time, a soak or a guard's cost (shares of what the moment is).
 *
 * <pre>{@code
 * "Actions": [
 *   { "RemoveEffect": { "Families": [ "Burning", "Poisoned", "Slowed" ], "OnSelf": true } },
 *   { "ApplyEffect": { "Effect": "My_Exposed", "Duration": { "Base": 5 } } },
 *   { "Area": { "Radius": 4, "Around": "Target", "Max": 5 }, "Push": { "Force": { "Base": 8 } } },
 *   { "Counter": { "Of": "My_Flow", "Add": { "Base": 1 } } }
 * ]
 * }</pre>
 */
@Internal
public final class ProcAction {

    /** What every action's {@code AmountKey} says of itself to an author. */
    private static final String AMOUNT_KEY = "The lang key a talent's page reads Amount under, its {0} the amount (a "
            + "key shipped with .percent after it reads a share as a percent): write it where one talent has two such "
            + "lines a reader could not tell apart, or where the plain line would say too little. The plain line when "
            + "unauthored.";

    @Nullable protected Area area;
    @Nullable protected String sense;
    @Nullable protected LightSpec light;
    @Nullable protected ApplyEffect applyEffect;
    @Nullable protected RemoveEffect removeEffect;
    @Nullable protected ChangeStat changeStat;
    @Nullable protected CounterChange counter;
    @Nullable protected Push push;
    @Nullable protected Taunt taunt;
    @Nullable protected Boolean breakGuard;
    @Nullable protected Boolean byTalent;
    @Nullable protected RunInteraction runInteraction;
    @Nullable protected Lead lead;
    @Nullable protected Heal heal;
    @Nullable protected Soak soak;
    @Nullable protected GuardCost guardCost;
    @Nullable protected Reflect reflect;
    @Nullable protected Strike strike;
    @Nullable protected ReturnThrown returnThrown;
    @Nullable protected GiveBack giveBack;
    @Nullable protected DropLoot dropLoot;
    @Nullable protected Lapse delayAttack;
    @Nullable protected Lapse forget;
    @Nullable protected Boolean turn;
    @Nullable protected TakeShare takeShare;
    @Nullable protected Ground ground;
    @Nullable protected GatherShape gatherShape;
    @Nullable protected StandBlockStep standBlock;
    @Nullable protected DotStacksAction dotStacks;
    @Nullable protected SwapBlocksStep swapBlocks;
    @Nullable protected TurnBlockStep turnBlock;
    @Nullable protected PullItemsStep pullItems;
    @Nullable protected ProcessHeldStep processHeld;
    @Nullable protected RerollBonus rerollBonus;
    @Nullable protected ItemCare itemCare;
    @Nullable protected Notify notify;
    @Nullable protected Catch catchGroup;
    @Nullable protected Boolean breakOwnGuard;
    @Nullable protected Recall recall;
    @Nullable protected TakeHeld takeHeld;

    public static final BuilderCodec<ProcAction> CODEC = BuilderCodec.builder(ProcAction.class, ProcAction::new)
            .appendInherited(new KeyedCodec<>("Area", Area.CODEC, false),
                    (o, v) -> o.area = v, o -> o.area, (o, p) -> o.area = p.area)
            .documentation("Aim this entry's target groups at every foe (or, with Allies, every ally) in reach, "
                    + "each in turn, instead of the moment's one target. Its OnSelf groups and its Counter still run "
                    + "once. The moment's target alone when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Sense", Codec.STRING, false),
                    (o, v) -> o.sense = v, o -> o.sense, (o, p) -> o.sense = p.sense)
            .metadata(EditorSchema.assetRef(SenseAsset.class))
            .documentation("Cast a sense (Server/ZiggfreedCommon/Senses) for its Seconds: what it shows is marked to "
                    + "the holder alone (and their allies near, with its Party), the moment's target among it when it "
                    + "shows the Target. Runs once an entry, whatever its Area.").add()
            .appendInherited(new KeyedCodec<>("Light", LightSpec.CODEC, false),
                    (o, v) -> o.light = v, o -> o.light, (o, p) -> o.light = p.light)
            .documentation("Set a light at a point for its Seconds (the engine's own dynamic light, as a dropped "
                    + "torch carries): where a missed projectile landed, else the target's spot with OnTarget, else "
                    + "the holder's feet. Runs once an entry.").add()
            .appendInherited(new KeyedCodec<>("RemoveEffect", RemoveEffect.CODEC, false),
                    (o, v) -> o.removeEffect = v, o -> o.removeEffect, (o, p) -> o.removeEffect = p.removeEffect)
            .documentation("Take effects off: named ones, or ones of named effect families. Runs first.").add()
            .appendInherited(new KeyedCodec<>("ApplyEffect", ApplyEffect.CODEC, false),
                    (o, v) -> o.applyEffect = v, o -> o.applyEffect, (o, p) -> o.applyEffect = p.applyEffect)
            .documentation("Put a native effect on, owned by the holder, so its damage credits them.").add()
            .appendInherited(new KeyedCodec<>("ChangeStat", ChangeStat.CODEC, false),
                    (o, v) -> o.changeStat = v, o -> o.changeStat, (o, p) -> o.changeStat = p.changeStat)
            .documentation("Add to a stat's current value (stamina, mana, health), held between its minimum and "
                    + "maximum by the engine.").add()
            .appendInherited(new KeyedCodec<>("Counter", CounterChange.CODEC, false),
                    (o, v) -> o.counter = v, o -> o.counter, (o, p) -> o.counter = p.counter)
            .documentation("Add to, take from or clear one of the holder's counters (Server/ZiggfreedCommon/"
                    + "Counters).").add()
            .appendInherited(new KeyedCodec<>("Push", Push.CODEC, false),
                    (o, v) -> o.push = v, o -> o.push, (o, p) -> o.push = p.push)
            .documentation("Move the target away from the holder (a negative Force pulls it in), through the "
                    + "engine's own velocity carrying the game's own knockback settings (those a weapon hit's "
                    + "knockback writes), which a player's client and a creature's knockback scale both "
                    + "honour. A target whose rules refuse a Push (a Pull, for a negative Force), asked as a talent's "
                    + "unless the entry writes ByTalent false, is not moved, so a boss or an elite takes neither "
                    + "by the family default.").add()
            .appendInherited(new KeyedCodec<>("Taunt", Taunt.CODEC, false),
                    (o, v) -> o.taunt = v, o -> o.taunt, (o, p) -> o.taunt = p.taunt)
            .documentation("Make the target, a creature, go after the holder for a while, unless its rules refuse a "
                    + "Taunt (asked as a talent's unless the entry writes ByTalent false; the family default lets "
                    + "every taunt land on a boss or an elite).").add()
            .appendInherited(new KeyedCodec<>("BreakGuard", Codec.BOOLEAN, false),
                    (o, v) -> o.breakGuard = v, o -> o.breakGuard, (o, p) -> o.breakGuard = p.breakGuard)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: a guard the target holds up breaks: its block stops at once and its guard chain "
                    + "is cancelled (it may raise its guard again on its next press), unless its rules refuse an "
                    + "Interrupt (asked as a talent's unless the entry writes ByTalent false, so a boss's or an "
                    + "elite's guard holds by the family default). False when unauthored.").add()
            .appendInherited(new KeyedCodec<>("ByTalent", Codec.BOOLEAN, false),
                    (o, v) -> o.byTalent = v, o -> o.byTalent, (o, p) -> o.byTalent = p.byTalent)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("True: this entry's Push, Taunt, BreakGuard and every control its ApplyEffect lands on a "
                    + "foe are a talent's, added to the move, which a boss or an elite takes only where its rules let "
                    + "every one of the kind land (a window, a phase), so a file that forgets the setting keeps bosses "
                    + "safe. False: the move's own control, as an ability's own push is, which one takes at the "
                    + "cast's own strength unless its rules shrug the kind. An ApplyEffect's Control may say its own "
                    + "with SpareBossOrElite. True when unauthored.")
            .add()
            .appendInherited(new KeyedCodec<>("RunInteraction", RunInteraction.CODEC, false),
                    (o, v) -> o.runInteraction = v, o -> o.runInteraction,
                    (o, p) -> o.runInteraction = p.runInteraction)
            .documentation("Run a native RootInteraction chain on the holder or the target. Runs last.").add()
            .appendInherited(new KeyedCodec<>("Lead", Lead.CODEC, false),
                    (o, v) -> o.lead = v, o -> o.lead, (o, p) -> o.lead = p.lead)
            .documentation("An order to creatures (the moment's target, the creatures acting for the holder, the "
                    + "tamed ones in reach): come, follow a while, go home, take a new home, calm down, be forgotten. "
                    + "The same order as the ZigLead interaction, its numbers formulas. Runs once, after "
                    + "RunInteraction, whatever the Area.").add()
            .appendInherited(new KeyedCodec<>("Heal", Heal.CODEC, false),
                    (o, v) -> o.heal = v, o -> o.heal, (o, p) -> o.heal = p.heal)
            .documentation("Heal the holder or the target through CommonLib's one heal, given by the holder, so "
                    + "their healing power raises it and it counts as a heal they gave (a HealGiven moment, run once "
                    + "this proc is done).").add()
            .appendInherited(new KeyedCodec<>("Soak", Soak.CODEC, false),
                    (o, v) -> o.soak = v, o -> o.soak, (o, p) -> o.soak = p.soak)
            .documentation("For HitIncoming and AllyHitIncoming: lower the coming hit before it lands, or stop it, "
                    + "or leave the one it lands on standing. Runs first.").add()
            .appendInherited(new KeyedCodec<>("GuardCost", GuardCost.CODEC, false),
                    (o, v) -> o.guardCost = v, o -> o.guardCost, (o, p) -> o.guardCost = p.guardCost)
            .documentation("For Blocked: cut the stamina the holder's guard is about to pay for this block, through "
                    + "the engine's own stamina drain, before it is paid. Runs first.").add()
            .appendInherited(new KeyedCodec<>("Reflect", Reflect.CODEC, false),
                    (o, v) -> o.reflect = v, o -> o.reflect, (o, p) -> o.reflect = p.reflect)
            .documentation("For HitIncoming: a projectile's coming hit is turned back at whoever shot it, dealt to "
                    + "them as the holder's own hit of the same damage type. Runs first, beside Soak.").add()
            .appendInherited(new KeyedCodec<>("Strike", Strike.CODEC, false),
                    (o, v) -> o.strike = v, o -> o.strike, (o, p) -> o.strike = p.strike)
            .documentation("Strike the target (with an Area, each foe reached) as the holder's own hit, through the "
                    + "engine's own damage: with ByAmount, the moment's own amount (a Kill's overkill, a hit's "
                    + "damage). It spares nothing a plain hit would not.").add()
            .appendInherited(new KeyedCodec<>("ReturnThrown", ReturnThrown.CODEC, false),
                    (o, v) -> o.returnThrown = v, o -> o.returnThrown, (o, p) -> o.returnThrown = p.returnThrown)
            .documentation("For ProjectileMiss: Delay seconds after the projectile lands, take it out of the world "
                    + "and hand the holder back one of the item it was thrown from (a thrown spear), as it left their "
                    + "hand; into their inventory as a pickup goes, at their feet when it is full. Nothing for a throw "
                    + "that spent no item (one that keeps it in hand), and nothing once they died, left or changed "
                    + "worlds.").add()
            .appendInherited(new KeyedCodec<>("GiveBack", GiveBack.CODEC, false),
                    (o, v) -> o.giveBack = v, o -> o.giveBack, (o, p) -> o.giveBack = p.giveBack)
            .documentation("Hand the holder back one of what the throw behind the moment's projectile spent: the "
                    + "arrow their bow loaded, the bomb or spear thrown from their hand. Read off a hit or a crit a "
                    + "projectile of theirs dealt, a kill its hit or blast landed, or a miss (where the projectile "
                    + "lying there is taken away too). Runs first.").add()
            .appendInherited(new KeyedCodec<>("DropLoot", DropLoot.CODEC, false),
                    (o, v) -> o.dropLoot = v, o -> o.dropLoot, (o, p) -> o.dropLoot = p.dropLoot)
            .documentation("Roll a loot table for the holder and drop what it gives on the ground: where a missed "
                    + "projectile landed, else at the target (OnSelf: at the holder). Runs first.").add()
            .appendInherited(new KeyedCodec<>("DelayAttack", Lapse.CODEC, false),
                    (o, v) -> o.delayAttack = v, o -> o.delayAttack, (o, p) -> o.delayAttack = p.delayAttack)
            .documentation("The target creature's next attack waits its Seconds longer (the engine's own pause "
                    + "between attacks, set once it is free, never cutting short what it does now), unless its rules "
                    + "refuse an Interrupt (asked as a talent's unless the entry writes ByTalent false). A player has "
                    + "no attack pause and is passed over.").add()
            .appendInherited(new KeyedCodec<>("Forget", Lapse.CODEC, false),
                    (o, v) -> o.forget = v, o -> o.forget, (o, p) -> o.forget = p.forget)
            .documentation("The target creature loses track of the holder for its Seconds: it ignores and forgets "
                    + "them alone, so its other foes still stand, and may find them again once the time is up. A "
                    + "Decoy to its rules, asked as a talent's unless the entry writes ByTalent false.").add()
            .appendInherited(new KeyedCodec<>("Turn", Codec.BOOLEAN, false),
                    (o, v) -> o.turn = v, o -> o.turn, (o, p) -> o.turn = p.turn)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: the target is spun to face straight away from the holder, its body and head at "
                    + "once, unless its rules refuse a Push (asked as a talent's unless the entry writes ByTalent "
                    + "false). A creature turns back on its own as it fights, so pair it with a stagger for a "
                    + "lasting opening. False when unauthored.").add()
            .appendInherited(new KeyedCodec<>("TakeShare", TakeShare.CODEC, false),
                    (o, v) -> o.takeShare = v, o -> o.takeShare, (o, p) -> o.takeShare = p.takeShare)
            .documentation("For AllyHitIncoming and HitIncoming: the holder takes the Share of the coming hit "
                    + "themselves, as a hit of its own damage type from whoever dealt it, through the engine's own "
                    + "damage, so their armor, resistances and death all hold (pair it with a Soak of the same Share "
                    + "to move that share off the ally). Never on the holder's own coming hit's share twice.").add()
            .appendInherited(new KeyedCodec<>("Ground", Ground.CODEC, false),
                    (o, v) -> o.ground = v, o -> o.ground, (o, p) -> o.ground = p.ground)
            .documentation("Place a ground zone, mine or trap (zc-effects' ZigPlaceGround, a DeployableSpawner) "
                    + "owned by the holder: where a missed projectile came to rest, else where the blast behind the "
                    + "moment's hit went off, else at the target (OnSelf: at the holder). Runs once an entry.").add()
            .appendInherited(new KeyedCodec<>("GatherShape", GatherShape.CODEC, false),
                    (o, v) -> o.gatherShape = v, o -> o.gatherShape, (o, p) -> o.gatherShape = p.gatherShape)
            .documentation("Run a Step gather shape (zc-world's Server/ZiggfreedCommon/GatherShapes, its On Step) "
                    + "for the holder at the same point a Ground goes down: every block through the engine's own "
                    + "break with the holder, so a claim refuses and the break pays as a hand break. Runs once an "
                    + "entry.").add()
            .appendInherited(new KeyedCodec<>("StandBlock", StandBlockStep.CODEC, false),
                    (o, v) -> o.standBlock = v, o -> o.standBlock, (o, p) -> o.standBlock = p.standBlock)
            .documentation("Stand a block ahead of the holder for Seconds, theirs alone (a rally banner): through "
                    + "the engine's own place path as the holder, so a claim or a world rule refuses it and nothing "
                    + "errors; one per holder and Key, taken away at its time, on the holder's death or when they "
                    + "leave the server. Runs once an entry.").add()
            .appendInherited(new KeyedCodec<>("DotStacks", DotStacksAction.CODEC, false),
                    (o, v) -> o.dotStacks = v, o -> o.dotStacks, (o, p) -> o.dotStacks = p.dotStacks)
            .documentation("Change a damage over time's stacks on the target (with an Area, each one reached): add "
                    + "or set them, start its time again, or copy the moment's own target's onto them. Runs after "
                    + "Strike.").add()
            .appendInherited(new KeyedCodec<>("SwapBlocks", SwapBlocksStep.CODEC, false),
                    (o, v) -> o.swapBlocks = v, o -> o.swapBlocks, (o, p) -> o.swapBlocks = p.swapBlocks)
            .documentation("Trade the blocks around the moment's target (or the holder) for another for a while, "
                    + "then put them back as they were, dropping nothing: water to ice, lava to stone, a passage "
                    + "through stone. Asked like the holder's own building (the world's rules, a claim, an instance). "
                    + "Runs once for the entry.").add()
            .appendInherited(new KeyedCodec<>("TurnBlock", TurnBlockStep.CODEC, false),
                    (o, v) -> o.turnBlock = v, o -> o.turnBlock, (o, p) -> o.turnBlock = p.turnBlock)
            .documentation("For a moment about a place (a block broken): turn one natural block of Families within "
                    + "Radius blocks of that place into the block just broken (or Into) for good. Asked like the "
                    + "holder's own building (the world's rules, a claim, an instance) before the proc spends its "
                    + "wait; a block a player placed is never taken, and the turned block counts as the holder's own "
                    + "placement, so breaking it pays no progress or loot. Runs once for the entry.").add()
            .appendInherited(new KeyedCodec<>("PullItems", PullItemsStep.CODEC, false),
                    (o, v) -> o.pullItems = v, o -> o.pullItems, (o, p) -> o.pullItems = p.pullItems)
            .documentation("Bring the loose items around the moment's target (or the holder) to the holder, who "
                    + "picks them up through the game's own pickup: a spell's impact gathering what lies near it. "
                    + "Runs once for the entry.").add()
            .appendInherited(new KeyedCodec<>("ProcessHeld", ProcessHeldStep.CODEC, false),
                    (o, v) -> o.processHeld = v, o -> o.processHeld, (o, p) -> o.processHeld = p.processHeld)
            .documentation("Run the stack in the holder's hand through a processing bench's own recipe (a furnace's "
                    + "smelt, a campfire's cook), its input taken and its output handed over. Runs once for the "
                    + "entry.").add()
            .appendInherited(new KeyedCodec<>("RerollBonus", RerollBonus.CODEC, false),
                    (o, v) -> o.rerollBonus = v, o -> o.rerollBonus, (o, p) -> o.rerollBonus = p.rerollBonus)
            .documentation("For BlockBreak and Harvest: roll the moment's bonus rows again (each row that answers "
                    + "this block or harvest, with its own Requires and chance), Times more times. Once per entry, "
                    + "whatever its Area.").add()
            .appendInherited(new KeyedCodec<>("Catch", Catch.CODEC, false),
                    (o, v) -> o.catchGroup = v, o -> o.catchGroup, (o, p) -> o.catchGroup = p.catchGroup)
            .documentation("Take the target creature (with an Area, each one reached) as the item that spawns it "
                    + "(a fish as its fish item): it leaves the world and the item goes to the holder as a pickup "
                    + "goes. A creature no item spawns is left alone, and a slain one gives its item and stays "
                    + "where it fell. Never a player.").add()
            .appendInherited(new KeyedCodec<>("BreakOwnGuard", Codec.BOOLEAN, false),
                    (o, v) -> o.breakOwnGuard = v, o -> o.breakOwnGuard, (o, p) -> o.breakOwnGuard = p.breakOwnGuard)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: a guard the holder holds up breaks, as BreakGuard breaks a target's: their block "
                    + "stops at once (a drawback: answer GuardStart with it to keep them from guarding while a mark "
                    + "lasts). False when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Recall", Recall.CODEC, false),
                    (o, v) -> o.recall = v, o -> o.recall, (o, p) -> o.recall = p.recall)
            .documentation("Send the holder home or to a mark of theirs, or mark where they stand (CommonLib's "
                    + "ZigRecall, run in place). A recall that is refused (no such mark, or the holder fights) did "
                    + "nothing, so the proc stamps none of its waits: a refused step never burns a cooldown. "
                    + "Runs once for the entry.").add()
            .appendInherited(new KeyedCodec<>("TakeHeld", TakeHeld.CODEC, false),
                    (o, v) -> o.takeHeld = v, o -> o.takeHeld, (o, p) -> o.takeHeld = p.takeHeld)
            .documentation("Take some of the stack in the holder's hand (a player's): Count of it, all or nothing, "
                    + "and only while the hand still holds what the moment saw. With Release, the item taken sets "
                    + "free the creature its own spawn step stands up (a live fish its fish): the Release moment "
                    + "fires for that role, with no creature born. Then runs a RootInteraction on the holder only "
                    + "once the take landed, so a pay never comes without the take. Runs once for the entry.").add()
            .appendInherited(new KeyedCodec<>("ItemCare", ItemCare.CODEC, false),
                    (o, v) -> o.itemCare = v, o -> o.itemCare, (o, p) -> o.itemCare = p.itemCare)
            .documentation("For ItemWore and HandEmptied: hold the piece that broke at a few points of durability, "
                    + "or fill the slot from the holder's bag with the next stack like it. Once per entry, whatever "
                    + "its Area.").add()
            .appendInherited(new KeyedCodec<>("Notify", Notify.CODEC, false),
                    (o, v) -> o.notify = v, o -> o.notify, (o, p) -> o.notify = p.notify)
            .documentation("Tell the holder alone: a sound only they hear, played where they stand, and a mark on "
                    + "their compass and map at the moment's place (a WorkNotice's work, a broken block) for a while. "
                    + "Once per entry, whatever its Area.").add()
            .build();

    public ProcAction() {
    }

    @Nullable public Area area() { return area; }
    /** The sense this entry casts, by id, or null. */
    @Nullable public String sense() { return sense == null || sense.isBlank() ? null : sense.trim(); }
    @Nullable public LightSpec light() { return light; }
    @Nullable public ApplyEffect applyEffect() { return applyEffect; }
    @Nullable public RemoveEffect removeEffect() { return removeEffect; }
    @Nullable public ChangeStat changeStat() { return changeStat; }
    @Nullable public CounterChange counter() { return counter; }
    @Nullable public Push push() { return push; }
    @Nullable public Taunt taunt() { return taunt; }
    public boolean breakGuard() { return Boolean.TRUE.equals(breakGuard); }
    /** Are this entry's Push, Taunt, BreakGuard and ApplyEffect controls a talent's (true unless written false)? */
    public boolean byTalent() { return byTalent == null || byTalent; }
    @Nullable public RunInteraction runInteraction() { return runInteraction; }
    @Nullable public Lead lead() { return lead; }

    /**
     * The Lead group: an order to creatures, zc-effects' {@code CreatureLeads} shape (the {@code ZigLead}
     * interaction's), its numbers formulas read on the holder.
     */
    public static final class Lead {

        @Nullable protected Boolean target;
        @Nullable protected Boolean owned;
        @Nullable protected Boolean tamed;
        @Nullable protected FactorFormula radius;
        @Nullable protected String around;
        @Nullable protected Integer max;
        @Nullable protected Boolean come;
        @Nullable protected FactorFormula followSeconds;
        @Nullable protected Boolean home;
        @Nullable protected Boolean markHome;
        @Nullable protected FactorFormula calmSeconds;
        @Nullable protected Boolean forget;
        @Nullable protected FactorFormula pens;
        @Nullable protected Boolean creatures;
        @Nullable protected Condition[] conditions;

        public static final BuilderCodec<Lead> CODEC = BuilderCodec.builder(Lead.class, Lead::new)
                .appendInherited(new KeyedCodec<>("Target", Codec.BOOLEAN, false),
                        (o, v) -> o.target = v, o -> o.target, (o, p) -> o.target = p.target)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the moment's target, when it is a creature. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Owned", Codec.BOOLEAN, false),
                        (o, v) -> o.owned = v, o -> o.owned, (o, p) -> o.owned = p.owned)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the creatures acting for the holder within Radius. False when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("Tamed", Codec.BOOLEAN, false),
                        (o, v) -> o.tamed = v, o -> o.tamed, (o, p) -> o.tamed = p.tamed)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: every tamed creature within Radius, anyone's, the holder's own first. False "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Radius", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .documentation("How far Owned and Tamed reach, in blocks, a formula, never past 64. 16 when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Around", Codec.STRING, false),
                        (o, v) -> o.around = v, o -> o.around, (o, p) -> o.around = p.around)
                .metadata(EditorSchema.oneOfDocumented(
                        "Holder", "Centred on the holder",
                        "Target", "Centred on the moment's target"))
                .documentation("Where Radius is centred. Holder when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Max", Codec.INTEGER, false),
                        (o, v) -> o.max = v, o -> o.max, (o, p) -> o.max = p.max)
                .metadata(EditorSchema.defaultValue(16L))
                .documentation("The most it reaches, never past 32. 16 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Come", Codec.BOOLEAN, false),
                        (o, v) -> o.come = v, o -> o.come, (o, p) -> o.come = p.come)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: each makes its way to the holder. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("FollowSeconds", FactorFormula.codec(EditorDataSets.FACTORS),
                                false),
                        (o, v) -> o.followSeconds = v, o -> o.followSeconds,
                        (o, p) -> o.followSeconds = p.followSeconds)
                .documentation("Seconds each keeps following the holder, a formula, never past 600. No follow when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Home", Codec.BOOLEAN, false),
                        (o, v) -> o.home = v, o -> o.home, (o, p) -> o.home = p.home)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: each goes back to its home. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MarkHome", Codec.BOOLEAN, false),
                        (o, v) -> o.markHome = v, o -> o.markHome, (o, p) -> o.markHome = p.markHome)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the holder's spot becomes each one's home. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("CalmSeconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.calmSeconds = v, o -> o.calmSeconds, (o, p) -> o.calmSeconds = p.calmSeconds)
                .documentation("Seconds each stops fleeing or charging, a formula, never past 600. Never when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Forget", Codec.BOOLEAN, false),
                        (o, v) -> o.forget = v, o -> o.forget, (o, p) -> o.forget = p.forget)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the creatures near each one stop targeting it and forget it. False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Pens", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.pens = v, o -> o.pens, (o, p) -> o.pens = p.pens)
                .documentation("With MarkHome, how many homes the holder keeps, a formula (a talent's rank), never "
                        + "past 8: a mark past it moves the creatures of the holder's oldest one onto the new one. "
                        + "Every mark stands alone when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Creatures", Codec.BOOLEAN, false),
                        (o, v) -> o.creatures = v, o -> o.creatures, (o, p) -> o.creatures = p.creatures)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: any creature within Radius, wild ones too (name which with Conditions). False "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Conditions", new ArrayCodec<>(Condition.CODEC, Condition[]::new),
                                false),
                        (o, v) -> o.conditions = v, o -> o.conditions, (o, p) -> o.conditions = p.conditions)
                .documentation("Entity conditions each creature reached by Radius must meet (an NPC group through "
                        + "ZigFoeFamily). Every one when unauthored.").add()
                .build();

        public Lead() {
        }

        public boolean target() { return Boolean.TRUE.equals(target); }
        public boolean owned() { return Boolean.TRUE.equals(owned); }
        public boolean tamed() { return Boolean.TRUE.equals(tamed); }
        @Nullable public FactorFormula radius() { return radius; }
        public boolean aroundTarget() { return around != null && around.trim().equalsIgnoreCase("Target"); }
        public int max() { return max == null ? 16 : max; }
        public boolean come() { return Boolean.TRUE.equals(come); }
        @Nullable public FactorFormula followSeconds() { return followSeconds; }
        public boolean home() { return Boolean.TRUE.equals(home); }
        public boolean markHome() { return Boolean.TRUE.equals(markHome); }
        @Nullable public FactorFormula calmSeconds() { return calmSeconds; }
        public boolean forget() { return Boolean.TRUE.equals(forget); }
        @Nullable public FactorFormula pens() { return pens; }
        public boolean creatures() { return Boolean.TRUE.equals(creatures); }
        @Nullable public Condition[] conditions() { return conditions; }
    }
    @Nullable public Heal heal() { return heal; }
    @Nullable public Soak soak() { return soak; }
    @Nullable public GuardCost guardCost() { return guardCost; }
    @Nullable public Reflect reflect() { return reflect; }
    @Nullable public Strike strike() { return strike; }
    @Nullable public ReturnThrown returnThrown() { return returnThrown; }
    @Nullable public GiveBack giveBack() { return giveBack; }
    @Nullable public DropLoot dropLoot() { return dropLoot; }
    @Nullable public Lapse delayAttack() { return delayAttack; }
    @Nullable public Lapse forget() { return forget; }
    public boolean turn() { return Boolean.TRUE.equals(turn); }
    @Nullable public TakeShare takeShare() { return takeShare; }
    @Nullable public Ground ground() { return ground; }
    @Nullable public GatherShape gatherShape() { return gatherShape; }
    @Nullable public StandBlockStep standBlock() { return standBlock; }
    @Nullable public DotStacksAction dotStacks() { return dotStacks; }
    @Nullable public SwapBlocksStep swapBlocks() { return swapBlocks; }
    @Nullable public TurnBlockStep turnBlock() { return turnBlock; }
    @Nullable public PullItemsStep pullItems() { return pullItems; }
    @Nullable public ProcessHeldStep processHeld() { return processHeld; }
    @Nullable public RerollBonus rerollBonus() { return rerollBonus; }
    @Nullable public ItemCare itemCare() { return itemCare == null || itemCare.isEmpty() ? null : itemCare; }
    @Nullable public Notify notifyGroup() { return notify == null || notify.isEmpty() ? null : notify; }
    @Nullable public Catch catchGroup() { return catchGroup; }
    public boolean breakOwnGuard() { return Boolean.TRUE.equals(breakOwnGuard); }
    @Nullable public TakeHeld takeHeld() { return takeHeld; }

    /** Does it name no group at all (an Area alone does nothing)? */
    public boolean isEmpty() {
        return sense() == null && light == null
                && applyEffect == null && removeEffect == null && changeStat == null && counter == null
                && push == null && taunt == null && !breakGuard() && runInteraction == null && lead == null
                && heal == null
                && soak == null && guardCost == null && reflect == null && strike == null && returnThrown == null
                && giveBack == null && dropLoot == null && delayAttack == null && forget == null && !turn()
                && takeShare == null && (ground == null || ground.spawner() == null)
                && (gatherShape == null || gatherShape.shape() == null)
                && (standBlock == null || standBlock.block() == null)
                && dotStacks == null && swapBlocks == null && turnBlock == null && pullItems == null && processHeld == null
                && rerollBonus == null && catchGroup == null && !breakOwnGuard() && recall == null
                && takeHeld == null && itemCare() == null && notifyGroup() == null;
    }

    @Nullable public Recall recall() { return recall; }

    /**
     * The Recall group: where the holder goes. With no {@code Mark}, to where the game would respawn them (their
     * bed, else the world's spawn); with a {@code Mark}, to that mark of theirs, or with {@code SetMark} the mark is
     * set where they stand instead.
     */
    public static final class Recall {

        @Nullable protected String mark;
        @Nullable protected Boolean setMark;
        @Nullable protected Boolean inCombat;

        public static final BuilderCodec<Recall> CODEC = BuilderCodec.builder(Recall.class, Recall::new)
                .appendInherited(new KeyedCodec<>("Mark", Codec.STRING, false),
                        (o, v) -> o.mark = v, o -> o.mark, (o, p) -> o.mark = p.mark)
                .documentation("A mark of the holder's own, by id, any case: they are recalled to it, or with "
                        + "SetMark it is set where they stand. Unauthored: to their bed, else the world's spawn.")
                .add()
                .appendInherited(new KeyedCodec<>("SetMark", Codec.BOOLEAN, false),
                        (o, v) -> o.setMark = v, o -> o.setMark, (o, p) -> o.setMark = p.setMark)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: mark where the holder stands as Mark instead of recalling them. False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("InCombat", Codec.BOOLEAN, false),
                        (o, v) -> o.inCombat = v, o -> o.inCombat, (o, p) -> o.inCombat = p.inCombat)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a recall goes even while the holder fights. False when unauthored: it is "
                        + "refused then.").add()
                .build();

        public Recall() {
        }

        @Nullable
        public String mark() {
            return mark == null || mark.isBlank() ? null : mark.trim();
        }

        public boolean setMark() {
            return Boolean.TRUE.equals(setMark);
        }

        public boolean inCombat() {
            return Boolean.TRUE.equals(inCombat);
        }
    }

    /**
     * The TakeHeld group: some of the stack in a player holder's hand taken ({@code HeldTakes}), {@code Count} of it
     * (1 to {@link #MAX_COUNT}), all or nothing, and only while the hand still holds the item the moment saw, so a
     * hotbar turned in between takes nothing. With {@code Release} the item taken sets free the creature its own spawn
     * step stands up (zc-track's {@code ZigCreatureReleasedEvent} with no body, its role what a {@code Release} proc
     * matches), and an item that stands up none is refused, nothing taken. {@code Then} names a RootInteraction run on
     * the holder only once the take landed: a later entry of the same proc runs whether or not it did, so a pay that
     * must never come without the take rides here.
     */
    public static final class TakeHeld {

        /** The most one take removes, whatever a file writes. */
        public static final int MAX_COUNT = 64;

        @Nullable protected Integer count;
        @Nullable protected Boolean release;
        @Nullable protected String then;

        public static final BuilderCodec<TakeHeld> CODEC = BuilderCodec.builder(TakeHeld.class, TakeHeld::new)
                .appendInherited(new KeyedCodec<>("Count", Codec.INTEGER, false),
                        (o, v) -> o.count = v, o -> o.count, (o, p) -> o.count = p.count)
                .metadata(EditorSchema.defaultValue(1))
                .documentation("How many of the held stack to take, all or nothing (a hand holding fewer gives none), "
                        + "held to 1 to 64. 1 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Release", Codec.BOOLEAN, false),
                        (o, v) -> o.release = v, o -> o.release, (o, p) -> o.release = p.release)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the item taken sets free the creature its own spawn step stands up (a live "
                        + "fish its fish, read off the item's SpawnNPC_Entity variable): the Release moment fires for "
                        + "that role, with no creature born, and an item that stands up none is refused, nothing "
                        + "taken. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Then", Codec.STRING, false),
                        (o, v) -> o.then = v, o -> o.then, (o, p) -> o.then = p.then)
                .metadata(EditorSchema.assetRef(RootInteraction.class))
                .documentation("A RootInteraction run on the holder only once the take landed (a pay, a splash), "
                        + "never when it was refused; one this server lacks refuses the take, and one that cannot "
                        + "start hands what was taken back. None when unauthored.").add()
                .build();

        public TakeHeld() {
        }

        /** How many to take: {@code Count} held to 1 to {@link #MAX_COUNT}, 1 when unwritten. */
        public int count() {
            return count == null ? 1 : Math.max(1, Math.min(MAX_COUNT, count));
        }

        /** Does the item taken set its creature free? False unless {@code Release} is written true. */
        public boolean releases() {
            return Boolean.TRUE.equals(release);
        }

        /** The RootInteraction run once the take landed, or null. */
        @Nullable
        public String then() {
            return then == null || then.isBlank() ? null : then.trim();
        }
    }

    /**
     * The GatherShape group: a Step gather shape run for the holder (zc-world's {@code GatherShapes.runStep}, the
     * {@code ZigGatherShape} step's one run, so every block goes through the engine's break with the holder) at the
     * point a {@link Ground} would go down.
     */
    public static final class GatherShape {

        @Nullable protected String shape;
        @Nullable protected Boolean onSelf;

        public static final BuilderCodec<GatherShape> CODEC = BuilderCodec.builder(GatherShape.class,
                        GatherShape::new)
                .appendInherited(new KeyedCodec<>("Shape", Codec.STRING, false),
                        (o, v) -> o.shape = v, o -> o.shape, (o, p) -> o.shape = p.shape)
                .documentation("The gather shape run, by id (one whose On is Step). Nothing when unauthored.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: it runs at the holder's feet, never at a landing, a blast or a target. False "
                        + "when unauthored.").add()
                .build();

        public GatherShape() {
        }

        /** The shape named, or null. */
        @Nullable
        public String shape() {
            return shape == null || shape.isBlank() ? null : shape.trim();
        }

        public boolean onSelf() {
            return Boolean.TRUE.equals(onSelf);
        }
    }

    /**
     * The Ground group: a ground zone, mine or trap placed for the holder (zc-effects' {@code GroundZones.place}, the
     * {@code ZigPlaceGround} step's one placing, so the zone's own {@code Requires}, {@code Holder}, cap and life all
     * hold), where the projectile of a ProjectileMiss came to rest, else where the blast behind the moment's hit went
     * off, else where the moment's target stands, or the holder with {@code OnSelf}.
     */
    public static final class Ground {

        @Nullable protected String spawner;
        @Nullable protected Boolean onSelf;

        public static final BuilderCodec<Ground> CODEC = BuilderCodec.builder(Ground.class, Ground::new)
                .appendInherited(new KeyedCodec<>("Spawner", Codec.STRING, false),
                        (o, v) -> o.spawner = v, o -> o.spawner, (o, p) -> o.spawner = p.spawner)
                .documentation("The DeployableSpawner placed (Server/DeployableSpawners), by id: usually one whose "
                        + "Config is ZigGround, a ground zone of CommonLib's. Nothing when unauthored.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: it goes down at the holder's feet, never at a landing, a blast or a target. "
                        + "False when unauthored.").add()
                .build();

        public Ground() {
        }

        /** The spawner named, or null. */
        @Nullable
        public String spawner() {
            return spawner == null || spawner.isBlank() ? null : spawner.trim();
        }

        public boolean onSelf() {
            return Boolean.TRUE.equals(onSelf);
        }
    }

    /** A {@code DelayAttack} or {@code Forget} group: how long it lasts. */
    public static final class Lapse {

        /** The seconds unless written. */
        public static final double DEFAULT_SECONDS = 2.0;

        @Nullable protected FactorFormula seconds;

        public static final BuilderCodec<Lapse> CODEC = BuilderCodec.builder(Lapse.class, Lapse::new)
                .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
                .documentation("How long it lasts, a formula (never scaled by the proc's strength). 2 when "
                        + "unauthored.").add()
                .build();

        public Lapse() {
        }

        @Nullable
        public FactorFormula seconds() {
            return seconds;
        }
    }

    /** The TakeShare group: the share of a coming hit the holder takes on themselves. */
    public static final class TakeShare {

        @Nullable protected FactorFormula share;

        public static final BuilderCodec<TakeShare> CODEC = BuilderCodec.builder(TakeShare.class, TakeShare::new)
                .appendInherited(new KeyedCodec<>("Share", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.share = v, o -> o.share, (o, p) -> o.share = p.share)
                .documentation("The share of the coming hit the holder takes, a formula (0.1 is a tenth), never "
                        + "past 1 and never scaled by the proc's strength. Nothing when unauthored.").add()
                .build();

        public TakeShare() {
        }

        @Nullable
        public FactorFormula share() {
            return share;
        }
    }

    /**
     * The RerollBonus group: on a block broken or a harvest, the bonus rows that answer it rolled again, each through
     * its own {@code Requires} and chance, {@code Times} more times ({@code Groups} keeps it to rows of those bonus
     * groups). A count, never scaled by the proc's strength.
     */
    public static final class RerollBonus {

        /** How many more rolls unless written. */
        public static final double DEFAULT_TIMES = 1.0;

        /** The most rolls one entry adds, whatever Times says. */
        public static final int TIMES_CAP = 10;

        @Nullable protected FactorFormula times;
        @Nullable protected String[] groups;

        public static final BuilderCodec<RerollBonus> CODEC = BuilderCodec.builder(RerollBonus.class,
                        RerollBonus::new)
                .appendInherited(new KeyedCodec<>("Times", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.times = v, o -> o.times, (o, p) -> o.times = p.times)
                .documentation("How many more times the rows roll, a formula (a talent's rank adds one), rounded "
                        + "down, never past 10. 1 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Groups", Codec.STRING_ARRAY, false),
                        (o, v) -> o.groups = v, o -> o.groups, (o, p) -> o.groups = p.groups)
                .documentation("Bonus row groups (a row's Group) whose rows roll again, any case. Every row that "
                        + "answers the moment when unauthored.").add()
                .build();

        public RerollBonus() {
        }

        @Nullable
        public FactorFormula times() {
            return times;
        }

        @Nonnull
        public List<String> groups() {
            return trimmed(groups);
        }
    }

    /**
     * The ItemCare group, for ItemWore and HandEmptied: what is done to the slot the moment names. {@code Hold} keeps a
     * piece that broke at a few points of durability (at most once a day per piece with {@code Daily}); {@code Refill}
     * fills the slot from the holder's bag with the next stack like the one it held (with {@code Kind} one of its kind,
     * with {@code Family} one of its family; {@code Blocks} for a stack of blocks alone), only while the piece has at
     * most {@code AtOrBelow} percent of its durability left (0: once it broke), and only with a piece that holds more.
     * A hold runs before a refill in one entry. Never scaled by the proc's strength.
     */
    public static final class ItemCare {

        @Nullable protected Hold hold;
        @Nullable protected Refill refill;

        public static final BuilderCodec<ItemCare> CODEC = BuilderCodec.builder(ItemCare.class, ItemCare::new)
                .appendInherited(new KeyedCodec<>("Hold", Hold.CODEC, false),
                        (o, v) -> o.hold = v, o -> o.hold, (o, p) -> o.hold = p.hold)
                .documentation("Keep a piece that broke at a few points of durability. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Refill", Refill.CODEC, false),
                        (o, v) -> o.refill = v, o -> o.refill, (o, p) -> o.refill = p.refill)
                .documentation("Fill the slot from the holder's bag with the next stack like it. None when "
                        + "unauthored.").add()
                .build();

        public ItemCare() {
        }

        @Nullable
        public Hold hold() {
            return hold;
        }

        @Nullable
        public Refill refill() {
            return refill;
        }

        public boolean isEmpty() {
            return hold == null && refill == null;
        }
    }

    /**
     * The Notify group: what the holder alone is told. {@code Sound} plays to them alone, where they stand (so it is
     * heard however far the moment's place is); {@code Compass} stands a mark on their compass and
     * map at the moment's place for {@code Seconds} (CommonLib's personal map marks, one per place, a later notice at
     * the same place keeping it up), only on a moment about a place. Nothing anyone else sees or hears.
     */
    public static final class Notify {

        /** How long a compass mark stands unless written, in seconds. */
        public static final double DEFAULT_SECONDS = 30.0;

        @Nullable protected String sound;
        @Nullable protected SenseAsset.Compass compass;
        @Nullable protected Double seconds;

        public static final BuilderCodec<Notify> CODEC = BuilderCodec.builder(Notify.class, Notify::new)
                .appendInherited(new KeyedCodec<>("Sound", Codec.STRING, false),
                        (o, v) -> o.sound = v, o -> o.sound, (o, p) -> o.sound = p.sound)
                .metadata(EditorSchema.assetRef(SoundEvent.class))
                .documentation("A sound event played to the holder alone (a chime). Silent when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Compass", SenseAsset.Compass.CODEC, false),
                        (o, v) -> o.compass = v, o -> o.compass, (o, p) -> o.compass = p.compass)
                .documentation("A mark on the holder's compass and map at the moment's place (its Title a lang key, "
                        + "its Icon the client's map picture). None when unauthored, or on a moment about no place.")
                .add()
                .appendInherited(new KeyedCodec<>("Seconds", Codec.DOUBLE, false),
                        (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
                .metadata(EditorSchema.defaultValue(DEFAULT_SECONDS))
                .documentation("How long the compass mark stands, in seconds. 30 when unauthored.").add()
                .build();

        public Notify() {
        }

        @Nullable
        public String sound() {
            return sound == null || sound.isBlank() ? null : sound.trim();
        }

        @Nullable
        public SenseAsset.Compass compass() {
            return compass;
        }

        public double seconds() {
            return seconds == null || !Double.isFinite(seconds) || seconds <= 0.0 ? DEFAULT_SECONDS : seconds;
        }

        public boolean isEmpty() {
            return sound() == null && compass == null;
        }
    }

    /** ItemCare's Hold: the points a piece that broke is held at, and whether each piece is held once a day. */
    public static final class Hold {

        @Nullable protected FactorFormula points;
        @Nullable protected Boolean daily;

        public static final BuilderCodec<Hold> CODEC = BuilderCodec.builder(Hold.class, Hold::new)
                .appendInherited(new KeyedCodec<>("Points", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.points = v, o -> o.points, (o, p) -> o.points = p.points)
                .documentation("The durability points the piece is held at, a formula, at least 1, never past its "
                        + "maximum. 1 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Daily", Codec.BOOLEAN, false),
                        (o, v) -> o.daily = v, o -> o.daily, (o, p) -> o.daily = p.daily)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: each piece is held at most once a day (UTC), the day stamped on the piece. "
                        + "False when unauthored: every time it breaks.").add()
                .build();

        public Hold() {
        }

        @Nullable
        public FactorFormula points() {
            return points;
        }

        public boolean daily() {
            return Boolean.TRUE.equals(daily);
        }
    }

    /** ItemCare's Refill: what a stack must be to fill the slot, and when the slot is filled. */
    public static final class Refill {

        @Nullable protected Boolean kind;
        @Nullable protected Boolean family;
        @Nullable protected Boolean blocks;
        @Nullable protected FactorFormula atOrBelow;

        public static final BuilderCodec<Refill> CODEC = BuilderCodec.builder(Refill.class, Refill::new)
                .appendInherited(new KeyedCodec<>("Kind", Codec.BOOLEAN, false),
                        (o, v) -> o.kind = v, o -> o.kind, (o, p) -> o.kind = p.kind)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: with none of the same item, any of its kind serves (its Parent line ends at the "
                        + "same template: any pickaxe for a pickaxe). False when unauthored: the same item only.").add()
                .appendInherited(new KeyedCodec<>("Family", Codec.BOOLEAN, false),
                        (o, v) -> o.family = v, o -> o.family, (o, p) -> o.family = p.family)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: with none of the same item, any sharing one of its resource types serves (any "
                        + "wood's planks for planks). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Blocks", Codec.BOOLEAN, false),
                        (o, v) -> o.blocks = v, o -> o.blocks, (o, p) -> o.blocks = p.blocks)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: only a stack of blocks (an item that places one) is refilled. False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("AtOrBelow", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.atOrBelow = v, o -> o.atOrBelow, (o, p) -> o.atOrBelow = p.atOrBelow)
                .documentation("On ItemWore: refill only once the piece has at most this percent of its durability "
                        + "left, a formula (0: once it broke), and only with a piece that holds more. 0 when "
                        + "unauthored. HandEmptied ignores it.").add()
                .build();

        public Refill() {
        }

        public boolean kind() {
            return Boolean.TRUE.equals(kind);
        }

        public boolean family() {
            return Boolean.TRUE.equals(family);
        }

        public boolean blocks() {
            return Boolean.TRUE.equals(blocks);
        }

        @Nullable
        public FactorFormula atOrBelow() {
            return atOrBelow;
        }
    }

    /**
     * The Catch group: the target creature taken as the item that spawns it (a fish as its fish item, read off each
     * item's own spawn interaction), handed to the holder as a pickup goes. Nothing else to set: which creatures count
     * is the proc's {@code Target} conditions (an NPC group), how often its {@code Chance}.
     */
    public static final class Catch {

        @Nullable protected Boolean remove;

        public static final BuilderCodec<Catch> CODEC = BuilderCodec.builder(Catch.class, Catch::new)
                .appendInherited(new KeyedCodec<>("Remove", Codec.BOOLEAN, false),
                        (o, v) -> o.remove = v, o -> o.remove, (o, p) -> o.remove = p.remove)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("True: a living creature caught leaves the world (it is in the holder's bag now). "
                        + "False: it stays where it is, and the holder gets one of its item besides. True when "
                        + "unauthored.").add()
                .build();

        public Catch() {
        }

        /** Does a living creature caught leave the world? True unless {@code Remove} is written false. */
        public boolean removes() {
            return remove == null || remove;
        }
    }

    /**
     * The Strike group: a hit the holder deals the target, through the engine's own damage as the holder's hit, marked
     * a proc's own so no proc or counter answers it: {@code Amount}, times the moment's amount when {@code ByAmount}
     * (a Kill's overkill, a hit's damage), times the proc's strength unless {@code Scaled} says not, of {@code Cause}'s
     * damage type. It spares nothing a plain hit would not: the target's armor, resistances and invulnerability all
     * apply, and a strike on the holder themselves is never dealt.
     */
    public static final class Strike {

        /** The damage type a strike deals when it writes none and its moment carries no hit. */
        public static final String DEFAULT_CAUSE = DamageCauseIds.PHYSICAL;

        @Nullable protected FactorFormula amount;
        @Nullable protected String amountKey;
        @Nullable protected Boolean byAmount;
        @Nullable protected String cause;
        @Nullable protected Boolean scaled;

        public static final BuilderCodec<Strike> CODEC = BuilderCodec.builder(Strike.class, Strike::new)
                .appendInherited(new KeyedCodec<>("Amount", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.amount = v, o -> o.amount, (o, p) -> o.amount = p.amount)
                .documentation("The damage dealt, a formula, times the proc's strength unless Scaled says not. "
                        + "Nothing when unauthored.").add()
                .appendInherited(new KeyedCodec<>("AmountKey", Codec.STRING, false),
                        (o, v) -> o.amountKey = v, o -> o.amountKey, (o, p) -> o.amountKey = p.amountKey)
                .documentation(AMOUNT_KEY).add()
                .appendInherited(new KeyedCodec<>("ByAmount", Codec.BOOLEAN, false),
                        (o, v) -> o.byAmount = v, o -> o.byAmount, (o, p) -> o.byAmount = p.byAmount)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Amount is multiplied by the moment's amount (a Kill's overkill, the damage of a "
                        + "hit dealt), so 1 deals all of it. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Cause", Codec.STRING, false),
                        (o, v) -> o.cause = v, o -> o.cause, (o, p) -> o.cause = p.cause)
                .metadata(EditorSchema.assetRef(DamageCause.class))
                .documentation("The damage type dealt, a damage cause id. The moment's own hit's type when "
                        + "unauthored, else Physical.").add()
                .appendInherited(new KeyedCodec<>("Scaled", Codec.BOOLEAN, false),
                        (o, v) -> o.scaled = v, o -> o.scaled, (o, p) -> o.scaled = p.scaled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False: the damage is never multiplied by the proc's strength. True when "
                        + "unauthored.").add()
                .build();

        public Strike() {
        }

        @Nullable
        public FactorFormula amount() {
            return amount;
        }

        public boolean byAmount() {
            return Boolean.TRUE.equals(byAmount);
        }

        /** The damage type as written, or null when unauthored or blank. */
        @Nullable
        public String cause() {
            return cause == null || cause.isBlank() ? null : cause.trim();
        }

        public boolean scaled() {
            return scaled == null || scaled;
        }
    }

    /**
     * The Reflect group: a projectile's coming hit on the holder turned back at its shooter. The shooter takes
     * {@code Share} of the hit (times the proc's strength), of its own damage type, as a hit of the holder's that no
     * proc answers; with {@code Stop} the coming hit is stopped. A hit no projectile dealt, or one whose shooter is
     * gone, is left alone.
     */
    public static final class Reflect {

        @Nullable protected FactorFormula share;
        @Nullable protected Boolean stop;

        public static final BuilderCodec<Reflect> CODEC = BuilderCodec.builder(Reflect.class, Reflect::new)
                .appendInherited(new KeyedCodec<>("Share", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.share = v, o -> o.share, (o, p) -> o.share = p.share)
                .documentation("The share of the hit dealt back to the shooter, a formula (1: all of it), times the "
                        + "proc's strength. 1 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Stop", Codec.BOOLEAN, false),
                        (o, v) -> o.stop = v, o -> o.stop, (o, p) -> o.stop = p.stop)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("True: the coming hit is stopped (the projectile turned away). False: it still lands, "
                        + "and its shooter takes the share as well. True when unauthored.").add()
                .build();

        public Reflect() {
        }

        @Nullable
        public FactorFormula share() {
            return share;
        }

        public boolean stop() {
            return stop == null || stop;
        }
    }

    /** The Heal group: health given through CommonLib's one heal, the holder its giver. */
    public static final class Heal {

        @Nullable protected FactorFormula amount;
        @Nullable protected String amountKey;
        @Nullable protected Boolean byAmount;
        @Nullable protected Boolean onSelf;
        @Nullable protected Boolean scaled;

        public static final BuilderCodec<Heal> CODEC = BuilderCodec.builder(Heal.class, Heal::new)
                .appendInherited(new KeyedCodec<>("Amount", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.amount = v, o -> o.amount, (o, p) -> o.amount = p.amount)
                .documentation("The health given, a formula, times the proc's strength unless Scaled says not, then "
                        + "raised by the holder's healing power as every heal they give is. Nothing when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("AmountKey", Codec.STRING, false),
                        (o, v) -> o.amountKey = v, o -> o.amountKey, (o, p) -> o.amountKey = p.amountKey)
                .documentation(AMOUNT_KEY).add()
                .appendInherited(new KeyedCodec<>("ByAmount", Codec.BOOLEAN, false),
                        (o, v) -> o.byAmount = v, o -> o.byAmount, (o, p) -> o.byAmount = p.byAmount)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Amount is multiplied by the moment's amount (the damage of a hit dealt), so "
                        + "0.25 heals a quarter of it. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: heal the holder. False: heal the moment's target (with an Area of Allies, each "
                        + "ally reached). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Scaled", Codec.BOOLEAN, false),
                        (o, v) -> o.scaled = v, o -> o.scaled, (o, p) -> o.scaled = p.scaled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False: the amount is never multiplied by the proc's strength. True when "
                        + "unauthored.").add()
                .build();

        public Heal() {
        }

        @Nullable
        public FactorFormula amount() {
            return amount;
        }

        public boolean byAmount() {
            return Boolean.TRUE.equals(byAmount);
        }

        public boolean onSelf() {
            return Boolean.TRUE.equals(onSelf);
        }

        public boolean scaled() {
            return scaled == null || scaled;
        }
    }

    /**
     * The Soak group: what a coming hit loses before it lands on the one it would strike (the holder on HitIncoming,
     * the ally on AllyHitIncoming). Its {@code Share} comes off first (out of {@code Onto} when that is written), then
     * the hit is lowered so it leaves them at least {@code Leave} health and {@code LeavePercent} of their maximum
     * (a hit that cannot leave them that much is stopped and the rest healed up to it). A hit lowered to nothing is
     * stopped. Never scaled by the proc's strength.
     */
    public static final class Soak {

        @Nullable protected FactorFormula share;
        @Nullable protected String onto;
        @Nullable protected FactorFormula perPoint;
        @Nullable protected FactorFormula leave;
        @Nullable protected FactorFormula leavePercent;

        public static final BuilderCodec<Soak> CODEC = BuilderCodec.builder(Soak.class, Soak::new)
                .appendInherited(new KeyedCodec<>("Share", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.share = v, o -> o.share, (o, p) -> o.share = p.share)
                .documentation("The share of the hit taken off, a formula held to [0, 1] (1: the whole hit, which "
                        + "stops it). Nothing taken off when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Onto", Codec.STRING, false),
                        (o, v) -> o.onto = v, o -> o.onto, (o, p) -> o.onto = p.onto)
                .metadata(EditorSchema.assetRef(EntityStatType.class))
                .documentation("A native stat of the one struck (Mana) that pays for the Share instead of their "
                        + "health, PerPoint of it for each point of damage taken off, and only as much as it holds. "
                        + "The Share simply comes off when unauthored.").add()
                .appendInherited(new KeyedCodec<>("PerPoint", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.perPoint = v, o -> o.perPoint, (o, p) -> o.perPoint = p.perPoint)
                .documentation("How much of the Onto stat one point of damage taken off costs, a formula. 1 when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Leave", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.leave = v, o -> o.leave, (o, p) -> o.leave = p.leave)
                .documentation("The least health the hit leaves the one struck with, a formula (1: they are left "
                        + "standing). Not asked when unauthored.").add()
                .appendInherited(new KeyedCodec<>("LeavePercent", FactorFormula.codec(EditorDataSets.FACTORS),
                                false),
                        (o, v) -> o.leavePercent = v, o -> o.leavePercent, (o, p) -> o.leavePercent = p.leavePercent)
                .documentation("The least share of their maximum health the hit leaves the one struck with, a "
                        + "percent, a formula. Not asked when unauthored.").add()
                .build();

        public Soak() {
        }

        @Nullable
        public FactorFormula share() {
            return share;
        }

        @Nullable
        public String onto() {
            return onto == null || onto.isBlank() ? null : onto.trim();
        }

        @Nullable
        public FactorFormula perPoint() {
            return perPoint;
        }

        @Nullable
        public FactorFormula leave() {
            return leave;
        }

        @Nullable
        public FactorFormula leavePercent() {
            return leavePercent;
        }

        /** Does it ask nothing at all? */
        public boolean isEmpty() {
            return share == null && leave == null && leavePercent == null;
        }
    }

    /**
     * The GuardCost group: on Blocked, the share of a block's stamina cost the holder's guard is spared; on GuardHit,
     * the share more the foe's guard pays for the holder's blocked hit.
     */
    public static final class GuardCost {

        /** The most a Raise adds, as a share of the guard's own cost (3: four times the drain). */
        public static final double MAX_RAISE = 3.0;

        @Nullable protected FactorFormula cut;
        @Nullable protected FactorFormula raise;

        public static final BuilderCodec<GuardCost> CODEC = BuilderCodec.builder(GuardCost.class, GuardCost::new)
                .appendInherited(new KeyedCodec<>("Cut", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.cut = v, o -> o.cut, (o, p) -> o.cut = p.cut)
                .documentation("For Blocked: the share of the block's stamina cost taken off, a formula held to "
                        + "[0, 1] (1: the block costs nothing, so it can never break the guard). Never scaled by the "
                        + "proc's strength. 1 when unauthored and no Raise is written.").add()
                .appendInherited(new KeyedCodec<>("Raise", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.raise = v, o -> o.raise, (o, p) -> o.raise = p.raise)
                .documentation("For GuardHit: the share more stamina the foe's guard pays for the holder's blocked "
                        + "hit, a formula held to [0, 3] (0.1: a tenth more, so it breaks sooner). Never scaled by the "
                        + "proc's strength. Nothing when unauthored.").add()
                .build();

        public GuardCost() {
        }

        @Nullable
        public FactorFormula cut() {
            return cut;
        }

        @Nullable
        public FactorFormula raise() {
            return raise;
        }
    }

    /** The Area group: every foe or ally in reach of the holder or of the moment's target. */
    public static final class Area {

        /** The radius in blocks unless written. */
        public static final double DEFAULT_RADIUS = 4.0;

        /** How many it reaches unless written. */
        public static final int DEFAULT_MAX = 8;

        /** The most it ever reaches, whatever {@code Max} says. */
        public static final int MAX_CAP = 32;

        /** The farthest it ever reaches, in blocks, whatever {@code Radius} says. */
        public static final double RADIUS_CAP = 64.0;

        /** An arc that leaves no side out. */
        public static final double ARC_FULL = 360.0;

        @Nullable protected Double radius;
        @Nullable protected String around;
        @Nullable protected Integer max;
        @Nullable protected Boolean allies;
        @Nullable protected Boolean skipTarget;
        @Nullable protected Condition[] conditions;
        @Nullable protected Double arc;
        @Nullable protected Boolean mostHurt;
        @Nullable protected Boolean creatures;
        @Nullable protected Boolean owned;
        @Nullable protected Boolean tamed;
        @Nullable protected Boolean friends;
        @Nullable protected Boolean nearestFirst;

        public static final BuilderCodec<Area> CODEC = BuilderCodec.builder(Area.class, Area::new)
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far, in blocks, from the centre, never past 64. 4 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Around", Codec.STRING, false),
                        (o, v) -> o.around = v, o -> o.around, (o, p) -> o.around = p.around)
                .metadata(EditorSchema.oneOfDocumented(
                        "Holder", "Centred on the holder",
                        "Target", "Centred on the moment's target (the foe struck, the one slain); a moment with "
                                + "none reaches no one"))
                .documentation("Where the reach is centred. Holder when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Max", Codec.INTEGER, false),
                        (o, v) -> o.max = v, o -> o.max, (o, p) -> o.max = p.max)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_MAX))
                .documentation("The most it reaches, nearest the centre first, never past 32. 8 when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Allies", Codec.BOOLEAN, false),
                        (o, v) -> o.allies = v, o -> o.allies, (o, p) -> o.allies = p.allies)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the holder's allies instead of their foes: the members of their party, or "
                        + "with no party every other player while the world's PvP is off. The holder is never one "
                        + "(OnSelf reaches them). False when unauthored: every foe hostile to the holder or locked "
                        + "on them.").add()
                .appendInherited(new KeyedCodec<>("SkipTarget", Codec.BOOLEAN, false),
                        (o, v) -> o.skipTarget = v, o -> o.skipTarget, (o, p) -> o.skipTarget = p.skipTarget)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the moment's own target is left out (a splash onto the others). False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Conditions",
                                new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                        (o, v) -> o.conditions = v, o -> o.conditions, (o, p) -> o.conditions = p.conditions)
                .documentation("Entity conditions each one reached must meet. To keep out a foe a talent's control "
                        + "never lands on by its rules, ask ZigControl with the Kind and ByTalent true; to keep "
                        + "bosses and elites out whatever their rules, ZigBossOrElite with Inverse true. None when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Arc", Codec.DOUBLE, false),
                        (o, v) -> o.arc = v, o -> o.arc, (o, p) -> o.arc = p.arc)
                .metadata(EditorSchema.defaultValue(ARC_FULL))
                .documentation("Only those ahead of the holder, within this many degrees across of where they look, "
                        + "level with the ground (120 is a wide cone in front). Every side when unauthored or 360 "
                        + "and more.").add()
                .appendInherited(new KeyedCodec<>("MostHurt", Codec.BOOLEAN, false),
                        (o, v) -> o.mostHurt = v, o -> o.mostHurt, (o, p) -> o.mostHurt = p.mostHurt)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("With Allies or Friends: only the hurt ones (below full health), the most hurt first (the "
                        + "lowest share of health left, the nearer on a tie), so a Max of 1 heals whoever needs it "
                        + "most. Read with Allies or Friends alone. False when unauthored: the nearest first.").add()
                .appendInherited(new KeyedCodec<>("Creatures", Codec.BOOLEAN, false),
                        (o, v) -> o.creatures = v, o -> o.creatures, (o, p) -> o.creatures = p.creatures)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: every creature in reach, whatever it thinks of the holder (a passive animal, "
                        + "a fish, a critter as well as a foe), never a player; narrow it with Conditions (an NPC "
                        + "group). Read only when Allies is not true. False when unauthored: foes only.").add()
                .appendInherited(new KeyedCodec<>("Owned", Codec.BOOLEAN, false),
                        (o, v) -> o.owned = v, o -> o.owned, (o, p) -> o.owned = p.owned)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the creatures that act for the holder (their companions, summons and the "
                        + "animals they tamed) instead of their foes. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Tamed", Codec.BOOLEAN, false),
                        (o, v) -> o.tamed = v, o -> o.tamed, (o, p) -> o.tamed = p.tamed)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the tamed creatures, anyone's (the Zig_Tamed NPC group, and every creature some "
                        + "player owns), the holder's own first, instead of their foes. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Friends", Codec.BOOLEAN, false),
                        (o, v) -> o.friends = v, o -> o.friends, (o, p) -> o.friends = p.friends)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the holder's friends and no one else: their allies (the party, else other "
                        + "players while PvP is off) and the creatures that act for the holder or for an ally "
                        + "(companions, summons, tamed animals). A wild animal, an enemy player and the pet of a "
                        + "player who is no ally stay out: with PvP on, one outside the party; with PvP off every "
                        + "player is an ally, so every player's pet is in. Stands in place of foes. False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("NearestFirst", Codec.BOOLEAN, false),
                        (o, v) -> o.nearestFirst = v, o -> o.nearestFirst, (o, p) -> o.nearestFirst = p.nearestFirst)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("With Friends: one list nearest the centre first, players and creatures together, "
                        + "so a Max of 1 takes the nearest of them (a heal for \"the nearest hurt friend\"). "
                        + "False when unauthored: the holder's own creatures first, then allies, then an ally's "
                        + "creatures.").add()
                .build();

        public Area() {
        }

        /** Does it reach the hurt allies alone, the most hurt first ({@code Allies} with {@code MostHurt})? */
        public boolean mostHurt() {
            return Boolean.TRUE.equals(mostHurt);
        }

        /** Is {@code MostHurt} written true on a reach of foes, where it reads nothing? */
        public boolean mostHurtOnFoes() {
            return mostHurt() && !allies() && !friends();
        }

        /** Does it reach every creature, not only foes (read only when {@link #allies()} is false)? */
        public boolean creatures() {
            return Boolean.TRUE.equals(creatures);
        }

        public boolean owned() {
            return Boolean.TRUE.equals(owned);
        }

        public boolean tamed() {
            return Boolean.TRUE.equals(tamed);
        }

        /** Does it reach the holder's friends: allies and the creatures acting for the holder or an ally? */
        public boolean friends() {
            return Boolean.TRUE.equals(friends);
        }

        /** With {@code Friends}: is the whole reach one list nearest the centre first? */
        public boolean nearestFirst() {
            return Boolean.TRUE.equals(nearestFirst);
        }

        /** Does it reach someone other than the holder's foes (allies, owned or tamed creatures, friends)? */
        public boolean friendly() {
            return allies() || owned() || tamed() || friends();
        }

        /** The arc ahead in degrees, held to (0, 360]; 360 reaches every side. */
        public double arc() {
            return arc == null || !Double.isFinite(arc) || arc <= 0.0 ? ARC_FULL : Math.min(ARC_FULL, arc);
        }

        /** Does it reach only those ahead of the holder? */
        public boolean ahead() {
            return arc() < ARC_FULL;
        }

        /** The reach in blocks, held to [0, {@value #RADIUS_CAP}]. */
        public double radius() {
            return radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS
                    : Math.max(0.0, Math.min(RADIUS_CAP, radius));
        }

        /** Is {@code Radius} written past {@value #RADIUS_CAP}, so it is held there? */
        public boolean radiusPastCap() {
            return radius != null && Double.isFinite(radius) && radius > RADIUS_CAP;
        }

        /** Is the reach centred on the moment's target (else on the holder)? */
        public boolean aroundTarget() {
            return around != null && around.trim().equalsIgnoreCase("Target");
        }

        @Nullable
        public String rawAround() {
            return around;
        }

        /** Is {@code Around} written as neither Holder nor Target? */
        public boolean aroundUnknown() {
            return around != null && !around.isBlank() && !around.trim().equalsIgnoreCase("Target")
                    && !around.trim().equalsIgnoreCase("Holder");
        }

        public int max() {
            int wanted = max == null ? DEFAULT_MAX : max;
            return Math.max(0, Math.min(MAX_CAP, wanted));
        }

        public boolean allies() {
            return Boolean.TRUE.equals(allies);
        }

        public boolean skipTarget() {
            return Boolean.TRUE.equals(skipTarget);
        }

        @Nonnull
        public Condition[] conditions() {
            return conditions == null ? new Condition[0] : conditions;
        }
    }

    /**
     * The Push group: a speed added to the target (or the holder), braked the way the game brakes a weapon hit's
     * knockback, so its Force means what a knockback's Force means in the game's files. On flat ground a creature of
     * knockback scale 1 slides about 0.29 blocks for each block a second past 3, and about 0.1 more as it stops (5.5
     * about 1 block, 9 about 2, 12.5 about 3); a little Up adds the ground it covers in the air, where it is braked
     * far less.
     */
    public static final class Push {

        @Nullable protected FactorFormula force;
        @Nullable protected FactorFormula up;
        @Nullable protected Boolean onSelf;
        @Nullable protected Boolean aim;
        @Nullable protected String origin;
        @Nullable protected Double delay;

        public static final BuilderCodec<Push> CODEC = BuilderCodec.builder(Push.class, Push::new)
                .appendInherited(new KeyedCodec<>("Force", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.force = v, o -> o.force, (o, p) -> o.force = p.force)
                .documentation("The speed added along the ground, away from the holder, in blocks a second, a "
                        + "formula; negative pulls toward them. It is braked as a weapon hit's knockback is (the "
                        + "game's own settings), so on flat ground 5.5 slides a creature about 1 block, 9 about 2 and "
                        + "12.5 about 3. Not scaled by the proc's strength. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Up", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.up = v, o -> o.up, (o, p) -> o.up = p.up)
                .documentation("The speed added upward, in blocks a second, a formula (10 throws a creature about 2 "
                        + "blocks up). None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the holder moves instead, away from the moment's target (a leap back). False "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Aim", Codec.BOOLEAN, false),
                        (o, v) -> o.aim = v, o -> o.aim, (o, p) -> o.aim = p.aim)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Force runs along the way the holder looks (level with the ground) instead of "
                        + "away from the other one: with OnSelf the holder is carried forward, else the target is "
                        + "carried the way the holder looks. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Origin", Codec.STRING, false),
                        (o, v) -> o.origin = v, o -> o.origin, (o, p) -> o.origin = p.origin)
                .metadata(EditorSchema.oneOf("Holder", "Blast"))
                .documentation("Where the target is pushed away from: Holder (the holder, the default) or Blast (the "
                        + "point the blast behind the moment's hit went off, a bomb's burst; the holder when the "
                        + "hit is no blast).").add()
                .appendInherited(new KeyedCodec<>("Delay", Codec.DOUBLE, false),
                        (o, v) -> o.delay = v, o -> o.delay, (o, p) -> o.delay = p.delay)
                .documentation("Seconds to wait before the push is added (at most 2), so a knockback the hit's own "
                        + "explosion put on the target, which sets its velocity a tick later, has been applied "
                        + "first and does not wipe it. The direction is read when the proc runs. No wait when "
                        + "unauthored.").add()
                .build();

        public Push() {
        }

        /** Is the push away from the blast the moment's hit came from, rather than from the holder? */
        public boolean fromBlast() {
            return "Blast".equalsIgnoreCase(origin == null ? "" : origin.trim());
        }

        /** The wait in milliseconds before the push is added, 0 for none, at most two seconds. */
        public long delayMs() {
            return delay == null || !(delay > 0.0) ? 0L : Math.min(2000L, Math.round(delay * 1000.0));
        }

        /** Does Force run along the holder's look instead of away from the other one? */
        public boolean aim() {
            return Boolean.TRUE.equals(aim);
        }

        @Nullable
        public FactorFormula force() {
            return force;
        }

        @Nullable
        public FactorFormula up() {
            return up;
        }

        public boolean onSelf() {
            return Boolean.TRUE.equals(onSelf);
        }
    }

    /** The Taunt group. */
    public static final class Taunt {

        /** The seconds unless written. */
        public static final double DEFAULT_SECONDS = 3.0;

        @Nullable protected FactorFormula seconds;

        public static final BuilderCodec<Taunt> CODEC = BuilderCodec.builder(Taunt.class, Taunt::new)
                .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
                .documentation("How long the creature goes after the holder, a formula; when it ends, it lets go "
                        + "if it is still on the holder. 3 when unauthored.").add()
                .build();

        public Taunt() {
        }

        @Nullable
        public FactorFormula seconds() {
            return seconds;
        }
    }

    /**
     * The ReturnThrown group: for ProjectileMiss, the holder gets back one of the item the projectile was thrown from,
     * the stack as it left their hand (its durability and metadata kept), {@code Delay} seconds after it landed, the
     * projectile still lying there taken out of the world as it comes back: into their
     * inventory the way a picked-up item goes, with the game's own pickup notice, and at their feet when it is full.
     * Only what the throw spent comes back (a throw that keeps its item in hand gives nothing), never sooner than half
     * a second after the miss. Nothing comes back to a holder who died, left or changed worlds before the wait ends,
     * and nothing for a projectile that came from no held item.
     */
    public static final class ReturnThrown {

        @Nullable protected FactorFormula delay;

        public static final BuilderCodec<ReturnThrown> CODEC = BuilderCodec.builder(ReturnThrown.class,
                        ReturnThrown::new)
                .appendInherited(new KeyedCodec<>("Delay", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.delay = v, o -> o.delay, (o, p) -> o.delay = p.delay)
                .documentation("The seconds from the landing before the item comes back, a formula, never under "
                        + "half a second (the throw's own spend lands just after it). Half a second when unauthored.")
                .add()
                .build();

        public ReturnThrown() {
        }

        @Nullable
        public FactorFormula delay() {
            return delay;
        }
    }

    /**
     * The GiveBack group: the holder gets back one of what the throw behind the moment's projectile spent, read off a
     * hit, a crit, a hit taken or blocked (the moment's own hit), a kill (its killing blow, a blast included) or a miss:
     * the item thrown from their hand when the throw took it (a bomb, a spear, its durability and metadata kept), else
     * what their launcher loaded from elsewhere in the bag (the arrow a bow's draw took), once per projectile, never
     * sooner than half a second after the moment ({@code Delay}, so the throw's own spend is in), into their inventory
     * the way a picked-up item goes, with the game's own pickup notice, at their feet when it is full; on a miss the
     * projectile still lying where it landed is taken out of the world. A projectile no throw of the holder's spent on
     * (a creature's arrow, a shot in creative) hands back {@code Item} when written, else nothing. Nothing comes back
     * to a holder who died, left or changed worlds before the wait ends.
     */
    public static final class GiveBack {

        @Nullable protected FactorFormula delay;
        @Nullable protected String item;
        @Nullable protected Boolean always;

        public static final BuilderCodec<GiveBack> CODEC = BuilderCodec.builder(GiveBack.class, GiveBack::new)
                .appendInherited(new KeyedCodec<>("Delay", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.delay = v, o -> o.delay, (o, p) -> o.delay = p.delay)
                .documentation("The seconds from the moment before the item comes back, a formula, never under half "
                        + "a second (a throw's own spend lands just after it). Half a second when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Item", Codec.STRING, false),
                        (o, v) -> o.item = v, o -> o.item, (o, p) -> o.item = p.item)
                .metadata(EditorSchema.assetRef(Item.class))
                .documentation("An item id handed back, one of it, for a projectile no throw of the holder's spent on "
                        + "(a creature's arrow caught on a shield). Nothing then when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Always", Codec.BOOLEAN, false),
                        (o, v) -> o.always = v, o -> o.always, (o, p) -> o.always = p.always)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Item is handed back for any hit or kill of the holder's whose throw spent "
                        + "nothing, not only one a projectile dealt (a ray, a spell that fires no arrow). False when "
                        + "unauthored.").add()
                .build();

        public GiveBack() {
        }

        /** Is the fallback Item handed back for a hit no projectile dealt too? */
        public boolean always() {
            return Boolean.TRUE.equals(always);
        }

        @Nullable
        public FactorFormula delay() {
            return delay;
        }

        @Nullable
        public String item() {
            return item == null || item.isBlank() ? null : item.trim();
        }
    }

    /**
     * The DropLoot group: a loot table rolled for the holder (their gates and factors, the table's own odds), what it
     * gives dropped on the ground as one pile: where the projectile of a ProjectileMiss landed, else where the
     * moment's target stands, or the holder with {@code OnSelf}. A moment with nowhere to drop it drops nothing.
     */
    public static final class DropLoot {

        @Nullable protected LootRef loot;
        @Nullable protected Boolean onSelf;

        public static final BuilderCodec<DropLoot> CODEC = BuilderCodec.builder(DropLoot.class, DropLoot::new)
                .appendInherited(new KeyedCodec<>("Loot", LootRef.CODEC, false),
                        (o, v) -> o.loot = v, o -> o.loot, (o, p) -> o.loot = p.loot)
                .documentation("What is rolled: loot table ids (Lootables) and inline Rolls, as everywhere a loot "
                        + "reference is written. Nothing drops when unauthored.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: it drops at the holder's feet, never at a landing or a target. False when "
                        + "unauthored.").add()
                .build();

        public DropLoot() {
        }

        @Nullable
        public LootRef loot() {
            return loot;
        }

        public boolean onSelf() {
            return Boolean.TRUE.equals(onSelf);
        }
    }

    /** The ApplyEffect group. */
    public static final class ApplyEffect {

        @Nullable protected String effect;
        @Nullable protected String effectKey;
        @Nullable protected Boolean onSelf;
        @Nullable protected FactorFormula duration;
        @Nullable protected String durationKey;
        @Nullable protected String overlap;
        @Nullable protected FactorFormula damageMultiplier;
        @Nullable protected Control control;

        public static final BuilderCodec<ApplyEffect> CODEC = BuilderCodec.builder(ApplyEffect.class, ApplyEffect::new)
                .appendInherited(new KeyedCodec<>("Effect", Codec.STRING, false),
                        (o, v) -> o.effect = v, o -> o.effect, (o, p) -> o.effect = p.effect)
                .metadata(EditorSchema.assetRef(EntityEffect.class))
                .documentation("The native effect to put on, by id.").add()
                .appendInherited(new KeyedCodec<>("EffectKey", Codec.STRING, false),
                        (o, v) -> o.effectKey = v, o -> o.effectKey, (o, p) -> o.effectKey = p.effectKey)
                .documentation("The lang key a talent's page reads each change this effect makes to its wearer under, "
                        + "by the effect's own file: {0} the amount, {1} the stat's name, {2} the stat's own line. "
                        + "Write it on a hidden effect that is how the talent works (a landing that hits harder), and "
                        + "say what it is for. When unauthored, an effect a player perceives reads as what it does to "
                        + "who wears it, and a hidden one has no line.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: on the holder. False: on the moment's target. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Duration", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.duration = v, o -> o.duration, (o, p) -> o.duration = p.duration)
                .documentation("Seconds it lasts, a formula. The effect's own Duration when unauthored.").add()
                .appendInherited(new KeyedCodec<>("DurationKey", Codec.STRING, false),
                        (o, v) -> o.durationKey = v, o -> o.durationKey, (o, p) -> o.durationKey = p.durationKey)
                .documentation("The lang key a talent's page reads Duration under, its {0} the seconds: write it on a "
                        + "hidden mark whose time is the player's to act in (\"You have 3 seconds to use it\"), or "
                        + "where the plain line would say too little. When unauthored, an effect a player perceives "
                        + "reads as how long it lasts, and a hidden mark has no line.").add()
                .appendInherited(new KeyedCodec<>("Overlap", Codec.STRING, false),
                        (o, v) -> o.overlap = v, o -> o.overlap, (o, p) -> o.overlap = p.overlap)
                .metadata(EditorSchema.oneOfDocumented(
                        "Overwrite", "A second apply restarts its time",
                        "Extend", "A second apply adds its time",
                        "Ignore", "A second apply does nothing while it lasts"))
                .documentation("What a second apply does while the effect is still on. The effect's own "
                        + "OverlapBehavior when unauthored.").add()
                .appendInherited(new KeyedCodec<>("DamageMultiplier", FactorFormula.codec(EditorDataSets.FACTORS),
                                false),
                        (o, v) -> o.damageMultiplier = v, o -> o.damageMultiplier,
                        (o, p) -> o.damageMultiplier = p.damageMultiplier)
                .documentation("What this application's damage is multiplied by (an effect with a "
                        + "DamageCalculator), a formula, times the proc's strength. 1 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Control", Control.CODEC, false),
                        (o, v) -> o.control = v, o -> o.control, (o, p) -> o.control = p.control)
                .documentation("This step's own word over how its control lands. Every effect whose families name a "
                        + "kind of control (Stunned is a Stun, Rooted a Hold, Slowed a Slow) lands on a foe through the "
                        + "one landing whether or not this is written: a foe whose rules refuse the kind is passed "
                        + "over (asked as a talent's unless SpareBossOrElite or the entry's ByTalent says it is the "
                        + "move's own), and so is an immune one where the kind says so; it lasts less the more "
                        + "Immunity the target already carries and each landing adds Immunity where the kind says so "
                        + "(Diminish and Ramp override it); and a boss or an elite takes it with no owner, so nothing "
                        + "the holder's stats add to an effect's length reaches one. Written on an effect of no kind, "
                        + "it lands that one the same way. It changes nothing on the holder (OnSelf) or a timeless "
                        + "effect.").add()
                .build();

        public ApplyEffect() {
        }

        /** The Control group, or null for a plain effect. */
        @Nullable
        public Control control() {
            return control;
        }

        @Nullable
        public String effect() {
            return effect == null || effect.isBlank() ? null : effect.trim();
        }

        public boolean onSelf() {
            return Boolean.TRUE.equals(onSelf);
        }

        @Nullable
        public FactorFormula duration() {
            return duration;
        }

        /** The lang key a page reads the duration under, or null for the usual line. */
        @Nullable
        public String durationKey() {
            return durationKey == null || durationKey.isBlank() ? null : durationKey.trim();
        }

        /** The overlap as written, or null when unauthored or unknown. */
        @Nullable
        public OverlapBehavior overlap() {
            return overlapOf(overlap);
        }

        @Nullable
        public String rawOverlap() {
            return overlap;
        }

        @Nullable
        public FactorFormula damageMultiplier() {
            return damageMultiplier;
        }
    }

    /**
     * An ApplyEffect's Control group: this step's own word over how its control lands (zc-effects' one landing,
     * {@code ControlLanding}), each leaf overriding the kind's own rule (the Control Kinds screen) only where written.
     * Never scaled by the proc's strength.
     */
    public static final class Control {

        @Nullable protected Double ramp;
        @Nullable protected Boolean diminish;
        @Nullable protected Boolean spareBossOrElite;
        @Nullable protected Boolean perHit;

        public static final BuilderCodec<Control> CODEC = BuilderCodec.builder(Control.class, Control::new)
                .appendInherited(new KeyedCodec<>("Ramp", Codec.DOUBLE, false),
                        (o, v) -> o.ramp = v, o -> o.ramp, (o, p) -> o.ramp = p.ramp)
                .documentation("The Immunity each landing adds to the target (the stat's Max, 100, puts the game's "
                        + "Immune on for a while); 0 adds none. The kind's own when unauthored (the Control Kinds "
                        + "screen: Stun, Hold and Slow build immunity as shipped).").add()
                .appendInherited(new KeyedCodec<>("Diminish", Codec.BOOLEAN, false),
                        (o, v) -> o.diminish = v, o -> o.diminish, (o, p) -> o.diminish = p.diminish)
                .documentation("True: the effect lasts its time times 1 less the share of Immunity the target "
                        + "already carries, so it is shorter each time on a foe held again soon. False: its full "
                        + "time. The kind's own when unauthored (shorter on repeat for Stun, Hold and Slow as "
                        + "shipped).").add()
                .appendInherited(new KeyedCodec<>("PerHit", Codec.BOOLEAN, false),
                        (o, v) -> o.perHit = v, o -> o.perHit, (o, p) -> o.perHit = p.perHit)
                .documentation("True: the control lands hit by hit or beat by beat, so it adds its kind's "
                        + "PerHitRampAmount (the Control Kinds screen: a Slow adds less than a stun) where the kind "
                        + "writes one. False: it lands once per move and adds the kind's usual amount. When "
                        + "unauthored, true for a proc that fires on a hit (any trigger that carries a hit), "
                        + "false for the rest. Write it only for a beat that is no hit (an effect running out "
                        + "every second).").add()
                .appendInherited(new KeyedCodec<>("SpareBossOrElite", Codec.BOOLEAN, false),
                        (o, v) -> o.spareBossOrElite = v, o -> o.spareBossOrElite,
                        (o, p) -> o.spareBossOrElite = p.spareBossOrElite)
                .documentation("True: the control is a talent's, which a boss or an elite takes only where its rules "
                        + "let every one of its kind land (a window, a phase), so the effect never holds one back "
                        + "otherwise while the rest of the action still lands on it. False: an ability's own, which "
                        + "one takes with no owner unless its rules shrug the kind. The entry's ByTalent when "
                        + "unauthored, true unless written false.").add()
                .build();

        public Control() {
        }

        /** {@code SpareBossOrElite} as written, or null for the entry's {@code ByTalent}. */
        @Nullable
        public Boolean writtenSpareBossOrElite() {
            return spareBossOrElite;
        }

        /** {@code PerHit} as written, or null for the trigger's own (a hit moment lands hit by hit). */
        @Nullable
        public Boolean writtenPerHit() {
            return perHit;
        }

        /** {@code Ramp} as written (never below 0), or null for the kind's own. */
        @Nullable
        public Double writtenRamp() {
            return ramp == null || !Double.isFinite(ramp) ? null : Math.max(0.0, ramp);
        }

        /** {@code Diminish} as written, or null for the kind's own. */
        @Nullable
        public Boolean writtenDiminish() {
            return diminish;
        }
    }

    /** The RemoveEffect group. */
    public static final class RemoveEffect {

        @Nullable protected String[] effects;
        @Nullable protected String[] families;
        @Nullable protected Boolean onSelf;
        @Nullable protected Integer count;

        public static final BuilderCodec<RemoveEffect> CODEC = BuilderCodec.builder(RemoveEffect.class,
                        RemoveEffect::new)
                .appendInherited(new KeyedCodec<>("Effects", Codec.STRING_ARRAY, false),
                        (o, v) -> o.effects = v, o -> o.effects, (o, p) -> o.effects = p.effects)
                .metadata(EditorSchema.assetRef(EntityEffect.class))
                .documentation("Native effects to take off, by id.").add()
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("Effect families (Server/ZiggfreedCommon/EffectFamilies: Burning, Poisoned, "
                        + "Slowed) whose effects come off.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: from the holder. False: from the moment's target. False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Count", Codec.INTEGER, false),
                        (o, v) -> o.count = v, o -> o.count, (o, p) -> o.count = p.count)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("How many matching effects come off; 0 for every one. 1 when unauthored.").add()
                .build();

        public RemoveEffect() {
        }

        @Nonnull
        public List<String> effects() {
            return trimmed(effects);
        }

        @Nonnull
        public List<String> families() {
            return trimmed(families);
        }

        public boolean onSelf() {
            return Boolean.TRUE.equals(onSelf);
        }

        /** How many come off, 0 for every one. */
        public int count() {
            return count == null ? 1 : Math.max(0, count);
        }
    }

    /** The ChangeStat group. */
    public static final class ChangeStat {

        @Nullable protected String stat;
        @Nullable protected FactorFormula amount;
        @Nullable protected String amountKey;
        @Nullable protected Boolean onSelf;
        @Nullable protected Boolean scaled;
        @Nullable protected Boolean byCost;
        @Nullable protected Boolean byAmount;

        public static final BuilderCodec<ChangeStat> CODEC = BuilderCodec.builder(ChangeStat.class, ChangeStat::new)
                .appendInherited(new KeyedCodec<>("Stat", Codec.STRING, false),
                        (o, v) -> o.stat = v, o -> o.stat, (o, p) -> o.stat = p.stat)
                .metadata(EditorSchema.assetRef(EntityStatType.class))
                .documentation("The native stat whose current value moves, by id (Stamina, Mana).").add()
                .appendInherited(new KeyedCodec<>("Amount", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.amount = v, o -> o.amount, (o, p) -> o.amount = p.amount)
                .documentation("What is added, a formula, times the proc's strength unless Scaled says not; "
                        + "negative takes away.").add()
                .appendInherited(new KeyedCodec<>("AmountKey", Codec.STRING, false),
                        (o, v) -> o.amountKey = v, o -> o.amountKey, (o, p) -> o.amountKey = p.amountKey)
                .documentation(AMOUNT_KEY + " Its {1} is the stat's name.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the holder's stat. False: the target's. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Scaled", Codec.BOOLEAN, false),
                        (o, v) -> o.scaled = v, o -> o.scaled, (o, p) -> o.scaled = p.scaled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False: the amount is never multiplied by the proc's strength. Write it on a refund "
                        + "that gives back a cost (a dodge's stamina), so gear raising ProcStrength never pays back "
                        + "more than was spent. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("ByCost", Codec.BOOLEAN, false),
                        (o, v) -> o.byCost = v, o -> o.byCost, (o, p) -> o.byCost = p.byCost)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Amount is multiplied by what the moment cost the holder from this Stat (on "
                        + "Blocked, the stamina their guard pays for the block; on a mod's own Cast or Dodge, what it "
                        + "spent from the pool it names; 0 when another pool paid), so 0.5 is half of it. False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("ByAmount", Codec.BOOLEAN, false),
                        (o, v) -> o.byAmount = v, o -> o.byAmount, (o, p) -> o.byAmount = p.byAmount)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Amount is multiplied by the moment's amount (the damage of a hit dealt or "
                        + "coming), so -0.25 takes a quarter of it. False when unauthored.").add()
                .build();

        public ChangeStat() {
        }

        /** Is the amount multiplied by the moment's cost? */
        public boolean byCost() {
            return Boolean.TRUE.equals(byCost);
        }

        /** Is the amount multiplied by the moment's amount? */
        public boolean byAmount() {
            return Boolean.TRUE.equals(byAmount);
        }

        /** Is the amount multiplied by the proc's strength? True unless written false. */
        public boolean scaled() {
            return scaled == null || scaled;
        }

        @Nullable
        public String stat() {
            return stat == null || stat.isBlank() ? null : stat.trim();
        }

        @Nullable
        public FactorFormula amount() {
            return amount;
        }

        public boolean onSelf() {
            return Boolean.TRUE.equals(onSelf);
        }
    }

    /** The Counter group. */
    public static final class CounterChange {

        @Nullable protected String of;
        @Nullable protected FactorFormula add;
        @Nullable protected String addKey;
        @Nullable protected Boolean byAmount;
        @Nullable protected Boolean byCost;
        @Nullable protected FactorFormula consume;
        @Nullable protected Boolean clear;

        public static final BuilderCodec<CounterChange> CODEC = BuilderCodec.builder(CounterChange.class,
                        CounterChange::new)
                .appendInherited(new KeyedCodec<>("Of", Codec.STRING, false),
                        (o, v) -> o.of = v, o -> o.of, (o, p) -> o.of = p.of)
                .documentation("The counter, by its file's id (Server/ZiggfreedCommon/Counters).").add()
                .appendInherited(new KeyedCodec<>("Add", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.add = v, o -> o.add, (o, p) -> o.add = p.add)
                .documentation("Stacks added, a formula, up to the counter's Size. Never scaled by the proc's "
                        + "strength: a stored share of a hit takes it where it is spent. Nothing added when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("AddKey", Codec.STRING, false),
                        (o, v) -> o.addKey = v, o -> o.addKey, (o, p) -> o.addKey = p.addKey)
                .documentation("The lang key a talent's page reads Add under, its {0} the stacks added (a key ending "
                        + ".percent reads a share as a percent): write it where the counter only carries a share of "
                        + "a hit to the action that spends it, and say what that action does with it (\"Strikes "
                        + "again for 25% of the hit\"). When unauthored, a counter whose stacks give something reads "
                        + "as stacks added, and any other has no line.").add()
                .appendInherited(new KeyedCodec<>("ByAmount", Codec.BOOLEAN, false),
                        (o, v) -> o.byAmount = v, o -> o.byAmount, (o, p) -> o.byAmount = p.byAmount)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Add is multiplied by the moment's amount (the damage of a hit dealt or "
                        + "taken), so 0.25 stores a quarter of it. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("ByCost", Codec.BOOLEAN, false),
                        (o, v) -> o.byCost = v, o -> o.byCost, (o, p) -> o.byCost = p.byCost)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: Add is multiplied by the stamina the moment cost the holder (a block's, or what "
                        + "a mod's own cast or dodge spent from stamina; 0 when another pool paid), so 1 keeps that "
                        + "stamina for a later moment to give back. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Consume", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.consume = v, o -> o.consume, (o, p) -> o.consume = p.consume)
                .documentation("Stacks taken away, a formula. Nothing taken when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Clear", Codec.BOOLEAN, false),
                        (o, v) -> o.clear = v, o -> o.clear, (o, p) -> o.clear = p.clear)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: every stack goes, after Add and Consume. False when unauthored.").add()
                .build();

        public CounterChange() {
        }

        @Nullable
        public String of() {
            return of == null || of.isBlank() ? null : of.trim();
        }

        @Nullable
        public FactorFormula add() {
            return add;
        }

        public boolean byAmount() {
            return Boolean.TRUE.equals(byAmount);
        }

        /** Is Add multiplied by the moment's cost? */
        public boolean byCost() {
            return Boolean.TRUE.equals(byCost);
        }

        @Nullable
        public FactorFormula consume() {
            return consume;
        }

        public boolean clear() {
            return Boolean.TRUE.equals(clear);
        }
    }

    /** The RunInteraction group. */
    public static final class RunInteraction {

        @Nullable protected String interaction;
        @Nullable protected Boolean onSelf;

        public static final BuilderCodec<RunInteraction> CODEC = BuilderCodec.builder(RunInteraction.class,
                        RunInteraction::new)
                .appendInherited(new KeyedCodec<>("Interaction", Codec.STRING, false),
                        (o, v) -> o.interaction = v, o -> o.interaction, (o, p) -> o.interaction = p.interaction)
                .metadata(EditorSchema.assetRef(RootInteraction.class))
                .documentation("The RootInteraction to run, by id.").add()
                .appendInherited(new KeyedCodec<>("OnSelf", Codec.BOOLEAN, false),
                        (o, v) -> o.onSelf = v, o -> o.onSelf, (o, p) -> o.onSelf = p.onSelf)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("True: it runs on the holder, the moment's target as its target entity. False: it "
                        + "runs on the target, the holder as its target entity. True when unauthored.").add()
                .build();

        public RunInteraction() {
        }

        @Nullable
        public String interaction() {
            return interaction == null || interaction.isBlank() ? null : interaction.trim();
        }

        public boolean onSelf() {
            return onSelf == null || onSelf;
        }
    }

    /** The overlap {@code raw} names (any case), or null when blank or unknown. */
    @Nullable
    static OverlapBehavior overlapOf(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String folded = raw.trim().toUpperCase(Locale.ROOT);
        for (OverlapBehavior behavior : OverlapBehavior.values()) {
            if (behavior.name().equals(folded)) {
                return behavior;
            }
        }
        return null;
    }

    @Nonnull
    static List<String> trimmed(@Nullable String[] values) {
        List<String> out = new ArrayList<>();
        if (values != null) {
            for (String value : values) {
                if (value != null && !value.isBlank() && !out.contains(value.trim())) {
                    out.add(value.trim());
                }
            }
        }
        return out;
    }
}
