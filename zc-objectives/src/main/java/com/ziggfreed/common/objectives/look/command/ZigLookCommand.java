package com.ziggfreed.common.objectives.look.command;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.command.AbstractTargetPlayerCommand;
import com.ziggfreed.common.entity.title.ZigTitleComponent;
import com.ziggfreed.common.objectives.look.LookConfig;
import com.ziggfreed.common.objectives.look.LookUnlocks;
import com.ziggfreed.common.util.Internal;

/**
 * {@code /ziglook} - the admin surface for a player's looks, through the one write path the {@code Look} reward kind
 * pays through ({@link LookUnlocks}).
 *
 * <pre>
 * /ziglook grant  --player=&lt;name&gt; --look=&lt;id&gt;   give a player a look
 * /ziglook revoke --player=&lt;name&gt; --look=&lt;id&gt;   take a look away from a player (and off them)
 * /ziglook list  [--player=&lt;name&gt;]               the looks a player owns, as ids, the worn one marked
 * </pre>
 *
 * <p>Arguments bind by NAME. A verb defaults to the sender when {@code --player} is left out, and needs the player
 * ONLINE: their looks live on their own entity, so an offline edit has nowhere to land (a reward owed to somebody
 * offline rides the consumer's retry queue as the {@code grant} line above). No permission check is written here: the
 * engine derives {@code ziggfreed.ziggfreedcommon.command.ziglook.<verb>}, which nobody holds until a server grants it,
 * and the console holds everything. Every line is a key of {@code ziggfreedcommon.look.command.lang}
 * ({@link LookCommandMessages}). A player chooses which look they wear in the title picker.
 */
@Internal
public final class ZigLookCommand extends AbstractCommandCollection {

    public ZigLookCommand() {
        super(LookCommandLine.FAMILY, LookCommandMessages.desc("family"));
        addSubCommand(new Grant());
        addSubCommand(new Revoke());
        addSubCommand(new ListLooks());
    }

    /** The family's fill of the shared target-player walk: the resolved online player's three handles. */
    abstract static class LookTargetCommand extends AbstractTargetPlayerCommand<LookTargetCommand.Target> {

        /** The player a verb was pointed at, resolved on their own world thread. */
        record Target(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                @Nonnull PlayerRef playerRef) {

            /** The name the answers speak, which is DATA and never translated. */
            @Nonnull
            String name() {
                return playerRef.getUsername();
            }
        }

        LookTargetCommand(@Nonnull String verb) {
            super(verb, LookCommandMessages.desc(verb), LookCommandMessages.desc("arg.player"),
                    LookCommandMessages::refused);
        }

        @Override
        @Nonnull
        protected Target buildTarget(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                @Nonnull PlayerRef playerRef) {
            return new Target(store, ref, playerRef);
        }

        /** Declare the {@code --look} argument on a verb that takes one. */
        @Nonnull
        protected OptionalArg<String> lookArg() {
            return withOptionalArg(LookCommandLine.ARG_LOOK, LookCommandMessages.desc("arg.look"), ArgTypes.STRING);
        }

        /** The lower-cased look {@code arg} names, or null after saying nothing was named or the id is unusable. */
        @Nullable
        protected static String lookId(@Nonnull CommandContext ctx, @Nonnull OptionalArg<String> arg) {
            String raw = arg.provided(ctx) ? arg.get(ctx) : null;
            if (raw == null || raw.isBlank()) {
                LookCommandMessages.refused(ctx, "look.needed");
                return null;
            }
            String id = raw.trim();
            if (ZigTitleComponent.usesReservedDelimiter(id)) {
                LookCommandMessages.refused(ctx, "look.refused", id);
                return null;
            }
            return id.toLowerCase(Locale.ROOT);
        }
    }

    /** {@code grant --player=<name> --look=<id>}: an id no file defines is given anyway, with a warning. */
    static final class Grant extends LookTargetCommand {

        private final OptionalArg<String> lookArg;

        Grant() {
            super(LookCommandLine.GRANT);
            this.lookArg = lookArg();
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Target target) {
            String id = lookId(ctx, lookArg);
            if (id == null) {
                return;
            }
            if (LookConfig.getInstance().resolve(id) == null) {
                LookCommandMessages.warned(ctx, "grant.unknown", id);
            }
            switch (LookUnlocks.unlock(target.store(), target.ref(), target.playerRef(), id)) {
                case UNLOCKED -> LookCommandMessages.done(ctx, "grant.done", target.name(), id);
                case ALREADY_UNLOCKED -> LookCommandMessages.detail(ctx, "grant.already", target.name(), id);
                case NO_RECORD -> LookCommandMessages.refused(ctx, "player.no_record", target.name());
                default -> LookCommandMessages.refused(ctx, "look.refused", id);
            }
        }
    }

    /** {@code revoke --player=<name> --look=<id>}: says whether they owned it. */
    static final class Revoke extends LookTargetCommand {

        private final OptionalArg<String> lookArg;

        Revoke() {
            super(LookCommandLine.REVOKE);
            this.lookArg = lookArg();
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Target target) {
            String id = lookId(ctx, lookArg);
            if (id == null) {
                return;
            }
            switch (LookUnlocks.revoke(target.store(), target.ref(), target.playerRef(), id)) {
                case REVOKED -> LookCommandMessages.done(ctx, "revoke.done", target.name(), id);
                case NOT_UNLOCKED -> LookCommandMessages.detail(ctx, "revoke.absent", target.name(), id);
                case NO_RECORD -> LookCommandMessages.refused(ctx, "player.no_record", target.name());
                default -> LookCommandMessages.refused(ctx, "look.refused", id);
            }
        }
    }

    /** {@code list [--player=<name>]}: every look the player owns, sorted, as ids, the worn one marked. */
    static final class ListLooks extends LookTargetCommand {

        ListLooks() {
            super(LookCommandLine.LIST);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Target target) {
            List<String> ids = LookUnlocks.owned(target.store(), target.ref());
            if (ids.isEmpty()) {
                LookCommandMessages.detail(ctx, "list.none", target.name());
                return;
            }
            String worn = LookUnlocks.worn(target.store(), target.ref());
            LookCommandMessages.heading(ctx, "list.header", target.name(), ids.size());
            for (String id : ids) {
                LookCommandMessages.detail(ctx, id.equals(worn) ? "list.row_worn" : "list.row", id);
            }
        }
    }
}
