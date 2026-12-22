package com.ziggfreed.common.objectives.title;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.util.Internal;

/**
 * {@code mods/ziggfreedcommon/titles.json} as the Titles owner form edits it: one entry per title, its switch, its
 * place in the picker and whether it stays a secret, and the file's two reserved settings, {@value
 * TitleOwnerLayers#CHAT_KEY} (a title in chat) and {@value TitleOwnerLayers#AUTO_SHOW_KEY} (a title a player earns
 * showing itself while they show none).
 *
 * <p>The listing is the titles in force less any that is {@code Abstract} (a skeleton another title or a generator
 * stands on), read off the encoded title so it holds the day that leaf exists on the codec, and holds today too (an
 * entry with no such leaf is simply listed). A title a generator mints is a real title and is listed through the
 * store's own fold, which already holds it; an owner entry written for it follows the store's fold of the owner layer
 * over the generated one.
 */
@Internal
public final class TitleOwnerForm {

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + TitleOwnerLayers.TITLES_FILE;

    private TitleOwnerForm() {
    }

    /** The binding of {@code titles.json}, edited one title at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        TitleConfig config = TitleConfig.getInstance();
        OwnerFileBinding.Entries plain = OwnerFileBinding.entriesOf(config, TitleAsset.CODEC);
        OwnerFileBinding.Below titles = OwnerFileBinding.belowFrom(config, TitleAsset.CODEC);
        return OwnerFileBinding.builder(BINDING, () -> TitleOwnerLayers.directory().resolve(TitleOwnerLayers.TITLES_FILE))
                .reserved(TitleOwnerLayers.CHAT_KEY)
                .reserved(TitleOwnerLayers.AUTO_SHOW_KEY)
                .below((entry, path) -> entry != null ? titles.read(entry, path) : switchDefault(path))
                .entries(new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        List<String> out = new ArrayList<>();
                        for (String id : plain.ids()) {
                            BsonDocument doc = plain.resolved(id);
                            if (doc != null && !isAbstract(doc)) {
                                out.add(id);
                            }
                        }
                        return out;
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String id) {
                        return plain.hasBelow(id);
                    }

                    @Override
                    @Nullable
                    public BsonDocument resolved(@Nonnull String id) {
                        BsonDocument doc = plain.resolved(id);
                        return doc == null || isAbstract(doc) ? null : doc;
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return plain.accepts(id);
                    }

                    @Override
                    public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                        return plain.put(file, id, leaves);
                    }

                    @Override
                    public boolean remove(@Nonnull Path file, @Nonnull String id) {
                        return plain.remove(file, id);
                    }
                })
                .reload(TitleOwnerLayers::reload)
                .build();
    }

    /** Is this encoded title a skeleton (an {@code Abstract} of true)? */
    static boolean isAbstract(@Nonnull BsonDocument title) {
        BsonValue value = title.get("Abstract");
        return value != null && value.isBoolean() && value.asBoolean().getValue();
    }

    /**
     * A file-level switch's default, as it reads unwritten: the chat switch off, the show-itself switch on. Any other
     * file-level path has none.
     */
    @Nullable
    private static Object switchDefault(@Nonnull String path) {
        if (TitleOwnerLayers.CHAT_KEY.equals(path)) {
            return Boolean.FALSE;
        }
        return TitleOwnerLayers.AUTO_SHOW_KEY.equals(path) ? Boolean.TRUE : null;
    }
}
