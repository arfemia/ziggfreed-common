package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.common.map.IWeightedMap;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.asset.type.environment.config.WeatherForecast;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition: the weather where the entity stands, or the odds of the weather its world rolls there as the
 * next in-game hour turns (a forecast), registered into the engine's entity condition map as {@value #TYPE_NAME}
 * (R700). {@code Inverse} turns it about.
 *
 * <p><b>Which weather counts.</b> A weather asset counts when its own native {@code Tags} carry one of {@code Tags} (a
 * category such as {@code Rain} or {@code Snow}, a value such as {@code Storm}, {@code Sunny}, {@code Cloudy} or
 * {@code Foggy}, or {@code Category=Value}, as the engine expands a tag), or when its id is one of {@code Weathers}
 * (any case). A pack's own weather opts in with a tag of its own (R751), never a list kept here.
 *
 * <p><b>Now.</b> The world's weather at the entity's environment as the engine resolves it: a forced weather first, the
 * hour's roll for that environment else ({@code WeatherResource.getEffectiveWeatherIndex}).
 *
 * <p><b>Forecast.</b> The engine rolls the next hour's weather only as the hour turns, from the environment's table
 * for that hour, seeded by the moment of the turn, so what can be known ahead is the odds: with {@code Forecast} the
 * condition reads the coming hour's table at the entity's environment ({@code Environment.getWeatherForecast}) and
 * holds when the named weathers' share of it reaches {@code Chance} (one half unwritten), or with {@code MostLikely}
 * when the single likeliest weather is one named. A world whose weather is forced keeps it, so its forecast is that
 * weather, certain. {@code MinutesBeforeTurn} keeps a forecast to the last that many game minutes of the hour (a
 * warning shortly before the weather turns).
 *
 * <pre>{@code
 * { "Id": "ZigWeather", "Tags": [ "Rain" ] }                                          // it is raining here
 * { "Id": "ZigWeather", "Tags": [ "Rain" ], "Forecast": true, "MostLikely": true }    // rain is likeliest next hour
 * { "Id": "ZigWeather", "Tags": [ "Rain" ], "Forecast": true, "MinutesBeforeTurn": 15 }
 * }</pre>
 */
