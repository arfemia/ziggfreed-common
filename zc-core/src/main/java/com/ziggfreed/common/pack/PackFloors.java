package com.ziggfreed.common.pack;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.builtin.asseteditor.AssetEditorPlugin;
import com.hypixel.hytale.builtin.asseteditor.datasource.DataSource;
import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.common.plugin.PluginIdentifier;
import com.hypixel.hytale.common.plugin.PluginManifest;
import com.hypixel.hytale.common.semver.Semver;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.AssetModule;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.plugin.PluginManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.owner.ServerOperators;
import com.ziggfreed.common.pack.PackFloorRule.Standing;
import com.ziggfreed.common.util.SafeLog;

/**
 * Leaves a companion pack older than its floor ({@link PackFloorAsset}) out of the server as it starts: the library's
 * {@code setup()} runs after the engine has registered every pack in the mods folder and before any pack loads, and a
 * pack taken off the engine's own pack list there is read by no store, no language file, no common asset and no NPC
 * role ({@link #leaveOut} says why that is the engine's unregister without its event). Nothing in its file or in a
 * player's save is touched: a player's quest, shop and track progress in it stays saved under its ids, simply not
 * offered, and an item stack or a placed block it defined keeps its id in the save (inert, an unknown item or block,
 * until the pack is back). The one thing the engine itself drops is a creature of one of its NPC roles standing in a
 * loaded chunk, which a placement stands again once the pack is back. It all comes back when the owner installs the
 * floor or rolls the mod back.
 *
 * <p>What it decides is said once at boot (one warning a pack: its version, the floor, what to install, the row's
 * line) and once to each server operator who joins in this run. {@link #standing} is the one answer a consumer asks
 * about a companion pack's version, a pack left out included (it reads {@code BELOW_FLOOR}, though the engine no
 * longer lists it).
 *
 * <p>Two packs are never left out: a code mod (its Java would run without its assets; it is warned instead) and the
 * game's own. A pack another pack requires in its manifest is left out with its dependents, each named in its own
 * warning, since the engine refuses to load any pack while a required one is missing; when a code mod is among those
 * dependents, nothing in that chain is left out and the warning says why.
 */
public final class PackFloors {

    /** How a below-floor pack was handled. */
    public enum Outcome {
        /** Left out: below its floor with the floor switched on. */
        LEFT_OUT,
        /** Left out because it requires a pack left out below its floor. */
        LEFT_OUT_WITH,
        /** Runs anyway: the owner switched its floor off. */
        RUNS_SWITCHED_OFF,
        /** Runs anyway: it is a code mod, or a code mod requires it, so its content cannot be left out. */
        RUNS_CANNOT,
        /** Runs anyway: the engine's pack list would not let it go (warned as it happened). */
        RUNS_FAILED
    }

    /**
     * One pack's handling as the server started.
     *
     * @param row      the floor file's id
     * @param pack     the pack's engine name
     * @param version  its manifest version, or null when unreadable
     * @param file     its file or folder name, or null
     * @param floor    the floor as written
     * @param title    the floor's lang key naming the pack, or null
     * @param line     the floor's lang key for the owner's line, or null
     * @param outcome  what was done
     * @param because  for {@link Outcome#LEFT_OUT_WITH}, the pack it requires; for {@link Outcome#RUNS_CANNOT}, the
     *                 code mod that kept it; else null
     */
    public record Decision(@Nonnull String row, @Nonnull String pack, @Nullable String version, @Nullable String file,
                           @Nonnull String floor, @Nullable String title, @Nullable String line,
                           @Nonnull Outcome outcome, @Nullable String because) {

        /** Is the pack out of this run? */
        public boolean leftOut() {
            return outcome == Outcome.LEFT_OUT || outcome == Outcome.LEFT_OUT_WITH;
        }
    }

    /** One registered pack as the decision reads it: its engine name, version, required packs and kind. */
    record Candidate(@Nonnull String name, @Nullable Semver version, @Nullable String file,
                     @Nonnull List<String> requires, boolean codeMod) {
    }

