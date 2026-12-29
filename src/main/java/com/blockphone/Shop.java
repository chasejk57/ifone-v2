package com.blockphone;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** What DropShop sells. Prices are in iron ingots. */
public final class Shop {
    public record Deal(Item item, int count, int price) { }

    private static Deal d(Item item, int count, int price) { return new Deal(item, count, price); }

    public static final Deal[] DEALS = {
            d(Items.BREAD, 8, 1), d(Items.COOKED_BEEF, 8, 2), d(Items.TORCH, 32, 2), d(Items.OAK_LOG, 32, 3),
            d(Items.STONE, 64, 2), d(Items.GLASS, 32, 3), d(Items.ARROW, 32, 3), d(Items.WHITE_BED, 1, 3),
            d(Items.BOW, 1, 4), d(Items.IRON_PICKAXE, 1, 5), d(Items.SHIELD, 1, 3), d(Items.GOLDEN_APPLE, 1, 8),
            d(Items.ENDER_PEARL, 4, 8), d(Items.DIAMOND, 1, 12), d(Items.SADDLE, 1, 16)};
}
