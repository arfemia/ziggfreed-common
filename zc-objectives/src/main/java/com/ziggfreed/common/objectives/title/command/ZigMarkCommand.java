package com.ziggfreed.common.objectives.title.command;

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
import com.ziggfreed.common.objectives.title.MarkConfig;
import com.ziggfreed.common.objectives.title.MarkUnlocks;
import com.ziggfreed.common.util.Internal;

/**
 * {@code /zigmark} - the admin surface for a player's marks (the signs beside a name), through the one write path the
 * {@code Mark} reward kind pays through ({@link MarkUnlocks}).
 *
 * <pre>
 * /zigmark grant  --player=&lt;name&gt; --mark=&lt;id&gt;   give a player a mark
 * /zigmark revoke --player=&lt;name&gt; --mark=&lt;id&gt;   take a mark away from a player
 * /zigmark list  [--player=&lt;name&gt;]               the marks a player holds, as ids
 * </pre>
 *
 * <p>Arguments bind by NAME. A verb defaults to the sender when {@code --player} is left out, and needs the player
 * ONLINE: their marks live on their own entity, so an offline edit has nowhere to land (a reward owed to somebody
 * offline rides the consumer's retry queue as the {@code grant} line above). No permission check is written here: the
 * engine derives {@code ziggfreed.ziggfreedcommon.command.zigmark.<verb>}, which nobody holds until a server grants
 * it, and the console holds everything. Every line is a key of {@code ziggfreedcommon.title.command.lang}
 * ({@link TitleCommandMessages}, under {@code mark.}). A player chooses which mark shows in the title picker.
 */
@Internal
public final class ZigMarkCommand extends AbstractCommandCollection {

    public ZigMarkCommand() {
        super(TitleCommandLine.MARK_FAMILY, TitleCommandMessages.desc("mark.family"));
        addSubCommand(new Grant());
        addSubCommand(new Revoke());
        addSubCommand(new ListMarks());
    }

    /** The family's fill of the shared target-player walk: the resolved online player's three handles. */
    abstract static class MarkTargetCommand extends AbstractTargetPlayerCommand<MarkTargetCommand.Target> {

        /** The player a verb was pointed at, resolved on their own world thread. */
        record Target(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                @Nonnull PlayerRef playerRef) {

            /** The name the answers speak, which is DATA and never translated. */
            @Nonnull
            String name() {
                return playerRef.getUsername();
            }
        }

        MarkTargetCommand(@Nonnull String verb) {
            super(verb, TitleCommandMessages.desc("mark." + verb), TitleCommandMessages.desc("mark.arg.player"),
                    (ctx, key, args) -> TitleCommandMessages.refused(ctx, "mark." + key, args));
        }

        @Override
        @Nonnull
        protected Target buildTarget(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                @Nonnull PlayerRef playerRef) {
            return new Target(store, ref, playerRef);
        }

        /** Declare the {@code --mark} argument on a verb that takes one. */
        @Nonnull
        protected OptionalArg<String> markArg() {
            return withOptionalArg(TitleCommandLine.ARG_MARK, TitleCommandMessages.desc("mark.arg.mark"),
                    ArgTypes.STRING);
        }

        /** The lower-cased mark {@code arg} names, or null after saying nothing was named or the id is unusable. */
        @Nullable
        protected static String markId(@Nonnull CommandContext ctx, @Nonnull OptionalArg<String> arg) {
            String raw = arg.provided(ctx) ? arg.get(ctx) : null;
            if (raw == null || raw.isBlank()) {
                TitleCommandMessages.refused(ctx, "mark.needed");
                return null;
            }
            String id = raw.trim();
            if (ZigTitleComponent.usesReservedDelimiter(id)) {
                TitleCommandMessages.refused(ctx, "mark.refused", id);
                return null;
            }
            return id.toLowerCase(Locale.ROOT);
        }
    }

    /** {@code grant --player=<name> --mark=<id>}: an id no file defines is given anyway, with a warning. */
    static final class Grant extends MarkTargetCommand {

        private final OptionalArg<String> markArg;

        Grant() {
            super(TitleCommandLine.GRANT);
            this.markArg = markArg();
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Target target) {
            String id = markId(ctx, markArg);
            if (id == null) {
                return;
            }
            if (MarkConfig.getInstance().resolve(id) == null) {
                TitleCommandMessages.warned(ctx, "mark.grant.unknown", id);
            }
            switch (MarkUnlocks.unlock(target.store(), target.ref(), target.playerRef(), id)) {
                case UNLOCKED -> TitleCommandMessages.done(ctx, "mark.grant.done", target.name(), id);
                case ALREADY_UNLOCKED -> TitleCommandMessages.detail(ctx, "mark.grant.already", target.name(), id);
                case NO_RECORD -> TitleCommandMessages.refused(ctx, "mark.player.no_record", target.name());
                default -> TitleCommandMessages.refused(ctx, "mark.refused", id);
            }
        }
    }

    /** {@code revoke --player=<name> --mark=<id>}: says whether they held it. */
    static final class Revoke extends MarkTargetCommand {

        private final OptionalArg<String> markArg;

        Revoke() {
            super(TitleCommandLine.REVOKE);
            this.markArg = markArg();
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Target target) {
            String id = markId(ctx, markArg);
            if (id == null) {
                return;
            }
            switch (MarkUnlocks.revoke(target.store(), target.ref(), target.playerRef(), id)) {
                case REVOKED -> TitleCommandMessages.done(ctx, "mark.revoke.done", target.name(), id);
                case NOT_UNLOCKED -> TitleCommandMessages.detail(ctx, "mark.revoke.absent", target.name(), id);
                case NO_RECORD -> TitleCommandMessages.refused(ctx, "mark.player.no_record", target.name());
                default -> TitleCommandMessages.refused(ctx, "mark.refused", id);
            }
        }
    }

    /** {@code list [--player=<name>]}: every mark the player holds, sorted, as ids, the shown one marked. */
    static final class ListMarks extends MarkTargetCommand {

        ListMarks() {
            super(TitleCommandLine.LIST);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Target target) {
            List<String> ids = MarkUnlocks.held(target.store(), target.ref());
            if (ids.isEmpty()) {
                TitleCommandMessages.detail(ctx, "mark.list.none", target.name());
                return;
            }
            String shown = MarkUnlocks.shown(target.store(), target.ref());
            TitleCommandMessages.heading(ctx, "mark.list.header", target.name(), ids.size());
            for (String id : ids) {
                TitleCommandMessages.detail(ctx, id.equals(shown) ? "mark.list.row_shown" : "mark.list.row", id);
            }
        }
    }
}
