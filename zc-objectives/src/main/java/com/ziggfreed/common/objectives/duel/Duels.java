package com.ziggfreed.common.objectives.duel;

import java.awt.Color;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.player.AddPlayerToWorldEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.instance.hub.ZigHubWorldGenProvider;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.WorldSelector;

/**
 * The one keeper of duels ({@link DuelAsset}): a challenge waits {@value #CHALLENGE_SECONDS} seconds for the one
 * challenged to accept; a duel (a bout) then runs between its two fighters until the finishing blow leaves one at
 * the kind's {@code Leave} health ({@link #finish}), one yields, they stand further apart than its {@code Reach} or
 * in two worlds, its {@code Seconds} run out, its file is switched off, or one leaves the server. A player is in at
 * most one bout and holds at most one challenge at a time.
 *
 * <p>While a bout runs, zc-entity's {@code PvpLetThrough} asks {@link #allows} of each hit between two players, so
 * the fighters' hits on each other go through where the world's PvP is off, each while its attacker meets the
 * kind's {@code Attacker} conditions; where PvP is on their hits go through anyway, and the finishing blow still
 * ends the bout at {@code Leave}. Every end is noticed where it can be: a hit, a command, a disconnect.
 *
 * <p>Nothing is saved: a restart ends every bout. Both maps are concurrent, since a command answers on the target's
 * world thread and a hit on the fighters' own.
 */
public final class Duels {

    /** How long a challenge waits. */
    static final long CHALLENGE_SECONDS = 30L;

    /** The key family every line here resolves under. */
    static final String PREFIX = "ziggfreedcommon.duel.";

    private static final Color SAID = new Color(0xE8C66A);

    /** A challenge waiting on the one challenged. */
    record Challenge(@Nonnull UUID challenger, @Nonnull UUID target, @Nonnull String kind, long expiresAt) {
    }

    /** A duel running between two fighters. */
    record Bout(@Nonnull UUID first, @Nonnull UUID second, @Nonnull String kind, long endsAt) {
        @Nonnull
        UUID other(@Nonnull UUID me) {
            return me.equals(first) ? second : first;
        }
    }

    /** What a challenge answered. */
    public enum Sent { SENT, SELF, NO_KIND, UNKNOWN_KIND, YOU_BUSY, TARGET_BUSY, TOO_FAR, IN_HUB }

    /** What an accept answered. */
    public enum Accepted { STARTED, NONE, EXPIRED, BUSY, TOO_FAR, GONE, IN_HUB }

    /** Why a bout ended. */
    enum Ended { WON, YIELDED, APART, TIME, LEFT, OFF, HUB }

    /** Waiting challenges, by the one challenged. */
    private static final Map<UUID, Challenge> CHALLENGES = new ConcurrentHashMap<>();

    /** Running bouts, under each of their two fighters. */
    private static final Map<UUID, Bout> BOUTS = new ConcurrentHashMap<>();

    /**
     * The worlds nothing is fought in (the Forgotten Temple and the temple hub copy built on its gameplay config,
     * where every creature and every block is protected): by authored gameplay config, the one way the family names
     * a world by what it runs, beside the hub's own world generator.
     */
    private static final WorldSelector NO_FIGHT_WORLDS = WorldSelector.of(null,
            new String[] {"ForgottenTemple", "ZiggfreedCommon_Hub"}, null);

    private Duels() {
    }

    /** Is {@code world} the Forgotten Temple or the temple hub, where nothing is fought (no duel starts or goes on)? */
    public static boolean inHub(@Nullable World world) {
        return world != null && (ZigHubWorldGenProvider.of(world) != null || NO_FIGHT_WORLDS.match(world) != null);
    }

    /** A player was added to a world: a bout that walks into the hub ends as a draw. */
    static void onWorldEnter(@Nonnull AddPlayerToWorldEvent event) {
        try {
            if (BOUTS.isEmpty() || !inHub(event.getWorld())) {
                return;
            }
            PlayerRef player = event.getHolder().getComponent(PlayerRef.getComponentType());
            UUID id = player == null ? null : player.getUuid();
            Bout bout = id == null ? null : BOUTS.get(id);
            if (bout != null) {
                end(bout, Ended.HUB, null);
            }
            if (id != null) {
                CHALLENGES.remove(id);
                CHALLENGES.values().removeIf(challenge -> challenge.challenger().equals(id));
            }
        } catch (Throwable t) {
            SafeLog.warn("[duel] a duel could not be ended at the hub: " + t.getMessage());
        }
    }

