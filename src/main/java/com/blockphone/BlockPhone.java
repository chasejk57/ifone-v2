package com.blockphone;

import com.blockphone.client.ClientPhone;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.UUID;

@Mod(BlockPhone.ID)
public class BlockPhone {
    public static final String ID = "blockphone";
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    public static final DeferredItem<Item> PHONE =
            ITEMS.register("phone", () -> new PhoneItem(new Item.Properties().stacksTo(1)));

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    public static final net.neoforged.neoforge.registries.DeferredBlock<net.minecraft.world.level.block.Block> ROUTER =
            BLOCKS.registerSimpleBlock("router", net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().strength(1.5f));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> ROUTER_ITEM = ITEMS.registerSimpleBlockItem(ROUTER);

    public static final net.neoforged.neoforge.registries.DeferredBlock<CrateBlock> CRATE = BLOCKS.register("crate",
            () -> new CrateBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().strength(1f)
                    .sound(net.minecraft.world.level.block.SoundType.WOOD)));

    public static final net.neoforged.neoforge.registries.DeferredBlock<DeviceBlock> DEMO = BLOCKS.register("demo_phone",
            () -> new DeviceBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().strength(0.5f).noOcclusion(),
                    "demo", net.minecraft.world.level.block.Block.box(5, 0, 3, 11, 1.5, 13)));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> DEMO_ITEM = ITEMS.registerSimpleBlockItem(DEMO);

    public static final net.neoforged.neoforge.registries.DeferredBlock<DeviceBlock> LAPTOP = BLOCKS.register("laptop",
            () -> new DeviceBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().strength(0.5f).noOcclusion(),
                    "laptop", net.minecraft.world.level.block.Block.box(1, 0, 1, 15, 10, 15)));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> LAPTOP_ITEM = ITEMS.registerSimpleBlockItem(LAPTOP);

    public static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, ID);
    /** Which phone this item is. Everything on the phone is stored under this id. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<UUID>> PHONE_ID =
            COMPONENTS.register("phone_id", () -> DataComponentType.<UUID>builder()
                    .persistent(UUIDUtil.CODEC).networkSynchronized(UUIDUtil.STREAM_CODEC).build());

    public static final DeferredRegister<net.minecraft.world.item.CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ID);
    static {
        TABS.register("phones", () -> net.minecraft.world.item.CreativeModeTab.builder()
                .title(net.minecraft.network.chat.Component.translatable("itemGroup.blockphone"))
                .icon(() -> new net.minecraft.world.item.ItemStack(PHONE.get()))
                .displayItems((params, out) -> { out.accept(PHONE.get()); out.accept(ROUTER_ITEM.get()); out.accept(VillageStore.WORKBENCH_ITEM.get()); out.accept(LAPTOP_ITEM.get()); }).build());
    }

    public BlockPhone(IEventBus modBus) {
        TABS.register(modBus);
        VillageStore.init(modBus); // before BLOCKS and ITEMS register
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        COMPONENTS.register(modBus);
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> PhoneServer.tick(e.getServer()));
        modBus.addListener(Net::register);
        modBus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) e.accept(PHONE.get());
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> PhoneServer.logout(e.getEntity()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> PhoneServer.reset());
        if (FMLEnvironment.dist == Dist.CLIENT) ClientPhone.init(modBus);
    }
}
