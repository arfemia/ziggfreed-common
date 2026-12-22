package com.ziggfreed.common.party.board;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.JsonOverrideWriter;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The Party Board owner form's binding ({@code Server/ZiggfreedCommon/OwnerForms/Party_Board.json}, a form of settings
 * over {@code mods/ziggfreedcommon/party-board.json} under {@code Default}). Every path is the file's own leaf but the
 * announce command lines: {@code Announce.Commands} is a list of whole command lines, which a form's list field would
 * split on every comma a line holds, so the binding lifts it to one text, {@link #LINES}, the lines joined by
 * {@value #SEPARATOR}, and writes the text back as the list. Pure over a JSON tree: {@link #view},
 * {@link #lines} and {@link #written} are the tested rules.
 */
@Internal
public final class PartyBoardForm {

    /** The command lines as one text, as the form names it. */
    public static final String LINES = "Announce.CommandLines";

    /** What stands between two command lines in that text. */
    public static final String SEPARATOR = " | ";

    private static final String COMMANDS = "Announce.Commands";

    private PartyBoardForm() {
    }

    /** The binding of {@code party-board.json}. */
    @Nonnull
    public static OwnerFileBinding binding() {
        PartyBoardConfig config = PartyBoardConfig.getInstance();
        OwnerFileBinding.Below plain = OwnerFileBinding.belowFrom(config, PartyBoardAsset.CODEC);
        return OwnerFileBinding.builder(PartyBoardConfig.BINDING, PartyBoardConfig::file)
                .below((entry, path) -> {
                    if (LINES.equals(path)) {
                        PartyBoardAsset below = entry == null || entry.isBlank()
                                ? null : config.resolveBelowOwner(entry.trim());
                        return below == null ? null : lines(below.announceCommandsAsWritten());
                    }
                    return plain.read(entry, path);
                })
                .writer(PartyBoardForm::write)
                .reload(PartyBoardConfig::reloadOwner)
                .view(PartyBoardForm::view)
                .build();
    }

    /** The owner's file as the form reads it: each entry's command list lifted to the one text. */
    @Nonnull
    static JsonObject view(@Nonnull JsonObject root) {
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (OwnerFiles.isReservedKey(entry.getKey()) || !entry.getValue().isJsonObject()) {
                continue;
            }
            JsonElement commands = OwnerLifts.elementAt(entry.getValue().getAsJsonObject(), COMMANDS);
            if (commands != null && commands.isJsonArray()) {
                List<String> words = new ArrayList<>();
                for (JsonElement line : commands.getAsJsonArray()) {
                    String text = OwnerLifts.text(line);
                    if (text != null) {
                        words.add(text);
                    }
                }
                OwnerLifts.put(entry.getValue().getAsJsonObject(), LINES,
                        new JsonPrimitive(lines(words)));
            }
        }
        return root;
    }

    /** Command lines as the one text. */
    @Nonnull
    static String lines(@Nonnull List<String> commands) {
        return String.join(SEPARATOR, commands);
    }

    /** The one text as command lines, each trimmed, blanks left out. */
    @Nonnull
    static List<String> split(@Nonnull String text) {
        List<String> out = new ArrayList<>();
        for (String part : text.split("\\|")) {
            if (!part.isBlank()) {
                out.add(part.trim());
            }
        }
        return out;
    }

    /**
     * {@code leaves} as the file takes them: a write at {@code <entry>.Announce.CommandLines} becomes the list at
     * {@code <entry>.Announce.Commands} (null, a Reset or an empty text, takes the owner's list out). Every other leaf
     * as given. Pure.
     */
    @Nonnull
    static Map<String, Object> written(@Nonnull Map<String, Object> leaves) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> leaf : leaves.entrySet()) {
            String path = leaf.getKey();
            if (path.equals(LINES) || path.endsWith("." + LINES)) {
                String target = path.substring(0, path.length() - LINES.length()) + COMMANDS;
                List<String> commands = leaf.getValue() == null ? List.of() : split(String.valueOf(leaf.getValue()));
                out.put(target, commands.isEmpty() ? null : commands);
            } else {
                out.put(path, leaf.getValue());
            }
        }
        return out;
    }

    private static boolean write(@Nonnull Path file, @Nonnull Map<String, Object> leaves) {
        return JsonOverrideWriter.setLeaves(file, written(leaves));
    }
}
