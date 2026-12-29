package com.blockphone;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;

import java.util.List;

/** A delivery crate. The block state remembers what is inside; breaking it drops the items. */
public class CrateBlock extends Block {
    public static final IntegerProperty DEAL = IntegerProperty.create("deal", 0, 15);

    public CrateBlock(Properties properties) { super(properties); }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) { builder.add(DEAL); }

    public static ItemStack contents(int deal) {
        Shop.Deal d = Shop.DEALS[Math.min(deal, Shop.DEALS.length - 1)];
        return new ItemStack(d.item(), d.count());
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return List.of(contents(state.getValue(DEAL)));
    }
}