    /** Is the player with {@code id} fighting a bout now? */
    public static boolean fighting(@Nonnull UUID id) {
        return BOUTS.containsKey(id);
    }

    /**
     * Is the player with {@code id} in a bout that can still go on: one is held for them, its time is not out and its
     * kind is still on? The fight the combat reading counts ({@code CombatState.countsAsFight}): a bout whose time ran
     * out, or whose kind was switched off, with no hit since to end it, holds nobody in combat. Fighters who walked
     * apart with no hit since stay held at most until the bout's time runs out (its kind's {@code Seconds}), since
     * that needs both of them in hand to ask. Reads only; the held bout is ended where it always was.
     */
    public static boolean inLiveBout(@Nonnull UUID id) {
        Bout bout = BOUTS.get(id);
        if (bout == null || System.currentTimeMillis() > bout.endsAt()) {
            return false;
        }
        DuelAsset kind = DuelConfig.getInstance().resolve(bout.kind());
        return kind != null && kind.isEnabled();
    }

    /** The switched-on kinds the player at {@code ref} may challenge with, in id order. World thread. */
    @Nonnull
    static List<DuelAsset> kindsFor(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        List<DuelAsset> out = new ArrayList<>();
        GateQuery query = GateQuery.builder().context(FactorContext.about(store, ref)).build();
        for (DuelAsset kind : DuelConfig.getInstance().all().values()) {
            if (kind != null && kind.isEnabled() && StoreGates.passes(kind.liveRequires(), query)) {
                out.add(kind);
            }
        }
        out.sort(Comparator.comparing(kind -> kind.getId().toLowerCase(Locale.ROOT)));
        return out;
    }

    /**
     * The player at {@code challengerRef} challenges the one at {@code targetRef} (both in {@code store}) to the kind
     * named {@code kindId}, else to the first kind they may use. Tells both players when it is sent. World thread.
     */
    @Nonnull
    public static Sent challenge(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> challengerRef,
            @Nonnull PlayerRef challenger, @Nonnull Ref<EntityStore> targetRef, @Nonnull PlayerRef target,
            @Nullable String kindId) {
        UUID from = challenger.getUuid();
        UUID to = target.getUuid();
        if (from.equals(to)) {
            return Sent.SELF;
        }
        if (inHub(store.getExternalData().getWorld())) {
            return Sent.IN_HUB;
        }
        List<DuelAsset> kinds = kindsFor(store, challengerRef);
        DuelAsset kind = null;
        if (kindId != null && !kindId.isBlank()) {
            for (DuelAsset one : kinds) {
                if (one.getId().equalsIgnoreCase(kindId.trim())) {
                    kind = one;
                }
            }
            if (kind == null) {
                return Sent.UNKNOWN_KIND;
            }
        } else if (!kinds.isEmpty()) {
            kind = kinds.get(0);
        }
        if (kind == null) {
            return Sent.NO_KIND;
        }
        if (fighting(from)) {
            return Sent.YOU_BUSY;
        }
        if (fighting(to)) {
            return Sent.TARGET_BUSY;
        }
        if (apart(store, challengerRef, targetRef, kind.reach())) {
            return Sent.TOO_FAR;
        }
        CHALLENGES.put(to, new Challenge(from, to, kind.getId(), System.currentTimeMillis()
                + CHALLENGE_SECONDS * 1000L));
        say(challenger, "challenge.sent", target.getUsername(), kindName(kind), CHALLENGE_SECONDS);
        say(target, "challenge.received", challenger.getUsername(), kindName(kind), CHALLENGE_SECONDS);
        return Sent.SENT;
    }

