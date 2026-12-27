package com.ziggfreed.common.commerce.page;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;

import com.ziggfreed.common.commerce.fold.CommerceFold;
import com.ziggfreed.common.currency.CurrencyDef;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;

/**
 * What a wallet is CALLED and what it looks like, in the player's own language.
 *
 * <p>A three-rung ladder, and each rung is there because the one above it can be absent on a real
 * server:
 *
 * <ol>
 *   <li>a consumer's {@link Source}, for a mod that names its currencies somewhere of its own;</li>
 *   <li>the currency's authored {@code NameKey}, which is one file saying it once for every
 *       locale;</li>
 *   <li>the BACKING ITEM's own engine display name, which an item-backed wallet already has in
 *       every language without anybody writing a key.</li>
 * </ol>
 *
 * <p>The raw id is the last resort and reads as itself. That is deliberate rather than a gap: an
 * untranslated word a player can read beats a blank, and a counter-backed wallet with no name key is
 * an authoring omission the id makes visible instead of hiding.
 *
 * <p>Rung 2 has one wrinkle worth knowing. A counter-backed wallet that authored no key at all is
 * given the CONVENTION key {@code currency.<id>.name} by the fold, so by the time it arrives here an
 * authored key and a synthesized one look alike - and handing a client a synthesized key nobody ships
 * puts the key itself on the screen, which is the whole failure this layer exists to prevent. So a
 * key matching the convention exactly is emitted only when something on this server ships it, while
 * an authored key is emitted as written: an author who wrote a key meant what they wrote, including
 * when it points at another namespace entirely.
 *
 * <p>How MUCH of a wallet is one line too ({@link #amountOf}): a wallet may ship an amount line,
 * {@code currency.<id>.amount}, whose value writes the number and the plural around one typed
 * {@code {0}} ("{0, number} {0, plural, one {Hallow Sweet} other {Hallow Sweets}}"), since only a line written
 * per wallet can put a name in its plural in every language. Without one, the amount sits beside the
 * wallet's name ({@code ziggfreedcommon.fmt.amount}, the library's one count-beside-a-name key).
 *
 * <p>What a wallet is FOR is its file's own {@code Text.FlavorKey} ({@link #descriptionOf}), and only
 * that: no convention key is probed. Hovering a wallet anywhere reads {@link #tooltipOf}, its name and,
 * when the file authors one, that line under it.
 */
public final class CurrencyText {

    /** A consumer's own name for a wallet; null falls through to the authored ladder. */
    @FunctionalInterface
    public interface Source {

        @Nullable
        Message nameFor(@Nonnull CurrencyDef def);
    }

    /** No consumer opinion, so every wallet reads by its own file. */
    public static final Source AUTHORED_ONLY = def -> null;

    private CurrencyText() {
    }

    /** What this wallet is called, guarded: a consumer's naming failing costs the word, not the row. */
    @Nonnull
    public static Message nameOf(@Nonnull CurrencyDef def, @Nullable Source source) {
        if (source != null) {
            try {
                Message named = source.nameFor(def);
                if (named != null) {
                    return named;
                }
            } catch (Throwable ignored) {
                // Fall through to what the file itself says.
            }
        }
        String key = CommerceText.trimToNull(def.nameKey());
        if (key != null
                && (!key.equals(CommerceFold.currencyNameKey(def.id())) || ContentKeys.known(key))) {
            return ContentKeys.tr(key);
        }
        String item = CommerceText.trimToNull(def.backingItemId());
        if (item != null) {
            try {
                return new ItemStack(item, 1).getDisplayName();
            } catch (Throwable ignored) {
                // An id nothing answers to: the raw word below is still readable.
            }
        }
        return Msg.raw(def.id());
    }

    /**
     * What this wallet is for ("Spend them at Old Jack's stall"), from its authored description key, or
     * null when its file authors none. An authored key is emitted as written, as {@link #nameOf} does.
     */
    @Nullable
    public static Message descriptionOf(@Nonnull CurrencyDef def) {
        String key = CommerceText.trimToNull(def.descriptionKey());
        return key == null ? null : ContentKeys.tr(key);
    }

    /**
     * What hovering this wallet says: its name ({@link #nameOf}), and on the next line what it is for
     * ({@link #descriptionOf}) when its file authors that. Every wallet chip and the wallet reward chip
     * read this, so a wallet is explained the same way wherever it is shown.
     */
    @Nonnull
    public static Message tooltipOf(@Nonnull CurrencyDef def, @Nullable Source source) {
        Message name = nameOf(def, source);
        Message description = descriptionOf(def);
        return description == null ? name : CommerceChips.stacked(List.of(name, description));
    }

    /**
     * How much of this wallet, as one line ("6 Hallow Sweets"): the wallet's own amount line when this
     * server ships {@link #amountKey}, else the amount beside {@link #nameOf}. The amount is a typed
     * number either way, so the player's own client writes its digits.
     */
    @Nonnull
    public static Message amountOf(@Nonnull CurrencyDef def, long amount, @Nullable Source source) {
        Message line = amountLine(def, amount);
        return line != null ? line : CommerceChips.priceAmount(amount, nameOf(def, source));
    }

    /** This wallet's own amount line for {@code amount}, or null when this server ships none ({@link #amountKey}). */
    @Nullable
    static Message amountLine(@Nonnull CurrencyDef def, long amount) {
        String key = amountKey(def.id());
        return ContentKeys.known(key) ? ContentKeys.tr(key, amount) : null;
    }

    /**
     * The optional amount line a wallet may ship, {@code currency.<id>.amount}, the same lower-cased id
     * its name key {@code currency.<id>.name} carries.
     */
    @Nonnull
    public static String amountKey(@Nonnull String currencyId) {
        return "currency." + CurrencyDef.normalizeId(currencyId) + ".amount";
    }

    /** The picture beside a balance or a price, or null when this wallet has none. */
    @Nullable
    public static String iconOf(@Nonnull CurrencyDef def) {
        return CommerceText.trimToNull(def.iconItemId());
    }
}
