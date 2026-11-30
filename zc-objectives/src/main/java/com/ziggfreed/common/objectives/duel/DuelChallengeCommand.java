package com.ziggfreed.common.objectives.duel;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.command.AbstractTargetPlayerCommand;

/**
 * {@code challenge --player=<name> [--kind=<duel id>]}: challenge an online player standing near to a duel, the
 * first kind the caller may use unless {@code --kind} names one. A sent challenge is told to both players by
 * {@link Duels}; only a refusal is answered here. Runs on the challenged player's world thread, where the caller
 * must stand too.
 */
final class DuelChallengeCommand extends AbstractTargetPlayerCommand<PlayerRef> {

    private final OptionalArg<String> kindArg;

    DuelChallengeCommand() {
        super("challenge", DuelCommandMessages.desc("challenge"), DuelCommandMessages.desc("arg.player"),
                DuelCommandMessages::refused);
        this.kindArg = withOptionalArg("kind", DuelCommandMessages.desc("arg.kind"), ArgTypes.STRING);
    }

    @Override
    @Nonnull
    protected PlayerRef buildTarget(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef) {
        return playerRef;
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull PlayerRef target) {
        Ref<EntityStore> self = ctx.isPlayer() ? ctx.senderAsPlayerRef() : null;
        if (self == null || !self.isValid()) {
            DuelCommandMessages.refused(ctx, "needs_player");
            return;
        }
        Ref<EntityStore> other = target.getReference();
        if (other == null || !other.isValid() || other.getStore() != self.getStore()) {
            DuelCommandMessages.refused(ctx, "challenge.far", target.getUsername());
            return;
        }
        Store<EntityStore> store = self.getStore();
        PlayerRef challenger = store.getComponent(self, PlayerRef.getComponentType());
        if (challenger == null) {
            DuelCommandMessages.refused(ctx, "needs_player");
            return;
        }
        String kind = kindArg.provided(ctx) ? kindArg.get(ctx) : null;
        String name = target.getUsername();
        switch (Duels.challenge(store, self, challenger, other, target, kind)) {
            case SENT -> {
                // Duels tells both players.
            }
            case SELF -> DuelCommandMessages.refused(ctx, "challenge.self");
            case NO_KIND -> DuelCommandMessages.refused(ctx, "challenge.no_kind");
            case UNKNOWN_KIND -> DuelCommandMessages.refused(ctx, "challenge.unknown_kind", kind == null ? "" : kind);
            case YOU_BUSY -> DuelCommandMessages.refused(ctx, "challenge.you_busy");
            case TARGET_BUSY -> DuelCommandMessages.refused(ctx, "challenge.busy", name);
            case TOO_FAR -> DuelCommandMessages.refused(ctx, "challenge.far", name);
            case IN_HUB -> DuelCommandMessages.refused(ctx, "hub");
        }
    }
}
