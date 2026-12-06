package com.ziggfreed.common.npc.placement.asset;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.JsonOverrideWriter;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;

/**
 * The server owner's switch over placements, at {@code mods/ziggfreedcommon/npc-placements.json}.
 *
 * <p>It exists because an admin needs to change an NPC a content pack ships WITHOUT editing that
 * pack (which an update would overwrite) and without waiting for a restart. Switching one off feeds
 * the gate chain, so a stop despawns whatever is already standing on the next sweep.
 *
 * <pre>{@code
 * {
 *   "mmo_hub":   { "enabled": false },   // one placement, by id
 *   "yourmod_*": { "enabled": false },   // every placement whose id starts with "yourmod_"
 *   "*":         { "enabled": false },   // everything, the global stop
 *
 *   // A whole placement, or any part of one: the same fields a pack authors.
 *   "spawn_greeter": {
 *     "Identity": { "Role": "MyMod_Guide" },
 *     "Where":    { "Match": ["orbis"] },
 *     "Anchor":   { "Coords": { "X": 120.5, "Y": 68.0, "Z": -44.5, "Yaw": 180.0 } },
 *     "Interact": { "Dialogue": "guide_intro" }
 *   }
 * }
 * }</pre>
 *
 * <p><b>An entry is a switch, a body, or both, and they never collide.</b> The switch is the
 * lower-case {@code enabled} leaf; an asset's own fields all start upper-case, which the codec
 * requires, so an entry carrying settings is telling the store what this placement IS while
 * {@code enabled} still says whether it may stand. A body is decoded against whatever the packs
 * already say about that id, so writing one leaf changes that leaf and keeps the rest. Only an
 * entry naming ONE id may carry a body: a wildcard key describes no single placement, so settings
 * under one are skipped and named.
 *
 * <p><b>One key grammar, no sections.</b> A key is a placement id, a trailing-{@code *} prefix, or
 * the bare {@code *}. The prefix form is how a whole mod's placements are addressed at once (ship
 * your placements with a shared filename prefix and one line covers them), so there is no second,
 * nested "namespace section" shape to learn or to disambiguate from a plain entry.
 *
 * <p><b>The most specific key wins</b>, in the order exact id, longest matching prefix, bare
 * {@code *}. So a global stop plus a single re-enable does what it reads like:
 * {@code {"*": {"enabled": false}, "mmo_hub": {"enabled": true}}} leaves exactly the hub standing.
 * A placement no key mentions is enabled.
 *
 * <p>Reads are lock-free off an immutable snapshot; a write rewrites one leaf through
 * {@link JsonOverrideWriter} (atomic, sibling keys and any {@code $Comment} preserved) and then
 * reloads. A malformed file is never overwritten and is treated as empty, so a hand-edit typo
 * costs the overrides, not the file.
 *
 * <p><b>{@code $}-prefixed top-level keys are reserved, never entries</b> ({@link OwnerFiles}):
 * {@code $Comment} is documentation, and {@code $SchemaVersion} names the file's schema (absent
 * means 1, the shape above; a newer number than this library reads refuses the whole file with
 * one warning).
 */
public final class NpcPlacementOverrides {

    /** The bare wildcard key: the global stop. */
    public static final String ALL = "*";

    /** The leaf every entry carries. */
    private static final String ENABLED = "enabled";

    /** The placement's own switch, a leaf of its body, which {@link #switchOn} writes for one shipped off. */
    private static final String BODY_ENABLED = "Enabled";

    private static final NpcPlacementOverrides INSTANCE = new NpcPlacementOverrides();

    @Nonnull
    public static NpcPlacementOverrides getInstance() {
        return INSTANCE;
    }

    @Nonnull
    private volatile Path file = Paths.get("mods", "ziggfreedcommon", "npc-placements.json");

    /** Immutable snapshot: match key (lower-cased) to its authored enabled flag. */
    @Nonnull
    private volatile Map<String, Boolean> entries = Map.of();

    /**
     * Immutable snapshot: placement id (lower-cased) to the authored placement BODY, exactly as
     * written. Kept as raw JSON rather than decoded, because an entry inherits from whatever the
     * packs say about its id and the packs have not folded when this file is first read.
     */
    @Nonnull
    private volatile Map<String, JsonObject> bodies = Map.of();

