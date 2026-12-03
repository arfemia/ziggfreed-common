package com.ziggfreed.common.proc;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.asset.builder.Builder;
import com.hypixel.hytale.server.npc.asset.builder.BuilderInfo;
import com.hypixel.hytale.server.npc.asset.builder.BuilderManager;
import com.hypixel.hytale.server.npc.role.Role;
import com.hypixel.hytale.server.npc.role.builders.BuilderRoleVariant;
import com.hypixel.hytale.server.npc.util.expression.ValueType;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a creature's role file writes for one of the game's livestock parameters (the shared source's
 * {@code Template_Livestock}: {@value #HARVEST_DROP_LIST}, {@value #HARVEST_BUCKET}, {@value #HARVEST_DECO_BUCKET},
 * {@value #PRODUCE_ITEM}), read off the role's own file the engine loaded ({@code BuilderInfo.getPath}): its
 * {@code Modify} block, then the role it names as its {@code Reference}, up its chain. A parameter is engine data the
 * built role keeps to itself (it becomes an action's field), so this is the one read of it. Each role is read once for
 * the life of the process (a role file changed while the server runs is read again only after a restart).
 *
 * <p>A role that cannot be read is said once at WARN with its id, so a server owner and the boot check see it; the
 * boot read ({@link #onBoot}) proves the read against the livestock roles the server loaded (every role whose
 * template declares one of these parameters) whenever a mod has asked for the extra ({@link AnimalYields#any}), in one
 * INFO line. Never throws.
 */
final class LivestockRoles {

    static final String HARVEST_DROP_LIST = "HarvestDropList";
    static final String HARVEST_BUCKET = "HarvestAddItemBucket";
    static final String HARVEST_DECO_BUCKET = "HarvestAddItemDecoBucket";
    static final String PRODUCE_ITEM = "ProduceItem";

    private static final String[] PARAMETERS = {HARVEST_DROP_LIST, HARVEST_BUCKET, HARVEST_DECO_BUCKET, PRODUCE_ITEM};

    /** How many {@code Reference} steps a read follows before it gives up (a loop, a deep chain). */
    private static final int MAX_DEPTH = 8;

    /** How many roles the boot line names with their values. */
    private static final int NAMED_AT_BOOT = 4;

    /** One role's livestock parameters as its files write them; {@code readable} false when a file could not be read. */
    record Values(boolean readable, @Nonnull Map<String, String> parameters) {

        static final Values UNREADABLE = new Values(false, Map.of());

        @Nullable
        String get(@Nonnull String parameter) {
            return parameters.get(parameter);
        }
    }

    private static final Map<String, Values> KEPT = new ConcurrentHashMap<>();

    private LivestockRoles() {
    }

    /** The plain text {@code role}'s files write for {@code parameter}, or null for none or an unreadable role. */
    @Nullable
    static String parameter(@Nullable String role, @Nonnull String parameter) {
        return role == null || role.isBlank() ? null : valuesOf(role).get(parameter);
    }

    /** {@code role}'s livestock parameters, read once (an unreadable role said once at WARN). */
    @Nonnull
    static Values valuesOf(@Nonnull String role) {
        return KEPT.computeIfAbsent(role, LivestockRoles::read);
    }

    @Nonnull
    private static Values read(@Nonnull String role) {
        try {
            BuilderManager builders = NPCPlugin.get().getBuilderManager();
            Map<String, String> found = new ConcurrentHashMap<>();
            String name = role;
            for (int depth = 0; depth < MAX_DEPTH && name != null && !name.isBlank(); depth++) {
                BuilderInfo info = builders.tryGetBuilderInfo(builders.getIndex(name));
                Path path = info == null ? null : info.getPath();
                if (path == null || !Files.isRegularFile(path)) {
                    SafeLog.warn("[procs] role '" + role + "' could not be read for its livestock parameters (its file "
                            + (path == null ? "is unknown" : "'" + path + "' is not readable")
                            + "), so a harvest or lay of it never pays once more");
                    return Values.UNREADABLE;
                }
                JsonObject file;
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    JsonElement parsed = JsonParser.parseReader(reader);
                    file = parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
                }
                if (file == null) {
                    SafeLog.warn("[procs] role '" + role + "' could not be read for its livestock parameters (its file '"
                            + path + "' holds no object), so a harvest or lay of it never pays once more");
                    return Values.UNREADABLE;
                }
                JsonElement modify = file.get("Modify");
                if (modify != null && modify.isJsonObject()) {
                    for (String parameter : PARAMETERS) {
                        JsonElement value = modify.getAsJsonObject().get(parameter);
                        if (!found.containsKey(parameter) && value != null && value.isJsonPrimitive()
                                && value.getAsJsonPrimitive().isString() && !value.getAsString().isBlank()) {
                            found.put(parameter, value.getAsString().trim());
                        }
                    }
                }
                JsonElement reference = file.get("Reference");
                name = reference != null && reference.isJsonPrimitive() ? reference.getAsString() : null;
            }
            return new Values(true, Map.copyOf(found));
        } catch (Throwable t) {
            SafeLog.warn("[procs] role '" + role + "' could not be read for its livestock parameters ("
                    + t.getMessage() + "), so a harvest or lay of it never pays once more");
            return Values.UNREADABLE;
        }
    }

    /**
     * At boot, while a mod has asked for the extra: read every livestock role the server loaded (a role whose template,
     * up its variant chain, declares one of the livestock parameters) through the one read, and say in one INFO line how
     * many were read, how many write a drop list and a produce item, and a few by name with what was found. Nothing is
     * read, and nothing said, on a server where no mod asked.
     */
    static void onBoot() {
        if (!AnimalYields.any()) {
            return;
        }
        try {
            List<String> roles = livestockRoles();
            int read = 0;
            int drops = 0;
            int produce = 0;
            List<String> named = new ArrayList<>();
            for (String role : roles) {
                Values values = valuesOf(role);
                if (!values.readable()) {
                    continue;
                }
                read++;
                String dropList = values.get(HARVEST_DROP_LIST);
                String item = values.get(PRODUCE_ITEM);
                drops += dropList == null ? 0 : 1;
                produce += item == null ? 0 : 1;
                if (dropList != null && named.size() < NAMED_AT_BOOT) {
                    named.add(role + " (" + HARVEST_DROP_LIST + " " + dropList + ", " + PRODUCE_ITEM + " "
                            + (item == null ? "none" : item) + ")");
                }
            }
            SafeLog.info("[procs] livestock roles read for a harvest or lay that pays once more: " + read + " of "
                    + roles.size() + ", " + drops + " with a " + HARVEST_DROP_LIST + " and " + produce + " with a "
                    + PRODUCE_ITEM + (named.isEmpty() ? "" : "; " + String.join("; ", named)));
        } catch (Throwable t) {
            SafeLog.warn("[procs] the livestock roles could not be read at boot: " + t.getMessage());
        }
    }

    /** Every role the server loaded whose template, up its variant chain, declares a livestock parameter, by id. */
    @Nonnull
    private static List<String> livestockRoles() {
        BuilderManager builders = NPCPlugin.get().getBuilderManager();
        TreeSet<String> out = new TreeSet<>();
        for (String name : builders.getNameToIndexMap().keySet()) {
            BuilderInfo info = builders.tryGetBuilderInfo(builders.getIndex(name));
            Builder<?> builder = info == null ? null : info.getBuilder();
            if (builder != null && builder.category() == Role.class && declaresLivestock(builders, builder)) {
                out.add(name);
            }
        }
        return new ArrayList<>(out);
    }

    /** Does {@code builder}'s template, up its variant chain, declare one of the livestock parameters? */
    private static boolean declaresLivestock(@Nonnull BuilderManager builders, @Nonnull Builder<?> builder) {
        Builder<?> at = builder;
        for (int depth = 0; depth < MAX_DEPTH && at instanceof BuilderRoleVariant variant; depth++) {
            BuilderInfo parent = builders.tryGetBuilderInfo(variant.getReferenceIndex());
            at = parent == null ? null : parent.getBuilder();
        }
        if (at == null || at instanceof BuilderRoleVariant) {
            return false;
        }
        for (String parameter : PARAMETERS) {
            if (at.getBuilderParameters().getParameterType(parameter) != ValueType.VOID) {
                return true;
            }
        }
        return false;
    }
}
