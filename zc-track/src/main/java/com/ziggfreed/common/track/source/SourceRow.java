package com.ziggfreed.common.track.source;

import java.io.IOException;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDouble;
import org.bson.BsonValue;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.WrappedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.NumberSchema;
import com.hypixel.hytale.codec.schema.config.Schema;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.track.curve.PaceTable;

/**
 * One row of a {@link TrackSourceAsset}'s {@code Rows}: what a matching moment pays, and the level it waits for.
 * Written as a bare number (the {@code Xp}) or as a group:
 *
 * <pre>{@code
 * "Rows": { "Ore_Iron*": { "Xp": 50, "Level": 10 }, "Rock_*": 3, "Trork_*": { "PerAmount": 1.5 } }
 * }</pre>
 *
 * <p>{@code Xp} pays once per moment, {@code PerAmount} once per unit of the moment's amount (a hit's damage, a
 * distance walked, a craft's count), {@code PerMaxHealth} once per point of the target's maximum health (a kill
 * paying the creature's health bar); a row writing several pays them all, held at its {@code Max} (or the source's)
 * when one is written. {@code Level} is a soft gate on the track's
 * current level: below it this row stands aside and the next row matching the same moment pays instead, so nothing
 * is ever refused, only paid at the rate already reached.
 */
public final class SourceRow {

    @Nullable protected Double xp;
    @Nullable protected Double perAmount;
    @Nullable protected Double perMaxHealth;
    @Nullable protected Double max;
    @Nullable protected Integer level;
    @Nullable protected Double minutes;
    @Nullable protected Double minutesPerAmount;