    /** This run's decisions, in the order made. */
    private static volatile List<Decision> decisions = List.of();

    /** The packs left out this run, by lower-cased engine name. */
    private static final Map<String, Decision> LEFT_OUT = new ConcurrentHashMap<>();

    /** Operators told this run (transient, single process: a restart tells them again). */
    private static final Set<UUID> TOLD = ConcurrentHashMap.newKeySet();

    private PackFloors() {
    }

    // ==================== at setup ====================

    /**
     * Read every registered pack's floor files and the owner file, decide, and leave out what falls below. Called
     * once from the library's {@code setup()}; never throws (a server whose packs cannot be read runs them all).
     */
    public static void settle() {
        try {
            AssetModule assets = AssetModule.get();
            if (assets == null) {
                return;
            }
            List<AssetPack> packs = new ArrayList<>(assets.getAssetPacks());
            Map<String, PackFloorAsset> rows = new LinkedHashMap<>();
            for (AssetPack pack : packs) {
                readRows(pack, rows);
            }
            PackFloorConfig.getInstance().mergePackLayer(rows);
            PackFloorConfig.reloadOwnerLayer();

            List<Candidate> candidates = new ArrayList<>();
            for (AssetPack pack : packs) {
                candidates.add(candidate(pack));
            }
            List<Decision> made = new ArrayList<>();
            for (Decision decision : decide(PackFloorConfig.getInstance().all(), candidates)) {
                if (!decision.leftOut()) {
                    made.add(decision);
                } else if (leaveOut(assets, decision)) {
                    LEFT_OUT.put(lower(decision.pack()), decision);
                    made.add(decision);
                } else {
                    made.add(new Decision(decision.row(), decision.pack(), decision.version(), decision.file(),
                            decision.floor(), decision.title(), decision.line(), Outcome.RUNS_FAILED, null));
                }
            }
            decisions = List.copyOf(made);
        } catch (Throwable t) {
            SafeLog.warn("[packs] the companion pack floors could not be read, so every pack loads this start", t);
        }
    }

