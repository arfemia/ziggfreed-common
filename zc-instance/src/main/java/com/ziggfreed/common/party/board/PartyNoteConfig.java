package com.ziggfreed.common.party.board;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The {@code defaults < pack < owner} fold of the party board's set notes ({@link PartyNoteAsset}), keyed by note id.
 * The owner layer is {@code mods/ziggfreedcommon/}{@value #OWNER_FILE}: each top-level entry is a note id and the leaves
 * it should read differently ({@code Enabled}, {@code Order}, {@code TextKey}), decoded over the packs' own answer
 * through the same codec; the Party Notes owner form writes it.
 */
@Internal
public final class PartyNoteConfig extends AbstractKeyedAssetConfig<PartyNoteAsset> {

    /** The owner file over the notes. */
    public static final String OWNER_FILE = "party-notes.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + OWNER_FILE;

    private static final PartyNoteConfig INSTANCE = new PartyNoteConfig();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private PartyNoteConfig() {
    }

    @Nonnull
    public static PartyNoteConfig getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file being read. */
    @Nonnull
    public static Path file() {
        return directory.resolve(OWNER_FILE);
    }

    /** (Re)read the owner file into the owner layer. From the store's own load event, after the packs. */
    public static void reloadOwner() {
        OwnerLayerReader.apply("party", file(), PartyNoteAsset.class, PartyNoteAsset.CODEC, INSTANCE,
                "party note");
    }

    /** The binding of {@code party-notes.json}, edited one note at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OwnerFileBinding.keyedStore(BINDING, PartyNoteConfig::file, INSTANCE, PartyNoteAsset.CODEC,
                PartyNoteConfig::reloadOwner);
    }

    /** The notes a poster is offered, in order: switched on, with words. */
    @Nonnull
    public List<PartyNoteAsset> offered() {
        List<PartyNoteAsset> out = new ArrayList<>();
        for (Map.Entry<String, PartyNoteAsset> entry : all().entrySet()) {
            PartyNoteAsset note = entry.getValue();
            if (note != null && note.getId() != null && note.offered()) {
                out.add(note);
            }
        }
        out.sort(Comparator.comparingInt(PartyNoteAsset::order)
                .thenComparing(note -> note.getId().toLowerCase(Locale.ROOT)));
        return out;
    }

    /** The offered note of this id (any case), or null. */
    @Nullable
    public PartyNoteAsset offered(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        PartyNoteAsset note = resolve(id.trim());
        return note != null && note.offered() ? note : null;
    }
}
