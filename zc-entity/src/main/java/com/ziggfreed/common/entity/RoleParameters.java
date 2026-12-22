package com.ziggfreed.common.entity;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.asset.builder.BuilderInfo;
import com.hypixel.hytale.server.npc.asset.builder.BuilderManager;
import com.ziggfreed.common.util.Internal;

/**
 * A creature role's own parameter values as its files write them, the one read of them: the role file the engine
 * loaded ({@code BuilderInfo.getPath}), its {@code Modify} block, then the role its {@code Reference} names, up its
 * chain, the nearest file writing a parameter winning. A parameter is engine data the built role keeps to itself (it
 * becomes an action's or an instruction's field), so library code that asks what a role says
 * (a livestock role's harvest drop
 * list, whether the game lets a wild animal be tamed) reads it here, never through a reader of its own. Only plain
 * values are kept (text, a number, true or false); a computed value or a group is no answer. Each role is read once for
 * the life of the process: a role file changed while the server runs is read again only after a restart. World thread
 * or any thread; never throws.
 */
@Internal
public final class RoleParameters {

    /** How many {@code Reference} steps a read follows before it gives up (a loop, a deep chain). */
    private static final int MAX_DEPTH = 8;

    /**
     * One role's plain parameter values as its files write them, keyed by parameter name lower-cased. {@code problem}
     * says why a role could not be read (its file unknown or unreadable, no object in it, a failure), null when it was
     * read.
     */
    public record Read(@Nullable String problem, @Nonnull Map<String, JsonPrimitive> values) {

        /** Was the role's file read? */
        public boolean readable() {
            return problem == null;
        }

        /** The plain value the files write for {@code parameter} (any case), or null for none. */
        @Nullable
        public JsonPrimitive get(@Nonnull String parameter) {
            return values.get(parameter.toLowerCase(Locale.ROOT));
        }
    }

    private static final Map<String, Read> KEPT = new ConcurrentHashMap<>();

    private RoleParameters() {
    }

    /** {@code role}'s plain parameter values, read once; an unreadable role answers its {@link Read#problem}. */
    @Nonnull
    public static Read of(@Nonnull String role) {
        return KEPT.computeIfAbsent(role, RoleParameters::read);
    }

    /** The text {@code role}'s files write for {@code parameter}, trimmed, or null for none, blank or not text. */
    @Nullable
    public static String text(@Nullable String role, @Nonnull String parameter) {
        if (role == null || role.isBlank()) {
            return null;
        }
        JsonPrimitive value = of(role.trim()).get(parameter);
        return value == null || !value.isString() || value.getAsString().isBlank() ? null
                : value.getAsString().trim();
    }

    /**
     * Does {@code role}'s files write {@code parameter} true (a switch such as the game's {@code IsTameable})? False when
     * no file of its chain writes it, as the template's own default reads unless a role turns it on, and for a role that
     * cannot be read.
     */
    public static boolean flag(@Nullable String role, @Nonnull String parameter) {
        if (role == null || role.isBlank()) {
            return false;
        }
        JsonPrimitive value = of(role.trim()).get(parameter);
        return value != null && value.isBoolean() && value.getAsBoolean();
    }

    @Nonnull
    private static Read read(@Nonnull String role) {
        try {
            BuilderManager builders = NPCPlugin.get().getBuilderManager();
            Map<String, JsonPrimitive> found = new HashMap<>();
            String name = role;
            for (int depth = 0; depth < MAX_DEPTH && name != null && !name.isBlank(); depth++) {
                BuilderInfo info = builders.tryGetBuilderInfo(builders.getIndex(name));
                Path path = info == null ? null : info.getPath();
                if (path == null || !Files.isRegularFile(path)) {
                    return new Read(path == null ? "its file is unknown" : "its file '" + path + "' is not readable",
                            Map.of());
                }
                JsonObject file;
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    JsonElement parsed = JsonParser.parseReader(reader);
                    file = parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
                }
                if (file == null) {
                    return new Read("its file '" + path + "' holds no object", Map.of());
                }
                JsonElement modify = file.get("Modify");
                if (modify != null && modify.isJsonObject()) {
                    for (Map.Entry<String, JsonElement> entry : modify.getAsJsonObject().entrySet()) {
                        JsonElement value = entry.getValue();
                        if (value != null && value.isJsonPrimitive()) {
                            found.putIfAbsent(entry.getKey().toLowerCase(Locale.ROOT), value.getAsJsonPrimitive());
                        }
                    }
                }
                JsonElement reference = file.get("Reference");
                name = reference != null && reference.isJsonPrimitive() ? reference.getAsString() : null;
            }
            return new Read(null, Map.copyOf(found));
        } catch (Throwable t) {
            return new Read(String.valueOf(t.getMessage()), Map.of());
        }
    }
}