    private NpcPlacementOverrides() {
    }

    /** Point the overrides at a different file (tests, or a consumer with its own data dir). */
    public void setFile(@Nonnull Path path) {
        this.file = path;
        load();
    }

    @Nonnull
    public Path getFile() {
        return file;
    }

    // ==================== read ====================

    /**
     * (Re)read the file. Safe to call any time; a missing file clears the overrides, a malformed
     * one warns and clears them (it is never rewritten).
     */
    public void load() {
        Map<String, Boolean> parsed = new LinkedHashMap<>();
        Map<String, JsonObject> parsedBodies = new LinkedHashMap<>();
        Path path = file;
        try {
            if (Files.exists(path)) {
                String body = Files.readString(path, StandardCharsets.UTF_8);
                if (!body.isBlank()) {
                    JsonElement root = JsonParser.parseString(body);
                    if (root != null && root.isJsonObject()) {
                        if (OwnerFiles.schemaReadable(root.getAsJsonObject(), "placement", path)) {
                            parse(root.getAsJsonObject(), parsed, parsedBodies);
                        }
                    } else {
                        SafeLog.warn("[placement] " + path + " is not a JSON object - overrides ignored");
                    }
                }
            }
        } catch (Exception e) {
            SafeLog.warn("[placement] could not read " + path + ": " + e.getMessage());
            parsed.clear();
            parsedBodies.clear();
        }
        entries = Collections.unmodifiableMap(parsed);
        bodies = Collections.unmodifiableMap(parsedBodies);
    }

