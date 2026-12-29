package com.blockphone;

import com.google.common.collect.ImmutableSet;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The phone store in villages: workbench, employee job and trades. */
public final class VillageStore {
    private static final VoxelShape TABLE = Shapes.or(Block.box(0, 12, 0, 16, 16, 16),
            Block.box(1, 0, 1, 3, 12, 3), Block.box(13, 0, 1, 15, 12, 3),
            Block.box(1, 0, 13, 3, 12, 15), Block.box(13, 0, 13, 15, 12, 15));

    public static final DeferredBlock<Block> WORKBENCH = BlockPhone.BLOCKS.register("workbench",
            () -> new Block(BlockBehaviour.Properties.of().strength(2f).sound(SoundType.METAL).noOcclusion()) {
                @Override
                protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
                    return TABLE;
                }
            });
    public static final DeferredItem<BlockItem> WORKBENCH_ITEM = BlockPhone.ITEMS.registerSimpleBlockItem(WORKBENCH);

    private static final DeferredRegister<PoiType> POIS =
            DeferredRegister.create(Registries.POINT_OF_INTEREST_TYPE, BlockPhone.ID);
    private static final DeferredHolder<PoiType, PoiType> POI = POIS.register("employee",
            () -> new PoiType(Set.copyOf(WORKBENCH.get().getStateDefinition().getPossibleStates()), 1, 1));

    private static final DeferredRegister<VillagerProfession> JOBS =
            DeferredRegister.create(Registries.VILLAGER_PROFESSION, BlockPhone.ID);
    private static final DeferredHolder<VillagerProfession, VillagerProfession> EMPLOYEE = JOBS.register("employee",
            () -> new VillagerProfession("employee", h -> h.is(POI.getKey()), h -> h.is(POI.getKey()),
                    ImmutableSet.of(), ImmutableSet.of(), SoundEvents.VILLAGER_WORK_TOOLSMITH));

    static void init(IEventBus modBus) {
        POIS.register(modBus);
        JOBS.register(modBus);
        NeoForge.EVENT_BUS.addListener(VillageStore::trades);
        NeoForge.EVENT_BUS.addListener(VillageStore::addToVillages);
    }

    private static VillagerTrades.ItemListing sell(int emeralds, java.util.function.Supplier<ItemStack> item) {
        return (trader, random) -> new MerchantOffer(new ItemCost(Items.EMERALD, emeralds), item.get(), 12, 5, 0.05f);
    }

    private static void trades(VillagerTradesEvent e) {
        if (e.getType() != EMPLOYEE.get()) return;
        e.getTrades().get(1).add(sell(8, () -> new ItemStack(BlockPhone.PHONE.get())));
        e.getTrades().get(1).add(sell(6, () -> new ItemStack(BlockPhone.ROUTER_ITEM.get())));
    }

    @SuppressWarnings("unchecked")
    private static void addToVillages(ServerAboutToStartEvent event) {
        var pools = event.getServer().registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        for (String type : new String[]{"plains", "desert", "savanna", "snowy", "taiga"}) {
            StructureTemplatePool pool = pools.get(ResourceLocation.withDefaultNamespace("village/" + type + "/houses"));
            if (pool == null) continue;
            StructurePoolElement store = StructurePoolElement.legacy(BlockPhone.ID + ":store")
                    .apply(StructureTemplatePool.Projection.RIGID);
            try {
                Field templates = StructureTemplatePool.class.getDeclaredField("templates");
                Field raw = StructureTemplatePool.class.getDeclaredField("rawTemplates");
                templates.setAccessible(true);
                raw.setAccessible(true);
                for (int i = 0; i < 6; i++) ((List<StructurePoolElement>) templates.get(pool)).add(store); // weight
                List<Pair<StructurePoolElement, Integer>> list =
                        new ArrayList<>((List<Pair<StructurePoolElement, Integer>>) raw.get(pool));
                list.add(Pair.of(store, 6));
                raw.set(pool, list);
            } catch (ReflectiveOperationException ex) {
                throw new IllegalStateException("Could not add the phone store to villages", ex);
            }
        }
    }
}
