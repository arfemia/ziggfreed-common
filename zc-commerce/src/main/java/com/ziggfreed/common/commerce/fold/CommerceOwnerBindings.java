package com.ziggfreed.common.commerce.fold;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.board.asset.BoardAsset;
import com.ziggfreed.common.board.asset.BoardConfig;
import com.ziggfreed.common.board.asset.BountyOwnerLayer;
import com.ziggfreed.common.commerce.asset.CommerceRowLifts;
import com.ziggfreed.common.commerce.asset.CostLifts;
import com.ziggfreed.common.currency.asset.CurrencyAsset;
import com.ziggfreed.common.currency.asset.CurrencyConfig;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.shop.asset.ShopConfig;
import com.ziggfreed.common.shop.asset.ShopPoolAsset;
import com.ziggfreed.common.shop.asset.ShopPoolConfig;
import com.ziggfreed.common.shop.asset.StorefrontAsset;
import com.ziggfreed.common.util.Internal;

/**
 * The owner-file bindings of the commerce stores the owner forms edit one entry at a time (zc-core's
 * {@code OwnerFileBindings}): wallets, shops, shop pools, boards and contracts, each over its own owner file
 * ({@link CommerceOwnerLayers}, {@link BountyOwnerLayer}) and read again after every write, so an edit takes effect
 * at once. The offers' binding is {@code ShopEntryOwnerLayer}'s. The wiring root registers {@link #all()}.
 */
@Internal
public final class CommerceOwnerBindings {

    /** The wallets' file as an owner form names it. */
    public static final String CURRENCIES = "ziggfreedcommon/" + CommerceOwnerLayers.CURRENCIES_FILE;
    /** The shops' file as an owner form names it. */
    public static final String SHOPS = "ziggfreedcommon/" + CommerceOwnerLayers.SHOPS_FILE;
    /** The shop pools' file as an owner form names it. */
    public static final String SHOP_POOLS = "ziggfreedcommon/" + CommerceOwnerLayers.SHOP_POOLS_FILE;
    /** The boards' file as an owner form names it. */
    public static final String BOARDS = "ziggfreedcommon/" + CommerceOwnerLayers.BOARDS_FILE;
    /** The contracts' file as an owner form names it. */
    public static final String BOUNTIES = BountyOwnerLayer.BINDING;

    private CommerceOwnerBindings() {
    }

    /** Every binding of this list, to be registered once at setup. */
    @Nonnull
    public static List<OwnerFileBinding> all() {
        List<OwnerFileBinding> out = new ArrayList<>();
        out.add(OwnerFileBinding.keyedStore(CURRENCIES, file(CommerceOwnerLayers.CURRENCIES_FILE),
                CurrencyConfig.getInstance(), CurrencyAsset.CODEC, CommerceOwnerLayers::reloadCurrencies));
        out.add(OwnerFileBinding.keyedStore(SHOPS, file(CommerceOwnerLayers.SHOPS_FILE),
                ShopConfig.getInstance(), StorefrontAsset.CODEC, () -> {
                    CommerceOwnerLayers.reloadShops();
                    CommerceCatalogs.refreshShops();
                }));
        out.add(OwnerFileBinding.keyedStore(SHOP_POOLS, file(CommerceOwnerLayers.SHOP_POOLS_FILE),
                ShopPoolConfig.getInstance(), ShopPoolAsset.CODEC, () -> {
                    CommerceOwnerLayers.reloadShopPools();
                    CommerceCatalogs.refreshShops();
                }, rotationLifts("Tier")));
        out.add(OwnerFileBinding.keyedStore(BOARDS, file(CommerceOwnerLayers.BOARDS_FILE),
                BoardConfig.getInstance(), BoardAsset.CODEC, CommerceOwnerLayers::reloadBoards, boardLifts()));
        out.add(BountyOwnerLayer.binding(() -> {
            BountyOwnerLayer.reload();
            CommerceCatalogs.publishBounties();
        }));
        return out;
    }

    /** What a rotating shelf and a board share: the slots as words, the reroll price's wallets and items. */
    @Nonnull
    private static List<OwnerLift> rotationLifts(@Nonnull String slotLeaf) {
        List<OwnerLift> out = new ArrayList<>();
        out.add(CommerceRowLifts.cadence("Rotation"));
        out.add(CommerceRowLifts.slots("Slots", "SlotList", slotLeaf));
        out.add(OwnerLifts.mapWords("Reroll.Cost.CurrencyList", "Reroll.Cost.Currencies", null));
        out.add(CostLifts.items("Reroll.Cost"));
        return out;
    }

    @Nonnull
    private static List<OwnerLift> boardLifts() {
        List<OwnerLift> out = rotationLifts("Difficulty");
        out.add(OwnerLifts.mapWords("GradeColors", "Grades", "Color"));
        return out;
    }

    @Nonnull
    private static java.util.function.Supplier<Path> file(@Nonnull String name) {
        return () -> CommerceOwnerLayers.directory().resolve(name);
    }
}