    public static final BuilderCodec<SourceRow> CODEC = BuilderCodec.builder(SourceRow.class, SourceRow::new)
            .documentation("What a matching moment pays, and the level it waits for. A bare number is its Xp.")
            .appendInherited(new KeyedCodec<>("Xp", Codec.DOUBLE, false),
                    (o, v) -> o.xp = v, o -> o.xp, (o, p) -> o.xp = p.xp)
            .metadata(EditorSchema.defaultValue(0.0))
            .documentation("What each matching moment pays, once per moment. 0 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("PerAmount", Codec.DOUBLE, false),
                    (o, v) -> o.perAmount = v, o -> o.perAmount, (o, p) -> o.perAmount = p.perAmount)
            .metadata(EditorSchema.defaultValue(0.0))
            .documentation("What each unit of the moment's amount pays: a hit's damage (capped at what the target "
                    + "had left), a distance, a craft's count. 0 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("PerMaxHealth", Codec.DOUBLE, false),
                    (o, v) -> o.perMaxHealth = v, o -> o.perMaxHealth, (o, p) -> o.perMaxHealth = p.perMaxHealth)
            .metadata(EditorSchema.defaultValue(0.0))
            .documentation("What each point of the target's maximum health pays, read when the moment happens: 1 "
                    + "on a kill pays the creature's whole health bar, 0.25 a quarter of it. Only a moment that names "
                    + "the creature it happened to (a kill, a hit) has one. 0 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Minutes", Codec.DOUBLE, false),
                    (o, v) -> o.minutes = v, o -> o.minutes, (o, p) -> o.minutes = p.minutes)
            .metadata(EditorSchema.defaultValue(0.0))
            .documentation("What each matching moment pays, as minutes of the track's Pace at the player's level: "
                    + "that many minutes of a focused hour, paid at the band the player stands in, so the row "
                    + "rises with the skill instead of staying flat. A row writes Minutes or Xp, never both (and "
                    + "never PerAmount or PerMaxHealth beside it). 0 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("MinutesPerAmount", Codec.DOUBLE, false),
                    (o, v) -> o.minutesPerAmount = v, o -> o.minutesPerAmount,
                    (o, p) -> o.minutesPerAmount = p.minutesPerAmount)
            .metadata(EditorSchema.defaultValue(0.0))
            .documentation("What each unit of the moment's amount pays, as minutes of the track's Pace at the "
                    + "player's level (PerAmount's counterpart for a row priced in minutes): a point of damage "
                    + "survived, a percent of fall resistance. Never beside Xp, PerAmount or PerMaxHealth. 0 when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Max", Codec.DOUBLE, false),
                    (o, v) -> o.max = v, o -> o.max, (o, p) -> o.max = p.max)
            .metadata(EditorSchema.defaultValue(0.0))
            .documentation("The most one moment pays from this row, whatever its Xp, PerAmount and PerMaxHealth "
                    + "add up to: a cap on a boss's huge health bar. Unauthored, the source's own Max; 0 or less "
                    + "there too sets no limit.").add()
            .appendInherited(new KeyedCodec<>("Level", Codec.INTEGER, false),
                    (o, v) -> o.level = v, o -> o.level, (o, p) -> o.level = p.level)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("The track level this row waits for: below it the next row matching the same moment "
                    + "pays instead (a broader pattern, or nothing), so nothing is refused. 0 or unauthored waits "
                    + "for nothing.").add()
            .build();

    /** A row written as a bare number or as a group: what {@code Rows} maps each pattern to. */
    public static final Codec<SourceRow> NUMBER_OR_ROW = new NumberOrRowCodec();

    public SourceRow() {
    }

    /** Java-side factory; nulls stay unauthored. */
    @Nonnull
    public static SourceRow of(@Nullable Double xp, @Nullable Double perAmount, @Nullable Integer level) {
        return of(xp, perAmount, null, null, level);
    }

    /** Java-side factory with every leaf; nulls stay unauthored. */
    @Nonnull
    public static SourceRow of(@Nullable Double xp, @Nullable Double perAmount, @Nullable Double perMaxHealth,
            @Nullable Double max, @Nullable Integer level) {
        SourceRow row = new SourceRow();
        row.xp = xp;
        row.perAmount = perAmount;
        row.perMaxHealth = perMaxHealth;
        row.max = max;
        row.level = level;
        return row;
    }

    /** Java-side factory for a row priced in minutes of the Pace; nulls stay unauthored. */
    @Nonnull
    public static SourceRow ofMinutes(@Nullable Double minutes, @Nullable Double minutesPerAmount,
            @Nullable Double max, @Nullable Integer level) {
        SourceRow row = new SourceRow();
        row.minutes = minutes;
        row.minutesPerAmount = minutesPerAmount;
        row.max = max;
        row.level = level;
        return row;
    }

    /** {@code flat} with its minutes leaves set to the given ones (a source's top-level row). */
    @Nonnull
    static SourceRow merged(@Nonnull SourceRow flat, @Nullable Double minutes, @Nullable Double minutesPerAmount) {
        SourceRow row = of(flat.xp, flat.perAmount, flat.perMaxHealth, flat.max, flat.level);
        row.minutes = minutes;
        row.minutesPerAmount = minutesPerAmount;
        return row;
    }

    /** This row with {@code sourceMax} as its {@code Max} when it writes none of its own (the source's cap). */
    @Nonnull
    public SourceRow withDefaultMax(@Nullable Double sourceMax) {
        if (max != null || sourceMax == null) {
            return this;
        }
        SourceRow row = of(xp, perAmount, perMaxHealth, sourceMax, level);
        row.minutes = minutes;
        row.minutesPerAmount = minutesPerAmount;
        return row;
    }

    /** What each moment pays, 0 or more. */
    public double xp() {
        return clean(xp);
    }

    /** What each unit of the moment's amount pays, 0 or more. */
    public double perAmount() {
        return clean(perAmount);
    }

    /** What each point of the target's maximum health pays, 0 or more. */
    public double perMaxHealth() {
        return clean(perMaxHealth);
    }

    /** The minutes of Pace each moment pays, as written (0 or more), whether or not the row also writes a flat leaf. */
    public double minutes() {
        return clean(minutes);
    }

    /** The minutes of Pace each unit of the moment's amount pays, as written (0 or more). */
    public double minutesPerAmount() {
        return clean(minutesPerAmount);
    }

    /** Does this row write a flat leaf (Xp, PerAmount or PerMaxHealth above 0)? */
    public boolean flat() {
        return xp() > 0.0 || perAmount() > 0.0 || perMaxHealth() > 0.0;
    }

    /** Does this row write Minutes or MinutesPerAmount above 0, whatever else it writes? */
    public boolean writesMinutes() {
        return minutes() > 0.0 || minutesPerAmount() > 0.0;
    }

    /** Does this row write both a flat leaf and minutes? That is refused at boot ({@code ROW_FLAT_AND_MINUTES}). */
    public boolean mixed() {
        return flat() && writesMinutes();
    }

    /**
     * Is this row priced in minutes of the Pace: it writes Minutes or MinutesPerAmount and no flat leaf. A row
     * writing both is {@link #mixed} and reads as its flat leaves alone, so what it pays is what it shows.
     */
    public boolean inMinutes() {
        return writesMinutes() && !flat();
    }

    /** The most one moment pays from this row, or 0 for no limit. */
    public double max() {
        return clean(max);
    }

    /** The level this row waits for, 0 for none. */
    public int level() {
        return level == null ? 0 : Math.max(0, level);
    }

    /**
     * Has a climb at {@code level} reached this row: its {@code Level} is the soft gate (R609), so a row waiting for
     * 1 or less is always reached, and below its level the next row matching the same moment pays instead. The one
     * rule, for {@link TrackSources#reached} and a consumer matching its own rows. Pure.
     */
    public boolean reachedAt(int level) {
        int needs = level();
        return needs <= 1 || level >= needs;
    }

    /** Does this row pay anything at all? */
    public boolean pays() {
        return flat() || writesMinutes();
    }

    /**
     * What one moment pays from this row: its Xp, its PerAmount times {@code amount}, its PerMaxHealth times
     * {@code maxHealth} (NaN, or below 0, reads as 0), held at its Max when it has one.
     */
    public double payFor(double amount, double maxHealth) {
        return payFor(amount, maxHealth, PaceTable.NONE, 1);
    }

    /**
     * {@link #payFor(double, double)} for a row that may be priced in minutes: a row {@link #inMinutes} pays its
     * Minutes plus its MinutesPerAmount times {@code amount}, as minutes of {@code pace} at {@code level} (the
     * player's level on the track), held at its Max; any other row pays as above and asks no Pace. Pure.
     */
    public double payFor(double amount, double maxHealth, @Nonnull PaceTable pace, int level) {
        double health = Double.isFinite(maxHealth) && maxHealth > 0.0 ? maxHealth : 0.0;
        double paid = xp() + perAmount() * amount + perMaxHealth() * health;
        if (inMinutes()) {
            paid = pace.worth(minutes() + minutesPerAmount() * amount, level);
        }
        double cap = max();
        return cap > 0.0 ? Math.min(paid, cap) : paid;
    }

    /**
     * What one unit of this row's moment is worth at {@code level}: its PerAmount for a row paying per point alone,
     * else its Xp, and for a row priced in minutes what its Minutes (its MinutesPerAmount for a row paying per point
     * alone) come to on {@code pace}. The one reading a screen shows beside what {@link #payFor} pays. Pure.
     */
    public double valueAt(@Nonnull PaceTable pace, int level) {
        if (inMinutes()) {
            return pace.worth(minutes() > 0.0 ? minutes() : minutesPerAmount(), level);
        }
        return !(xp() > 0.0) && perAmount() > 0.0 ? perAmount() : xp();
    }

    private static double clean(@Nullable Double value) {
        return value == null || !Double.isFinite(value) ? 0.0 : Math.max(0.0, value);
    }

    /**
     * The {@code Rows} value codec: a JSON number decodes as a row of that {@code Xp}, anything else through
     * {@link #CODEC}. Its schema advertises both arms, so the Asset Editor offers either. Encodes the group form.
     */
    private static final class NumberOrRowCodec implements Codec<SourceRow>, WrappedCodec<SourceRow> {

        @Override
        public Codec<SourceRow> getChildCodec() {
            return CODEC;
        }

        @Override
        public SourceRow decode(@Nonnull BsonValue bsonValue, @Nonnull ExtraInfo extraInfo) {
            if (bsonValue.isNumber()) {
                return of(bsonValue.asNumber().doubleValue(), null, null);
            }
            return CODEC.decode(bsonValue, extraInfo);
        }

        @Override
        public SourceRow decodeJson(@Nonnull RawJsonReader reader, @Nonnull ExtraInfo extraInfo) throws IOException {
            reader.consumeWhiteSpace();
            if (reader.peekFor('{')) {
                return CODEC.decodeJson(reader, extraInfo);
            }
            return of(reader.readDoubleValue(), null, null);
        }

        @Nonnull
        @Override
        public BsonValue encode(@Nonnull SourceRow row, ExtraInfo extraInfo) {
            if (row.perAmount == null && row.perMaxHealth == null && row.max == null && row.level == null
                    && row.minutes == null && row.minutesPerAmount == null && row.xp != null) {
                return new BsonDouble(row.xp);
            }
            return CODEC.encode(row, extraInfo);
        }

        @Nonnull
        @Override
        public Schema toSchema(@Nonnull SchemaContext context) {
            NumberSchema number = new NumberSchema();
            number.setDescription("The row's Xp, written alone.");
            return Schema.anyOf(number, context.refDefinition(CODEC));
        }
    }
}
