package com.ziggfreed.common.ui.page;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.icon.Portraits;
import com.ziggfreed.common.icon.Textures;
import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.kit.Plate;
import com.ziggfreed.common.ui.kit.PlatePainter;
import com.ziggfreed.common.util.Internal;

/**
 * A {@link PlateComposition} read onto a plate of any size, as the kit's {@code PlatePainter.paintLayers} draws it: its
 * texture (left out when the game does not ship it), its flat fill (the sky's bottom colour, else its {@code Background},
 * else the page's accent darkened, else none), its sky (the sky's top colour), its glow fitted onto the plate
 * ({@link PlatePainter#fitGlow}) and its pictures, each kept on the plate by the kit's one clamp
 * ({@link PlatePainter#placePicture}), an item's own icon or an NPC role's portrait, unknown ones skipped, the first
 * {@link PlateComposition#MAX_PICTURES} drawn. With no composition the plate is plain: the accent darkened, nothing on
 * it. A banner (a track's page) and any other plate a page composes read it here.
 *
 * @param pictures the placed pictures, in the order the composition writes them
 */
@Internal
public record ComposedPlate(@Nullable String artTexture, @Nullable String fillHex, @Nullable String skyHex,
        @Nullable Plate.Light glow, @Nonnull List<Placed> pictures) implements Plate.Layers {

    /** The share of an accent a plate's derived fill keeps: the accent darkened to a ground words read on. */
    public static final double DERIVED_FILL_SHARE = 0.35;

    /** An unwritten glow's side. */
    public static final int GLOW_SIZE = 240;

    public ComposedPlate {
        pictures = pictures == null ? List.of() : List.copyOf(pictures);
    }

    /** One box on the plate, by its top-left corner. */
    public record Box(int x, int y, int width, int height) implements Plate.Box {
    }

    /** One soft light on the plate. */
    public record Light(@Nonnull String colorHex, @Nonnull Box box) implements Plate.Light {
    }

    /** One picture on the plate: its texture, its box, and whether it is a portrait. */
    public record Placed(@Nonnull String iconPath, @Nonnull Box box, boolean portrait) implements Plate.Picture {
    }

    /**
     * {@code composition} read onto a {@code width} x {@code height} plate with the server's own pictures: an item's icon
     * ({@link ItemIds#iconPath}), a role's portrait ({@link Portraits#forRole}) and a texture the game ships.
     *
     * @param accent the page's colour a plain plate's fill darkens (a {@code #rrggbb}; null for none)
     */
    @Nonnull
    public static ComposedPlate of(@Nullable PlateComposition composition, @Nullable String accent, int width,
            int height) {
        return of(composition, accent, width, height, ItemIds::iconPath, ComposedPlate::portraitPath,
                ComposedPlate::textureShips);
    }

    /** {@link #of(PlateComposition, String, int, int)} over injected readings (a test's). */
    @Nonnull
    public static ComposedPlate of(@Nullable PlateComposition composition, @Nullable String accent, int width,
            int height, @Nonnull Function<String, String> itemIcons, @Nonnull Function<String, String> portraits,
            @Nonnull Predicate<String> textureShips) {
        if (composition == null) {
            return new ComposedPlate(null, darken(accent), null, null, List.of());
        }
        List<Placed> placed = new ArrayList<>();
        for (PlateComposition.Placement placement : composition.items()) {
            if (placed.size() >= PlateComposition.MAX_PICTURES) {
                break;
            }
            String item = placement.item();
            boolean portrait = item == null;
            String icon = safely(portrait ? portraits : itemIcons, portrait ? placement.npc() : item);
            if (icon == null) {
                continue;
            }
            placed.add(PlatePainter.placePicture(placement.x(), placement.y(), placement.size(), width, height,
                    (x, y, w, h) -> new Placed(icon, new Box(x, y, w, h), portrait)));
        }
        return ground(composition, accent, width, height, textureShips, placed);
    }

    /**
     * Where a plate puts pictures when its composition places none (or there is none): the shipped track categories'
     * three, a little right of a banner's middle.
     */
    static final List<Place> DEFAULT_PLACES = List.of(new Place(580, 14, 72), new Place(665, 18, 72),
            new Place(752, 16, 72));

    /** One place a picture goes, by its top-left corner and side, as written (null for the kit's own). */
    record Place(@Nullable Integer x, @Nullable Integer y, @Nullable Integer size) {
    }

    /**
     * {@code composition} read onto a {@code width} x {@code height} plate as {@link #of(PlateComposition, String, int,
     * int)} reads it, its pictures {@code items} in place of its own: the first item the server pictures takes the
     * composition's first place, the next its second, and so on, so one composition serves many plates that each show
     * their own (a track's banner under its category's). An item the server lacks is skipped, a place left over stays
     * empty, and a composition that places no pictures (or none at all) lends the kit's {@link #DEFAULT_PLACES}. With
     * no item the server pictures, the composition's own pictures stand.
     */
    @Nonnull
    public static ComposedPlate of(@Nullable PlateComposition composition, @Nonnull List<String> items,
            @Nullable String accent, int width, int height) {
        return of(composition, items, accent, width, height, ItemIds::iconPath, ComposedPlate::portraitPath,
                ComposedPlate::textureShips);
    }

    /** {@link #of(PlateComposition, List, String, int, int)} over injected readings (a test's). */
    @Nonnull
    public static ComposedPlate of(@Nullable PlateComposition composition, @Nonnull List<String> items,
            @Nullable String accent, int width, int height, @Nonnull Function<String, String> itemIcons,
            @Nonnull Function<String, String> portraits, @Nonnull Predicate<String> textureShips) {
        List<Place> places = new ArrayList<>();
        if (composition != null) {
            for (PlateComposition.Placement placement : composition.items()) {
                places.add(new Place(placement.x(), placement.y(), placement.size()));
            }
        }
        if (places.isEmpty()) {
            places.addAll(DEFAULT_PLACES);
        }
        List<Placed> placed = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (String item : items) {
            if (placed.size() >= Math.min(places.size(), PlateComposition.MAX_PICTURES)) {
                break;
            }
            String key = item == null || item.isBlank() ? null : item.trim().toLowerCase(Locale.ROOT);
            if (key == null || seen.contains(key)) {
                continue;
            }
            seen.add(key);
            String icon = safely(itemIcons, item.trim());
            if (icon == null) {
                continue;
            }
            Place place = places.get(placed.size());
            placed.add(PlatePainter.placePicture(place.x(), place.y(), place.size(), width, height,
                    (x, y, w, h) -> new Placed(icon, new Box(x, y, w, h), false)));
        }
        if (placed.isEmpty()) {
            return of(composition, accent, width, height, itemIcons, portraits, textureShips);
        }
        if (composition == null) {
            return new ComposedPlate(null, darken(accent), null, null, placed);
        }
        return ground(composition, accent, width, height, textureShips, placed);
    }

    /** {@code composition}'s ground (its texture, fill, sky and glow) under {@code placed}. */
    @Nonnull
    private static ComposedPlate ground(@Nonnull PlateComposition composition, @Nullable String accent, int width,
            int height, @Nonnull Predicate<String> textureShips, @Nonnull List<Placed> placed) {
        String derived = darken(accent);
        PlateComposition.Gradient sky = composition.gradient();
        String fill = sky != null ? sky.bottom()
                : composition.background() != null ? composition.background() : derived;
        String texture = composition.backgroundTexture();
        String art = texture != null && ships(textureShips, texture) ? texture : null;
        return new ComposedPlate(art, fill, sky == null ? null : sky.top(), glow(composition.glow(), width, height),
                placed);
    }

    /** The plate's glow fitted onto it, or null for none or one that would not show. */
    @Nullable
    private static Light glow(@Nullable PlateComposition.Glow glow, int width, int height) {
        if (glow == null || glow.color() == null) {
            return null;
        }
        Box box = PlatePainter.fitGlow(glow.x() == null ? 0 : glow.x(), glow.y() == null ? 0 : glow.y(),
                glow.size() == null ? GLOW_SIZE : Math.max(1, glow.size()), width, height, Box::new);
        return box == null ? null : new Light(glow.color(), box);
    }

    /**
     * {@code hex} darkened to {@link #DERIVED_FILL_SHARE} of itself: a plain plate's fill under a page's accent, so
     * light words read on it; null for no colour.
     */
    @Nullable
    public static String darken(@Nullable String hex) {
        if (hex == null || !UiRetint.isSixDigitHex(hex)) {
            return null;
        }
        int rgb = Integer.parseInt(hex.substring(1), 16);
        int r = (int) Math.round(((rgb >> 16) & 0xff) * DERIVED_FILL_SHARE);
        int g = (int) Math.round(((rgb >> 8) & 0xff) * DERIVED_FILL_SHARE);
        int b = (int) Math.round((rgb & 0xff) * DERIVED_FILL_SHARE);
        return String.format(Locale.ROOT, "#%02x%02x%02x", r, g, b);
    }

    /** A role's portrait still, or null for no role. */
    @Nullable
    static String portraitPath(@Nullable String roleId) {
        IconSpec portrait = roleId == null ? null : Portraits.forRole(roleId);
        return portrait == null ? null : portrait.texturePath();
    }

    /** Does the game ship this Common-rooted texture, or its {@code @2x} twin? False in a JVM with no asset registry. */
    static boolean textureShips(@Nonnull String path) {
        return Textures.ships(path);
    }

    @Nullable
    private static String safely(@Nonnull Function<String, String> reading, @Nullable String id) {
        if (id == null) {
            return null;
        }
        try {
            return reading.apply(id);
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean ships(@Nonnull Predicate<String> textureShips, @Nonnull String texture) {
        try {
            return textureShips.test(texture);
        } catch (Throwable t) {
            return false;
        }
    }
}