    /**
     * The pure decision: for each floor whose pack is registered below it, leave it out (and every registered pack
     * that requires it, transitively), unless its floor is switched off, it is a code mod or the game's own, or a code
     * mod requires something in its chain. A floor whose pack or version is unwritten decides nothing.
     */
    @Nonnull
    static List<Decision> decide(@Nonnull Map<String, PackFloorAsset> rows, @Nonnull List<Candidate> candidates) {
        Map<String, Candidate> byName = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            byName.put(lower(candidate.name()), candidate);
        }
        Map<String, Decision> out = new LinkedHashMap<>();
        for (Map.Entry<String, PackFloorAsset> entry : rows.entrySet()) {
            PackFloorAsset row = entry.getValue();
            if (row == null) {
                continue;
            }
            Semver floor = row.floor();
            String packName = row.pack();
            Candidate target = packName == null ? null : byName.get(lower(packName));
            Standing standing = target == null ? Standing.ABSENT
                    : PackFloorRule.standing(true, target.version(), floor);
            if (target == null || standing != Standing.BELOW_FLOOR || out.containsKey(lower(target.name()))) {
                continue;
            }
            String id = row.getId() == null || row.getId().isBlank() ? entry.getKey() : row.getId();
            if (!PackFloorRule.leavesOut(standing, row.leavesOut())) {
                out.put(lower(target.name()), decision(id, target, row, Outcome.RUNS_SWITCHED_OFF, null));
                continue;
            }
            List<Candidate> chain = chain(target, candidates);
            Candidate blocker = null;
            for (Candidate link : chain) {
                if (link.codeMod() || DefaultAssetMap.DEFAULT_PACK_KEY.equalsIgnoreCase(link.name())) {
                    blocker = link;
                    break;
                }
            }
            if (blocker != null) {
                out.put(lower(target.name()), decision(id, target, row, Outcome.RUNS_CANNOT,
                        blocker == target ? null : blocker.name()));
                continue;
            }
            out.put(lower(target.name()), decision(id, target, row, Outcome.LEFT_OUT, null));
            for (Candidate dependent : chain) {
                Decision before = out.get(lower(dependent.name()));
                // A dependent that would run (its own floor switched off) goes too: left in, it would leave the
                // engine missing a pack it requires, and then no pack at all would load.
                if (dependent != target && (before == null || !before.leftOut())) {
                    out.put(lower(dependent.name()), decision(id, dependent, row, Outcome.LEFT_OUT_WITH,
                            target.name()));
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /** {@code root} and every candidate that requires it, directly or through another, root first. */
    @Nonnull
    private static List<Candidate> chain(@Nonnull Candidate root, @Nonnull List<Candidate> candidates) {
        List<Candidate> chain = new ArrayList<>();
        chain.add(root);
        for (int i = 0; i < chain.size(); i++) {
            String needed = lower(chain.get(i).name());
            for (Candidate candidate : candidates) {
                boolean requiresIt = candidate.requires().stream().anyMatch(r -> lower(r).equals(needed));
                if (requiresIt && !chain.contains(candidate)) {
                    chain.add(candidate);
                }
            }
        }
        return chain;
    }

    @Nonnull
    private static Decision decision(@Nonnull String row, @Nonnull Candidate pack, @Nonnull PackFloorAsset floor,
            @Nonnull Outcome outcome, @Nullable String because) {
        return new Decision(row, pack.name(), pack.version() == null ? null : pack.version().toString(), pack.file(),
                floor.floorText() == null ? "" : floor.floorText(), floor.title(), floor.line(), outcome, because);
    }

    /**
     * Take one pack off the engine's own pack list before anything loads; false (and a warning) when it is still
     * listed after. This is {@code AssetModule.unregisterPack} as it stands before the first load, without the
     * unregister event: every listener of that event has nothing to undo yet (no store, common asset, language file
     * or NPC role has read a pack), and two of them (the common assets' and the NPC roles' file-watcher removal) throw
     * on a zipped pack while the file watcher runs, which is the default, logging a SEVERE each. What the event would
     * still do is done here: the Asset Editor's source for the pack goes as its own listener drops it, and the
     * pack's file is closed as the engine closes it.
     */
    private static boolean leaveOut(@Nonnull AssetModule assets, @Nonnull Decision decision) {
        AssetPack pack = find(assets, decision.pack());
        boolean out;
        try {
            out = pack != null && assets.getAssetPacks().remove(pack);
        } catch (Throwable t) {
            SafeLog.warn("[packs] " + decision.pack() + " could not be left out, so its content loads this start", t);
            return false;
        }
        if (!out || find(assets, decision.pack()) != null) {
            SafeLog.warn("[packs] " + decision.pack() + " could not be left out, so its content loads this start");
            return false;
        }
        forgetInEditor(pack.getName());
        close(pack);
        SafeLog.info("[packs] " + decision.pack() + " " + (decision.version() == null ? "?" : decision.version())
                + " is left out of this start; the boot warning says why");
        return true;
    }

    /** Drop the Asset Editor's source for a pack left out, as its own unregister listener does. Never throws. */
    private static void forgetInEditor(@Nonnull String packName) {
        try {
            AssetEditorPlugin editor = AssetEditorPlugin.get();
            DataSource source = editor == null ? null : editor.getDataSourceForPack(packName);
            if (source != null && editor.getDataSources().remove(source)) {
                source.shutdown();
            }
        } catch (Throwable t) {
            SafeLog.fine("[packs] the Asset Editor still lists " + packName + ": " + t.getMessage());
        }
    }

    /** Close a left-out pack's own file system (a zip or a jar; a folder has none). Never throws. */
    private static void close(@Nonnull AssetPack pack) {
        try {
            FileSystem fileSystem = pack.getFileSystem();
            if (fileSystem != null && fileSystem != FileSystems.getDefault() && fileSystem.isOpen()) {
                fileSystem.close();
            }
        } catch (Throwable t) {
            SafeLog.fine("[packs] " + pack.getName() + "'s file did not close cleanly: " + t.getMessage());
        }
    }

    /** Every {@code PackFloors} file in one registered pack into {@code rows} by id. */
    private static void readRows(@Nonnull AssetPack pack, @Nonnull Map<String, PackFloorAsset> rows) {
        readRows(pack.getRoot(), pack.getName(), rows);
    }

    /**
     * Every {@code Server/ZiggfreedCommon/PackFloors/**.json} under one pack's {@code root}, decoded with the store's
     * own codec exactly as the store would read it, into {@code rows} by lower-cased id (a later pack's same id
     * replaces an earlier one's, as the store's fold does). A file that is not a floor warns and decides nothing.
     */
    static void readRows(@Nonnull Path root, @Nonnull String packName, @Nonnull Map<String, PackFloorAsset> rows) {
        try {
            Path dir = root.resolve("Server");
            for (String part : PackFloorAsset.TYPE_ROOT.split("/")) {
                dir = dir.resolve(part);
            }
            if (!Files.isDirectory(dir)) {
                return;
            }
            try (Stream<Path> files = Files.walk(dir)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String name = file.getFileName().toString();
                    if (!name.toLowerCase(Locale.ROOT).endsWith(".json")) {
                        continue;
                    }
                    String id = name.substring(0, name.length() - ".json".length());
                    PackFloorAsset row = decode(id, Files.readString(file, StandardCharsets.UTF_8));
                    if (row != null) {
                        rows.put(lower(id), row);
                    } else {
                        SafeLog.warn("[packs] " + packName + ": the pack floor '" + id
                                + "' could not be read, so it decides nothing");
                    }
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("[packs] the pack floors in " + packName + " could not be read", t);
        }
    }

    /** One floor file's body, decoded as the store would; null when it is not one. */
    @Nullable
    static PackFloorAsset decode(@Nonnull String id, @Nonnull String body) {
        try {
            AssetExtraInfo.Data data = new AssetExtraInfo.Data(PackFloorAsset.class, id, null);
            return PackFloorAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(body), null,
                    new AssetExtraInfo<>(data));
        } catch (Exception e) {
            return null;
        }
    }

    @Nonnull
    private static Candidate candidate(@Nonnull AssetPack pack) {
        PluginManifest manifest = pack.getManifest();
        List<String> requires = new ArrayList<>();
        if (manifest != null && manifest.getDependencies() != null) {
            for (PluginIdentifier dependency : manifest.getDependencies().keySet()) {
                requires.add(dependency.toString());
            }
        }
        return new Candidate(pack.getName(), manifest == null ? null : manifest.getVersion(), fileOf(pack), requires,
                isCodeMod(pack.getName()));
    }

    /** Is a code plugin of this name loaded? A pack that is also a plugin keeps its assets. */
    private static boolean isCodeMod(@Nonnull String name) {
        try {
            PluginManager plugins = PluginManager.get();
            return plugins != null && plugins.getPlugin(PluginIdentifier.fromString(name)) != null;
        } catch (Throwable t) {
            return true;
        }
    }

    // ==================== the one answer ====================

    /**
     * Where the pack the floor file {@code rowId} names stands on this server now: {@code BELOW_FLOOR} for a pack left
     * out below its floor or running with its floor switched off, {@code CURRENT} at its floor or newer, {@code ABSENT}
     * when not installed, {@code UNKNOWN} when no floor of that id reads or the engine cannot be asked (and for a pack
     * left out only because it requires another, though itself at its floor). Never throws.
     */
    @Nonnull
    public static Standing standing(@Nonnull String rowId) {
        try {
            PackFloorAsset row = PackFloorConfig.getInstance().resolve(rowId);
            String packName = row == null ? null : row.pack();
            if (packName == null) {
                return Standing.UNKNOWN;
            }
            Decision out = LEFT_OUT.get(lower(packName));
            if (out != null) {
                return standingOf(row, out, false, null);
            }
            AssetModule assets = AssetModule.get();
            if (assets == null) {
                return Standing.UNKNOWN;
            }
            AssetPack pack = find(assets, packName);
            return standingOf(row, null, pack != null,
                    pack == null || pack.getManifest() == null ? null : pack.getManifest().getVersion());
        } catch (Throwable t) {
            return Standing.UNKNOWN;
        }
    }

    /**
     * The pure core of {@link #standing}: a pack this start left out ({@code leftOut}, whatever the engine lists now)
     * reads by the version it was left out at, so one below its floor stays {@code BELOW_FLOOR} and is never taken for
     * absent (a consumer that treats an absent companion as gone for good, refunding what it held, must not act on a
     * pack only waiting for its update); one left out only because it requires another, though itself at its floor,
     * reads {@code UNKNOWN}. Any other pack reads as the engine lists it.
     */
    @Nonnull
    static Standing standingOf(@Nonnull PackFloorAsset row, @Nullable Decision leftOut, boolean installed,
            @Nullable Semver version) {
        Semver floor = row.floor();
        if (floor == null) {
            return Standing.UNKNOWN;
        }
        if (leftOut != null) {
            Standing own = PackFloorRule.standing(true, PackFloorRule.parse(leftOut.version()), floor);
            return own == Standing.BELOW_FLOOR ? own : Standing.UNKNOWN;
        }
        return PackFloorRule.standing(installed, version, floor);
    }

    /** The floor file {@code rowId} as it reads now, or null. */
    @Nullable
    public static PackFloorAsset row(@Nonnull String rowId) {
        return PackFloorConfig.getInstance().resolve(rowId);
    }

    /** What this run decided, in order. */
    @Nonnull
    public static List<Decision> decisions() {
        return decisions;
    }

    /**
     * The pack a floor names, as an owner reads it in a log line: the floor's {@code Title} in the server's default
     * language once the language files have loaded, else the pack's engine name.
     */
    @Nonnull
    public static String titleText(@Nullable String titleKey, @Nonnull String pack) {
        try {
            I18nModule i18n = titleKey == null ? null : I18nModule.get();
            String text = i18n == null ? null : i18n.getMessage(I18nModule.DEFAULT_LANGUAGE, titleKey);
            return text == null || text.isBlank() ? pack : text;
        } catch (Throwable t) {
            return pack;
        }
    }

    // ==================== what the owner hears ====================

    /** One warning per decision, at boot, once the language files have loaded. Never throws. */
    public static void warnAtBoot() {
        for (Decision decision : decisions) {
            try {
                SafeLog.warn(logLine(decision, titleText(decision.title(), decision.pack()),
                        decision.line() == null ? null : titleText(decision.line(), "")));
            } catch (Throwable t) {
                SafeLog.fine("[packs] a pack floor line could not be written: " + t.getMessage());
            }
        }
    }

    /** The boot line for one decision, the pack's name and the row's line already in words. Pure. */
    @Nonnull
    static String logLine(@Nonnull Decision decision, @Nonnull String name, @Nullable String line) {
        String installed = name + " " + (decision.version() == null ? "?" : decision.version())
                + (decision.file() == null || decision.file().isBlank() ? "" : " (" + decision.file() + ")");
        String install = " Install " + name + " " + decision.floor() + " or newer.";
        String extra = line == null || line.isBlank() ? "" : " " + line.trim();
        return "[packs] " + installed + switch (decision.outcome()) {
            case LEFT_OUT -> " is older than " + decision.floor() + ", the oldest version this server's mods work "
                    + "with, so none of its content loads this start." + install + extra;
            case LEFT_OUT_WITH -> " requires " + decision.because() + ", which is left out below its floor, so none "
                    + "of its content loads this start either. Update both.";
            case RUNS_SWITCHED_OFF -> " is older than " + decision.floor() + ", the oldest version this server's mods "
                    + "work with, but its floor is switched off in mods/ziggfreedcommon/" + PackFloorConfig.FILE
                    + ", so its old content runs and may pay old rewards into this version." + install + extra;
            case RUNS_CANNOT -> " is older than " + decision.floor() + ", the oldest version this server's mods work "
                    + "with, but " + (decision.because() == null ? "it is a code mod" : "the code mod "
                    + decision.because() + " requires it") + ", so its content cannot be left out and runs." + install
                    + extra;
            case RUNS_FAILED -> " is older than " + decision.floor() + ", the oldest version this server's mods work "
                    + "with, but it could not be taken off the engine's pack list, so its content runs." + install
                    + extra;
        };
    }

    /** {@link #tellOperator(PlayerRef)} for the player a ready event names, read on its own world thread. */
    public static void tellOperator(@Nullable Ref<EntityStore> ref) {
        try {
            if (ref != null && ref.isValid() && !decisions.isEmpty()) {
                tellOperator(PlayerAccess.playerRef(ref.getStore(), ref));
            }
        } catch (Throwable t) {
            SafeLog.fine("[packs] a pack floor line could not be sent: " + t.getMessage());
        }
    }

    /**
     * Tell a server operator who joins, once a run, about every pack below its floor: one chat line a pack. Anyone
     * else hears nothing. Never throws.
     */
    public static void tellOperator(@Nullable PlayerRef player) {
        try {
            if (player == null || decisions.isEmpty() || !ServerOperators.isOperator(player)
                    || !TOLD.add(player.getUuid())) {
                return;
            }
            for (Decision decision : decisions) {
                player.sendMessage(chatLine(decision));
            }
        } catch (Throwable t) {
            SafeLog.fine("[packs] a pack floor line could not be sent: " + t.getMessage());
        }
    }

    /** The operator's chat line for one decision: the pack, its version, the floor, and the row's own line. */
    @Nonnull
    static Message chatLine(@Nonnull Decision decision) {
        Message name = decision.title() == null ? Msg.raw(decision.pack()) : Msg.key(decision.title());
        String version = decision.version() == null ? "?" : decision.version();
        Message line = switch (decision.outcome()) {
            case LEFT_OUT -> Msg.key("ziggfreedcommon.packs.floor.left_out", name, version, decision.floor());
            case LEFT_OUT_WITH -> Msg.key("ziggfreedcommon.packs.floor.left_out_with", Msg.raw(decision.pack()),
                    version, decision.because() == null ? "" : decision.because());
            case RUNS_SWITCHED_OFF -> Msg.key("ziggfreedcommon.packs.floor.switched_off", name, version,
                    decision.floor());
            case RUNS_CANNOT, RUNS_FAILED -> Msg.key("ziggfreedcommon.packs.floor.cannot", name, version,
                    decision.floor());
        };
        if (decision.line() != null && decision.outcome() != Outcome.LEFT_OUT_WITH) {
            line = line.insert(" ").insert(Msg.key(decision.line()));
        }
        return line;
    }

    // ==================== helpers ====================

    @Nullable
    private static AssetPack find(@Nonnull AssetModule assets, @Nonnull String name) {
        for (AssetPack pack : assets.getAssetPacks()) {
            if (name.equalsIgnoreCase(pack.getName())) {
                return pack;
            }
        }
        return null;
    }

    @Nullable
    private static String fileOf(@Nonnull AssetPack pack) {
        Path location = pack.getPackLocation();
        Path file = location == null ? null : location.getFileName();
        return file == null ? null : file.toString();
    }

    @Nonnull
    private static String lower(@Nonnull String s) {
        return s.trim().toLowerCase(Locale.ROOT);
    }
}