    /** The player at {@code targetRef} accepts the challenge they hold, starting the bout. World thread. */
    @Nonnull
    public static Accepted accept(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> targetRef,
            @Nonnull PlayerRef target) {
        Challenge challenge = CHALLENGES.remove(target.getUuid());
        if (challenge == null) {
            return Accepted.NONE;
        }
        if (inHub(store.getExternalData().getWorld())) {
            return Accepted.IN_HUB;
        }
        if (System.currentTimeMillis() > challenge.expiresAt()) {
            return Accepted.EXPIRED;
        }
        DuelAsset kind = DuelConfig.getInstance().resolve(challenge.kind());
        PlayerRef challenger = online(challenge.challenger());
        Ref<EntityStore> challengerRef = challenger == null ? null : challenger.getReference();
        if (kind == null || !kind.isEnabled() || challengerRef == null || !challengerRef.isValid()) {
            return Accepted.GONE;
        }
        if (fighting(challenge.challenger()) || fighting(challenge.target())) {
            return Accepted.BUSY;
        }
        if (challengerRef.getStore() != store || apart(store, challengerRef, targetRef, kind.reach())) {
            return Accepted.TOO_FAR;
        }
        Bout bout = new Bout(challenge.challenger(), challenge.target(), kind.getId(),
                System.currentTimeMillis() + (long) (kind.seconds() * 1000.0));
        BOUTS.put(bout.first(), bout);
        BOUTS.put(bout.second(), bout);
        say(challenger, "start", target.getUsername(), kindName(kind));
        say(target, "start", challenger.getUsername(), kindName(kind));
        return Accepted.STARTED;
    }

    /** The player declines the challenge they hold; false when they hold none. */
    public static boolean decline(@Nonnull PlayerRef target) {
        Challenge challenge = CHALLENGES.remove(target.getUuid());
        if (challenge == null) {
            return false;
        }
        say(online(challenge.challenger()), "declined", target.getUsername());
        return true;
    }

    /** The player yields the bout they fight, the other the winner; false when they fight none. */
    public static boolean yield(@Nonnull PlayerRef who) {
        Bout bout = BOUTS.get(who.getUuid());
        if (bout == null) {
            return false;
        }
        end(bout, Ended.YIELDED, bout.other(who.getUuid()));
        return true;
    }

    /**
     * zc-entity's {@code PvpLetThrough} asks this of a player's hit on another while the world's PvP is off: does
     * the hit go through? Only between the two fighters of one running bout, the attacker meeting its kind's
     * {@code Attacker} conditions. A bout found over is ended here. World thread; never throws.
     */
    public static boolean allows(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Ref<EntityStore> victim) {
        if (BOUTS.isEmpty()) {
            return false;
        }
        try {
            Bout bout = boutBetween(accessor, attacker, victim);
            if (bout == null) {
                return false;
            }
            DuelAsset kind = stillOn(accessor, bout, attacker, victim);
            return kind != null && Nearby.allHold(accessor, attacker, kind.attacker(), Instant.now());
        } catch (Throwable t) {
            SafeLog.warn("[duel] a duel hit could not be read: " + t.getMessage());
            return false;
        }
    }

    /**
     * The finishing blow: a hit on {@code victim} from the other fighter of their bout that would take them below
     * the kind's {@code Leave} health leaves them at it instead (a hit lowered to nothing is stopped) and ends the
     * bout, the attacker the winner. Run just before the engine applies the hit. World thread; never throws.
     */
    static void finish(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> victim,
            @Nonnull Damage damage) {
        if (BOUTS.isEmpty() || damage.isCancelled()) {
            return;
        }
        try {
            if (!(damage.getSource() instanceof Damage.EntitySource source)) {
                return;
            }
            Ref<EntityStore> attacker = source.getRef();
            if (attacker == null || !attacker.isValid()) {
                return;
            }
            Bout bout = boutBetween(accessor, attacker, victim);
            DuelAsset kind = bout == null ? null : stillOn(accessor, bout, attacker, victim);
            if (kind == null) {
                return;
            }
            EntityStatMap stats = accessor.getComponent(victim, EntityStatMap.getComponentType());
            EntityStatValue health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            if (health == null) {
                return;
            }
            double room = health.get() - kind.leave();
            if (damage.getAmount() < room) {
                return;
            }
            if (room <= 0.0) {
                damage.setCancelled(true);
            } else {
                damage.setAmount((float) room);
            }
            end(bout, Ended.WON, uuidOf(accessor, attacker));
        } catch (Throwable t) {
            SafeLog.warn("[duel] a finishing blow could not be read: " + t.getMessage());
        }
    }