@Internal
public final class ZigWeatherCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigWeather";

    /** The share of the coming hour's table the named weathers must reach when {@code Chance} is unwritten. */
    public static final double DEFAULT_CHANCE = 0.5;

    /** Game minutes in an hour. */
    static final int MINUTES_PER_HOUR = 60;

    @Nullable private String[] tags;
    @Nullable private String[] weathers;
    @Nullable private Boolean forecast;
    @Nullable private Double chance;
    @Nullable private Boolean mostLikely;
    @Nullable private Integer minutesBeforeTurn;

    private static final class Holder {
        static final BuilderCodec<ZigWeatherCondition> CODEC = BuilderCodec.builder(
                        ZigWeatherCondition.class, ZigWeatherCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the weather where the entity stands is one named, or with Forecast while "
                        + "the weather the world rolls there next hour is likely to be.")
                .append(new KeyedCodec<>("Tags", Codec.STRING_ARRAY, false), (c, v) -> c.tags = v, c -> c.tags)
                .documentation("Weather asset tags, any of which counts: a category (Rain, Snow), a value (Storm, "
                        + "Sunny, Cloudy, Foggy) or Category=Value, as the weather files carry them. None when "
                        + "unauthored.")
                .add()
                .append(new KeyedCodec<>("Weathers", Codec.STRING_ARRAY, false),
                        (c, v) -> c.weathers = v, c -> c.weathers)
                .documentation("Weather ids, any case, each of which counts beside the tags. None when unauthored.")
                .add()
                .append(new KeyedCodec<>("Forecast", Codec.BOOLEAN, false), (c, v) -> c.forecast = v, c -> c.forecast)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: read the odds of the weather the world rolls as the next hour turns, at the "
                        + "entity's environment, instead of the weather now. False when unauthored.")
                .add()
                .append(new KeyedCodec<>("Chance", Codec.DOUBLE, false), (c, v) -> c.chance = v, c -> c.chance)
                .metadata(EditorSchema.defaultValue(DEFAULT_CHANCE))
                .documentation("With Forecast: the share of the coming hour's odds the named weathers must reach, 0 "
                        + "to 1. 0.5 when unauthored.")
                .add()
                .append(new KeyedCodec<>("MostLikely", Codec.BOOLEAN, false),
                        (c, v) -> c.mostLikely = v, c -> c.mostLikely)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("With Forecast: hold when the single likeliest weather of the coming hour is one named, "
                        + "instead of reading Chance. False when unauthored.")
                .add()
                .append(new KeyedCodec<>("MinutesBeforeTurn", Codec.INTEGER, false),
                        (c, v) -> c.minutesBeforeTurn = v, c -> c.minutesBeforeTurn)
                .documentation("With Forecast: hold only in the last this many game minutes before the hour turns. "
                        + "The whole hour when unauthored or 0.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigWeatherCondition> codec() {
        return Holder.CODEC;
    }

    /** The share the named weathers must reach, held to [0, 1]. */
    double chance() {
        return chance == null || !Double.isFinite(chance) ? DEFAULT_CHANCE : Math.max(0.0, Math.min(1.0, chance));
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            WeatherResource weather = componentAccessor.getResource(WeatherResource.getResourceType());
            if (weather == null) {
                return false;
            }
            int forced = weather.getForcedWeatherIndex();
            boolean ahead = Boolean.TRUE.equals(forecast);
            if (ahead && !inWindow(minuteOfHour(componentAccessor), minutesBeforeTurn)) {
                return false;
            }
            if (forced != Weather.UNKNOWN_ID) {
                return names(forced);
            }
            int environment = environmentAt(componentAccessor, ref);
            if (environment == AssetMapWithIndexes.NOT_FOUND) {
                return false;
            }
            if (!ahead) {
                return names(weather.getEffectiveWeatherIndex(environment));
            }
            return forecastHolds(componentAccessor, environment);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Whether the coming hour's table at {@code environment} gives the named weathers what this condition asks. */
    private boolean forecastHolds(@Nonnull ComponentAccessor<EntityStore> accessor, int environment) {
        Environment env = Environment.getAssetMap().getAsset(environment);
        WorldTimeResource time = accessor.getResource(WorldTimeResource.getResourceType());
        if (env == null || time == null) {
            return false;
        }
        IWeightedMap<WeatherForecast> table = env.getWeatherForecast((time.getCurrentHour() + 1) % 24);
        if (table == null) {
            return false;
        }
        List<double[]> rows = new ArrayList<>(table.size());
        table.forEachEntry((entry, weight) -> {
            if (entry != null) {
                rows.add(new double[] { weight, names(entry.getWeatherIndex()) ? 1.0 : 0.0 });
            }
        });
        double[] weights = new double[rows.size()];
        boolean[] named = new boolean[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            weights[i] = rows.get(i)[0];
            named[i] = rows.get(i)[1] > 0.0;
        }
        return oddsHold(weights, named, Boolean.TRUE.equals(mostLikely), chance());
    }

    /** Whether the weather at {@code index} is one this condition names, by its tags or its id. */
    private boolean names(int index) {
        if (index == AssetMapWithIndexes.NOT_FOUND || index == Weather.UNKNOWN_ID) {
            return false;
        }
        var map = Weather.getAssetMap();
        if (tags != null) {
            for (String tag : tags) {
                if (tag == null || tag.isBlank()) {
                    continue;
                }
                var tagged = map.getIndexesForTag(AssetRegistry.getTagIndex(tag.trim()));
                if (tagged != null && tagged.contains(index)) {
                    return true;
                }
            }
        }
        if (weathers != null) {
            Weather asset = map.getAsset(index);
            String id = asset != null ? asset.getId() : null;
            if (id != null) {
                String folded = id.toLowerCase(Locale.ROOT);
                for (String wanted : weathers) {
                    if (wanted != null && folded.equals(wanted.trim().toLowerCase(Locale.ROOT))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The environment index at the entity's feet, off its chunk section; {@code NOT_FOUND} when it cannot be read. */
    private static int environmentAt(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        TransformComponent transform = accessor.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return AssetMapWithIndexes.NOT_FOUND;
        }
        Ref<ChunkStore> section = transform.getSectionRef();
        if (section == null || !section.isValid()) {
            return AssetMapWithIndexes.NOT_FOUND;
        }
        ChunkStore chunks = accessor.getExternalData().getWorld().getChunkStore();
        EnvironmentSection environments = chunks.getStore().getComponent(section, EnvironmentSection.getComponentType());
        if (environments == null) {
            return AssetMapWithIndexes.NOT_FOUND;
        }
        Vector3d at = transform.getPosition();
        return environments.get((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
    }

    /** The game minute of the current hour in the entity's world, 0 when it cannot be read. */
    private static int minuteOfHour(@Nonnull ComponentAccessor<EntityStore> accessor) {
        WorldTimeResource time = accessor.getResource(WorldTimeResource.getResourceType());
        LocalDateTime now = time != null ? time.getGameDateTime() : null;
        return now != null ? now.getMinute() : 0;
    }

    /**
     * Whether a forecast read at game minute {@code minute} of the hour lies in the last {@code minutesBeforeTurn}
     * minutes before the turn; always, with none (null or 0 and less). Pure.
     */
    static boolean inWindow(int minute, @Nullable Integer minutesBeforeTurn) {
        if (minutesBeforeTurn == null || minutesBeforeTurn <= 0) {
            return true;
        }
        return MINUTES_PER_HOUR - minute <= minutesBeforeTurn;
    }

    /**
     * Whether a table of {@code weights}, of which {@code named} marks the weathers asked about, gives them what is
     * asked: with {@code mostLikely} the heaviest weight is a named one (a tie with any named one counts), else the
     * named weights' share of the whole reaches {@code chance}. An empty or weightless table holds nothing. Pure.
     */
    static boolean oddsHold(@Nonnull double[] weights, @Nonnull boolean[] named, boolean mostLikely, double chance) {
        double total = 0.0;
        double matched = 0.0;
        double heaviest = 0.0;
        double heaviestNamed = -1.0;
        for (int i = 0; i < weights.length; i++) {
            double w = Double.isFinite(weights[i]) ? Math.max(0.0, weights[i]) : 0.0;
            total += w;
            heaviest = Math.max(heaviest, w);
            if (named[i]) {
                matched += w;
                heaviestNamed = Math.max(heaviestNamed, w);
            }
        }
        if (!(total > 0.0)) {
            return false;
        }
        if (mostLikely) {
            return heaviestNamed > 0.0 && heaviestNamed >= heaviest;
        }
        return matched / total >= chance;
    }
}
