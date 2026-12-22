package com.ziggfreed.common.content.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.ziggfreed.common.command.ListArgs;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.spawn.SpawnPlaceNames;
import com.ziggfreed.common.spawn.SpawnPlaces;
import com.ziggfreed.common.util.SafeLog;

/** The places the world spawn assets give the named creatures: the reading an {@code @found:} text argument shows. */
final class PackFoundCommand extends AbstractAsyncCommand {

    private final RequiredArg<List<String>> rolesArg;

    PackFoundCommand() {
        super(PackCommandLine.FOUND, PackAdminMessages.desc(PackCommandLine.FOUND));
        this.rolesArg = withListRequiredArg("roles", PackAdminMessages.desc("arg.roles"), ArgTypes.STRING);
    }

    @Override
    @Nonnull
    protected CompletableFuture<Void> executeAsync(@Nonnull CommandContext ctx) {
        List<String> typed = ListArgs.read(ctx, rolesArg);
        if (typed == null) {
            ctx.sendMessage(PackAdminMessages.line("desc.arg.roles"));
            return CompletableFuture.completedFuture(null);
        }
        String named = String.join(",", typed);
        List<String> roles = SpawnPlaceNames.roles(named);
        List<String> places = SpawnPlaces.places(roles);
        // The reading's own words go to the log too, so a boot check sees what was read.
        SafeLog.info("[spawn] found " + roles + " -> " + places);
        Message line = places.isEmpty()
                ? PackAdminMessages.line("found.empty", named)
                : PackAdminMessages.line("found.places", named, Msg.raw(String.join(", ", places)));
        ctx.sendMessage(line);
        SpawnPlaceNames.Time time = SpawnPlaces.time(roles);
        String timeWord = time.name().toLowerCase(Locale.ROOT);
        SafeLog.info("[spawn] time " + roles + " -> " + timeWord);
        ctx.sendMessage(PackAdminMessages.line("found.time", named, Msg.raw(timeWord)));
        // Each place with its own hours, as a line naming the places and the time reads them where they differ.
        List<String> byPlace = new ArrayList<>();
        for (SpawnPlaceNames.HoursGroup group : SpawnPlaces.hourGroups(roles)) {
            byPlace.add(String.join(", ", group.places()) + " " + group.time().name().toLowerCase(Locale.ROOT));
        }
        String hoursWords = String.join("; ", byPlace);
        SafeLog.info("[spawn] hours " + roles + " -> " + hoursWords);
        ctx.sendMessage(PackAdminMessages.line("found.hours", named, Msg.raw(hoursWords)));
        // Each source named, so an owner sees why a line says what it says.
        for (SpawnPlaces.Origin origin : SpawnPlaces.origins(roles)) {
            String from = origin.source() + " " + origin.rule() + (origin.event() == null ? "" : " (event " + origin.event() + ")");
            String detail = origin.role() + " -> " + origin.place() + " from " + from + ", share "
                    + String.format(Locale.ROOT, "%.2f", origin.share());
            SafeLog.info("[spawn]   " + detail);
            ctx.sendMessage(PackAdminMessages.line("found.source", origin.role(), origin.place(), from,
                    String.format(Locale.ROOT, "%.2f", origin.share())));
        }
        return CompletableFuture.completedFuture(null);
    }
}