    private static void parse(@Nonnull JsonObject root, @Nonnull Map<String, Boolean> out,
            @Nonnull Map<String, JsonObject> bodiesOut) {
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            String key = e.getKey();
            if (OwnerFiles.isReservedKey(key)) {
                continue; // $Comment, $SchemaVersion and friends are file-level, not entries
            }
            JsonElement value = e.getValue();
            if (value == null || !value.isJsonObject()) {
                continue;
            }
            JsonObject entry = value.getAsJsonObject();
            String id = key.trim().toLowerCase(Locale.ROOT);

            JsonElement enabled = entry.get(ENABLED);
            if (enabled != null && enabled.isJsonPrimitive() && enabled.getAsJsonPrimitive().isBoolean()) {
                out.put(id, enabled.getAsBoolean());
            }

            if (!carriesBody(entry)) {
                continue;
            }
            if (isPattern(id)) {
                SafeLog.warn("[placement] the entry '" + key + "' matches placements by pattern, so it"
                        + " can only switch them on and off - its other settings describe no single"
                        + " placement and were skipped");
                continue;
            }
            bodiesOut.put(id, entry);
        }
    }

    /**
     * Does this entry say anything BEYOND the on/off switch? The switch is the lower-case
     * {@code enabled} leaf and an asset's own fields all start upper-case
     * (the codec requires it), so the two can never be confused for one another and an entry may
     * carry both.
     */
    private static boolean carriesBody(@Nonnull JsonObject entry) {
        for (String key : entry.keySet()) {
            if (!ENABLED.equals(key) && !OwnerFiles.isReservedKey(key)) {
                return true;
            }
        }
        return false;
    }

    /** Is {@code key} a wildcard match rather than one placement's id? */
    private static boolean isPattern(@Nonnull String key) {
        return key.endsWith(ALL);
    }

    /** Is {@code placementId} allowed by the owner file? Absent from every key means yes. */
    public boolean isEnabled(@Nullable String placementId) {
        Boolean resolved = resolve(placementId);
        return resolved == null || resolved;
    }

    /**
     * The PURE resolution: the authored flag for {@code placementId} under the most specific
     * matching key, or {@code null} when no key mentions it. Exact id beats the longest matching
     * prefix, which beats the bare wildcard.
     */
    @Nullable
    public Boolean resolve(@Nullable String placementId) {
        return resolve(entries, placementId);
    }

    /** The pure resolver over an explicit entry map (the unit-testable core). */
    @Nullable
    public static Boolean resolve(@Nonnull Map<String, Boolean> entries, @Nullable String placementId) {
        if (placementId == null || placementId.isBlank() || entries.isEmpty()) {
            return null;
        }
        String id = placementId.trim().toLowerCase(Locale.ROOT);

        Boolean exact = entries.get(id);
        if (exact != null) {
            return exact;
        }

        Boolean bestPrefix = null;
        int bestPrefixLength = -1;
        for (Map.Entry<String, Boolean> e : entries.entrySet()) {
            String key = e.getKey();
            if (key.length() < 2 || !key.endsWith(ALL)) {
                continue;
            }
            String prefix = key.substring(0, key.length() - 1);
            if (id.startsWith(prefix) && prefix.length() > bestPrefixLength) {
                bestPrefixLength = prefix.length();
                bestPrefix = e.getValue();
            }
        }
        if (bestPrefix != null) {
            return bestPrefix;
        }

        return entries.get(ALL);
    }

    /** The current snapshot (diagnostics, a listing command). */
    @Nonnull
    public Map<String, Boolean> all() {
        return entries;
    }

    /** The authored bodies, as raw JSON (diagnostics, a listing command). */
    @Nonnull
    public Map<String, JsonObject> allBodies() {
        return bodies;
    }

    /**
     * Decode whatever bodies this file carries and install them as the placement store's owner
     * layer, replacing the previous one wholesale.
     *
     * <p><b>Call this once the pack layer has folded, never at plugin setup.</b> Each entry is
     * decoded against what the packs already say about its id, so a file overriding one leaf of a
     * placement somebody shipped keeps every other leaf. A single unreadable entry is skipped and named
     * rather than costing the rest of the file.
     *
     * <p><b>A change waits for the placement it changes.</b> The store's load event runs once per pack
     * that ships placements, each time over the packs loaded so far, so an entry is read before the pack
     * that ships its placement has landed. An entry with nothing below it that names nothing to place (no
     * {@code Identity}, no {@code Props}: a screen's save, such as a trainer's {@code Trainer.Takes} or a
     * placement's {@code Limits}) is a change to such a placement, never a placement of its own, so it stays
     * out of the pool until a later fold finds its placement, then reads every other leaf from it. Standing
     * alone, it read as a placement with nothing to place and nowhere to stand until its pack loaded. An
     * entry no installed pack ever ships waits for good, changes nothing, and the late audit names it
     * ({@link #audit}).
     *
     * <p>A body follows the mod gate as every owner file does: one over a placement the pack fold's gate
     * refused goes with it, whatever it writes, and one whose own {@code Requires} gates on a missing mod
     * takes its whole id out, the pack's ungated placement included, exactly as a gated pack placement
     * would (M295's ruling). Neither is named; the store logs one counted line per missing mod.
     */
    public void applyOwnerLayer() {
        NpcPlacementConfig config = NpcPlacementConfig.getInstance();
        Map<String, JsonObject> snapshot = bodies;
        if (snapshot.isEmpty()) {
            config.mergeOwnerLayer(Map.of());
            return;
        }

        Map<String, String> refused = config.packModGateRefused();
        Map<String, NpcPlacementAsset> layer = new LinkedHashMap<>();
        Map<String, String> gatedOut = new LinkedHashMap<>();
        List<String> dropped = new ArrayList<>();
        int waiting = 0;
        for (Map.Entry<String, JsonObject> e : snapshot.entrySet()) {
            if (refused.containsKey(e.getKey())) {
                dropped.add(refused.get(e.getKey())); // a body goes with the pack placement the gate refused
                continue;
            }
            NpcPlacementAsset base = config.resolveBelowOwner(e.getKey());
            NpcPlacementAsset decoded = decode(e.getKey(), e.getValue(), base);
            if (decoded == null) {
                continue;
            }
            String missing = NpcPlacementAsset.Requires.missingMod(decoded.getRequires());
            if (missing != null) {
                // Gated on a mod this server lacks: the whole id goes, the pack's own placement included.
                gatedOut.put(e.getKey(), missing);
                dropped.add(missing);
                continue;
            }
            if (base == null && !decoded.namesSomethingToPlace()) {
                waiting++; // a change to a placement no pack loaded so far ships: it waits for that pack
                continue;
            }
            layer.put(e.getKey(), decoded);
        }
        config.mergeOwnerLayer(layer, gatedOut);
        ModGates.reportOwnerOverrides(config.modGateStore(), dropped);
        if (!layer.isEmpty() || waiting > 0) {
            SafeLog.info("[placement] " + file + ": " + layer.size() + " placement override(s) in force"
                    + (waiting == 0 ? "" : ", " + waiting + " waiting for the pack placement it changes"));
        }
    }

    // ==================== the late audit ====================

    /** An owner entry changing a placement no loaded pack ships: it changes nothing here (a WARNING). */
    public static final String OWNER_ENTRY_NO_PLACEMENT = "OWNER_ENTRY_NO_PLACEMENT";

    /** An owner entry laid over a pack's placement: what it sets and what the placement keeps (an INFO note). */
    public static final String OWNER_ENTRY = "OWNER_ENTRY";

    /**
     * The owner file's own findings, for the late audit (every pack has folded, so an id no layer holds is
     * truly absent): each entry still waiting for the placement it changes is {@link #OWNER_ENTRY_NO_PLACEMENT},
     * a WARNING, as for a pack this server does not run; each entry laid over a pack's placement is an
     * {@link #OWNER_ENTRY} note naming every leaf it writes as the store now reads it, and the role, anchor,
     * props and lifecycle the pack's placement keeps. An entry the mod gate took out, and the owner's own whole
     * placement, are audited where every placement is. Empty when the file has no bodies.
     */
    @Nonnull
    public List<Finding> audit() {
        Map<String, JsonObject> snapshot = bodies;
        if (snapshot.isEmpty()) {
            return List.of();
        }
        NpcPlacementConfig config = NpcPlacementConfig.getInstance();
        Map<String, String> refused = config.modGateRefused();
        List<Finding> out = new ArrayList<>();
        for (Map.Entry<String, JsonObject> e : snapshot.entrySet()) {
            String id = e.getKey();
            if (refused.containsKey(id)) {
                continue;
            }
            NpcPlacementAsset below = config.resolveBelowOwner(id);
            NpcPlacementAsset inForce = config.resolve(id);
            if (inForce == null && below == null) {
                out.add(Finding.warning(NpcPlacementValidator.DOMAIN, OWNER_ENTRY_NO_PLACEMENT,
                        "the server owner's entry in " + file + " changes a placement no loaded pack ships, so it"
                                + " changes nothing here. Remove it, or install the pack that ships this placement",
                        id));
            } else if (inForce != null && below != null) {
                out.add(Finding.info(NpcPlacementValidator.DOMAIN, OWNER_ENTRY, describe(e.getValue(), inForce), id));
            }
        }
        return out;
    }

    /** One laid entry for the late audit: each leaf it writes as the store reads it, then what the pack's placement keeps. */
    @Nonnull
    private String describe(@Nonnull JsonObject body, @Nonnull NpcPlacementAsset inForce) {
        JsonObject encoded = OwnerLifts.encoded(inForce, NpcPlacementAsset.CODEC);
        List<String> written = new ArrayList<>();
        for (String path : leafPaths(body, "")) {
            JsonElement value = OwnerLifts.elementAt(encoded, path);
            written.add(path + "=" + (value == null ? "unset" : value.toString()));
        }
        NpcPlacementAsset.Identity identity = inForce.getIdentity();
        String role = identity == null || !identity.namesRole() ? "none" : identity.getRole().trim();
        NpcPlacementAsset.Lifecycle lifecycle = inForce.getLifecycle();
        List<String> lives = new ArrayList<>();
        if (lifecycle != null && lifecycle.effectiveKeepAlive()) {
            lives.add("KeepAlive");
        }
        if (lifecycle != null && lifecycle.effectiveRespawn()) {
            lives.add("Respawn");
        }
        if (lifecycle != null && lifecycle.effectiveFortify()) {
            lives.add("Fortify");
        }
        return "the server owner's entry sets " + (written.isEmpty() ? "nothing" : String.join(", ", written))
                + " over the placement the packs ship, which keeps its role " + role + ", its anchor "
                + anchorGroups(inForce.getAnchor()) + ", " + inForce.getProps().size() + " prop(s) and its lifecycle "
                + (lives.isEmpty() ? "none" : String.join(" ", lives));
    }

    /** The anchor groups a placement authors, by name, or "none". */
    @Nonnull
    private static String anchorGroups(@Nullable NpcPlacementAsset.Anchor anchor) {
        if (anchor == null || anchor.isBlank()) {
            return "none";
        }
        List<String> groups = new ArrayList<>();
        if (anchor.getWorldSpawn() != null) {
            groups.add("WorldSpawn");
        }
        if (anchor.getCoords() != null) {
            groups.add("Coords");
        }
        if (anchor.getStructure() != null) {
            groups.add("Structure");
        }
        if (anchor.getZone() != null) {
            groups.add("Zone");
        }
        if (anchor.getCustom() != null) {
            groups.add("Custom");
        }
        return String.join(" ", groups);
    }

    /** Every leaf path a body writes, dotted, a list counting as one leaf; the lower-case switch and {@code $} keys left out. */
    @Nonnull
    private static List<String> leafPaths(@Nonnull JsonObject body, @Nonnull String prefix) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : body.entrySet()) {
            String key = e.getKey();
            if (OwnerFiles.isReservedKey(key) || (prefix.isEmpty() && ENABLED.equals(key))) {
                continue;
            }
            String path = prefix.isEmpty() ? key : prefix + "." + key;
            JsonElement value = e.getValue();
            if (value != null && value.isJsonObject() && !value.getAsJsonObject().isEmpty()) {
                out.addAll(leafPaths(value.getAsJsonObject(), path));
            } else {
                out.add(path);
            }
        }
        return out;
    }

    /**
     * One entry, decoded over {@code base}, what the packs already say about its id (null: it stands on its
     * own): never over the last read's owner layer, so a re-read neither stacks on it nor loses the pack's
     * leaves for an id that read took out.
     */
    @Nullable
    private NpcPlacementAsset decode(@Nonnull String id, @Nonnull JsonObject body,
            @Nullable NpcPlacementAsset base) {
        try {
            AssetExtraInfo.Data data =
                    new AssetExtraInfo.Data(NpcPlacementAsset.class, id, base == null ? null : id);
            return NpcPlacementAsset.CODEC.decodeAndInheritJsonAsset(
                    RawJsonReader.fromJsonString(body.toString()), base, new AssetExtraInfo<>(data));
        } catch (Exception ex) {
            SafeLog.warn("[placement] " + file + ": the placement '" + id + "' could not be read, so"
                    + " it was skipped: " + ex.getMessage());
            return null;
        }
    }

    // ==================== write ====================

    /**
     * Write {@code enabled} for {@code key} (a placement id, a {@code prefix*}, or {@code "*"})
     * and reload. Returns false on any IO failure, in which case the file is left intact and the
     * in-memory snapshot is unchanged.
     *
     * <p>The caller is expected to force a reconcile sweep afterwards, which is what makes a stop
     * take effect immediately rather than at the next restart.
     */
    public boolean setEnabled(@Nonnull String key, boolean enabled) {
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return false;
        }
        boolean ok = JsonOverrideWriter.setLeaf(file, normalized + "." + ENABLED, enabled);
        if (ok) {
            load();
        }
        return ok;
    }

    /**
     * Switch the one placement {@code id} on so it may stand: its owner switch on and, where the
     * placement in force is itself switched off (its own {@code Enabled} false, a standing a pack
     * keeps for an owner to turn on, such as a character's stand-in for a district the owner switched
     * off), its own {@code Enabled} written true in its body; then the file is read again and its
     * bodies decoded into the placement store. A pattern key is refused, since it names no single
     * placement. Returns false on any IO failure. A live server only (the packs have folded), and the
     * caller sweeps after, as every write to this file asks.
     */
    public boolean switchOn(@Nonnull String id) {
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || isPattern(normalized)) {
            return false;
        }
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put(normalized + "." + ENABLED, true);
        NpcPlacementAsset inForce = NpcPlacementConfig.getInstance().resolve(normalized);
        if (inForce != null && !inForce.isEnabled()) {
            leaves.put(normalized + "." + BODY_ENABLED, true);
        }
        boolean ok = JsonOverrideWriter.setLeaves(file, leaves);
        if (ok) {
            load();
            applyOwnerLayer();
        }
        return ok;
    }

    /**
     * Remove {@code key}'s entry entirely, so the placement falls back to whatever the content
     * itself says. Returns false on any IO failure.
     */
    public boolean clear(@Nonnull String key) {
        String normalized = key.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return false;
        }
        boolean ok = JsonOverrideWriter.setLeaf(file, normalized, null);
        if (ok) {
            load();
        }
        return ok;
    }
}