    /** A player left: their bout ends with no winner and their challenges go. */
    static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            UUID id = player == null ? null : player.getUuid();
            if (id == null) {
                return;
            }
            CHALLENGES.remove(id);
            CHALLENGES.values().removeIf(challenge -> challenge.challenger().equals(id));
            Bout bout = BOUTS.get(id);
            if (bout != null) {
                end(bout, Ended.LEFT, null);
            }
        } catch (Throwable t) {
            SafeLog.warn("[duel] a duel could not be ended at a disconnect: " + t.getMessage());
        }
    }

    /** The bout {@code attacker} and {@code victim} fight each other, or null. */
    @Nullable
    private static Bout boutBetween(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> attacker, @Nonnull Ref<EntityStore> victim) {
        UUID from = uuidOf(accessor, attacker);
        UUID to = uuidOf(accessor, victim);
        if (from == null || to == null) {
            return null;
        }
        Bout bout = BOUTS.get(from);
        return bout != null && bout.other(from).equals(to) ? bout : null;
    }

    /** The bout's kind while it may go on; else the bout is ended here and null comes back. */
    @Nullable
    private static DuelAsset stillOn(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Bout bout,
            @Nonnull Ref<EntityStore> one, @Nonnull Ref<EntityStore> other) {
        DuelAsset kind = DuelConfig.getInstance().resolve(bout.kind());
        if (kind == null || !kind.isEnabled()) {
            end(bout, Ended.OFF, null);
            return null;
        }
        if (System.currentTimeMillis() > bout.endsAt()) {
            end(bout, Ended.TIME, null);
            return null;
        }
        if (inHub(one.getStore().getExternalData().getWorld())) {
            end(bout, Ended.HUB, null);
            return null;
        }
        if (one.getStore() != other.getStore() || apart(accessor, one, other, kind.reach())) {
            end(bout, Ended.APART, null);
            return null;
        }
        return kind;
    }

    /** End {@code bout} for {@code why}, telling both fighters; {@code winner} names who won, when anyone did. */
    private static void end(@Nonnull Bout bout, @Nonnull Ended why, @Nullable UUID winner) {
        boolean removed = BOUTS.remove(bout.first(), bout);
        BOUTS.remove(bout.second(), bout);
        if (!removed) {
            return;
        }
        PlayerRef first = online(bout.first());
        PlayerRef second = online(bout.second());
        tellEnd(first, second, bout.first(), why, winner);
        tellEnd(second, first, bout.second(), why, winner);
    }

    private static void tellEnd(@Nullable PlayerRef to, @Nullable PlayerRef other, @Nonnull UUID self,
            @Nonnull Ended why, @Nullable UUID winner) {
        String name = other == null ? "" : other.getUsername();
        String key = switch (why) {
            case WON -> self.equals(winner) ? "end.won" : "end.lost";
            case YIELDED -> self.equals(winner) ? "end.yielded" : "end.you_yielded";
            case APART -> "end.apart";
            case TIME -> "end.time";
            case LEFT -> "end.left";
            case OFF -> "end.off";
            case HUB -> "end.hub";
        };
        say(to, key, name);
    }

    /** Do the two stand further apart than {@code reach}, or can either not be read? */
    private static boolean apart(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> one,
            @Nonnull Ref<EntityStore> other, double reach) {
        TransformComponent a = accessor.getComponent(one, TransformComponent.getComponentType());
        TransformComponent b = accessor.getComponent(other, TransformComponent.getComponentType());
        if (a == null || b == null || a.getPosition() == null || b.getPosition() == null) {
            return true;
        }
        return a.getPosition().distanceSquared(b.getPosition()) > reach * reach;
    }

    @Nullable
    private static UUID uuidOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        PlayerRef player = accessor.getComponent(ref, PlayerRef.getComponentType());
        return player == null ? null : player.getUuid();
    }

    @Nullable
    private static PlayerRef online(@Nonnull UUID id) {
        try {
            return Universe.get().getPlayer(id);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The kind's name, a nested key: its own {@code Name}, else the library's word. */
    @Nonnull
    private static Message kindName(@Nonnull DuelAsset kind) {
        String key = kind.nameKey();
        return Msg.key(key != null ? key : PREFIX + "kind.default");
    }

    private static void say(@Nullable PlayerRef to, @Nonnull String key, @Nonnull Object... args) {
        if (to == null) {
            return;
        }
        try {
            to.sendMessage(Msg.key(PREFIX + key, args).color(SAID));
        } catch (Throwable t) {
            SafeLog.warn("[duel] a duel line could not be sent: " + t.getMessage());
        }
    }

    /** Forget every challenge and bout (a test). */
    static void clear() {
        CHALLENGES.clear();
        BOUTS.clear();
    }
}
