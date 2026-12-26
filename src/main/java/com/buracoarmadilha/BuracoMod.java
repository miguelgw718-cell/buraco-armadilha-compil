package com.buracoarmadilha;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;

public class BuracoMod implements ModInitializer {
	public static Block VIDRO, PORTA;
	public static Item CHAVE, LANTERNA;

	@Override
	public void onInitialize() {
		ResourceKey<Block> chaveVidro = ResourceKey.create(Registries.BLOCK,
				Identifier.fromNamespaceAndPath("buracoarmadilha", "vidro_indestrutivel"));
		VIDRO = Registry.register(BuiltInRegistries.BLOCK, chaveVidro, new TransparentBlock(
				BlockBehaviour.Properties.ofFullCopy(Blocks.GLASS).strength(-1.0F, 3600000.0F).setId(chaveVidro)));
		ResourceKey<Block> chavePorta = ResourceKey.create(Registries.BLOCK,
				Identifier.fromNamespaceAndPath("buracoarmadilha", "porta_trancada"));
		PORTA = Registry.register(BuiltInRegistries.BLOCK, chavePorta, new PortaTrancada(
				BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_DOOR).strength(-1.0F, 3600000.0F).setId(chavePorta)));
		ResourceKey<Item> chaveSaida = ResourceKey.create(Registries.ITEM,
				Identifier.fromNamespaceAndPath("buracoarmadilha", "chave_da_saida"));
		CHAVE = Registry.register(BuiltInRegistries.ITEM, chaveSaida,
				new Item(new Item.Properties().setId(chaveSaida).stacksTo(1)));
		ResourceKey<Item> chaveLanterna = ResourceKey.create(Registries.ITEM,
				Identifier.fromNamespaceAndPath("buracoarmadilha", "lanterna_de_mao"));
		LANTERNA = Registry.register(BuiltInRegistries.ITEM, chaveLanterna,
				new Item(new Item.Properties().setId(chaveLanterna).stacksTo(1)));
		ResourceKey<Item> chaveProcurador = ResourceKey.create(Registries.ITEM,
				Identifier.fromNamespaceAndPath("buracoarmadilha", "procurador_do_bloco_rachado"));
		Item procurador = Registry.register(BuiltInRegistries.ITEM, chaveProcurador,
				new ProcuradorItem(new Item.Properties().setId(chaveProcurador).stacksTo(1)));
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM,
				Identifier.fromNamespaceAndPath("buracoarmadilha", "testador_do_buraco"));
		Item testador = Registry.register(BuiltInRegistries.ITEM, key,
				new TestadorItem(new Item.Properties().setId(key).stacksTo(1)));
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES)
				.register(entries -> { entries.accept(testador); entries.accept(LANTERNA); entries.accept(procurador); });

		ServerLifecycleEvents.SERVER_STARTED.register(Buracos::carregar);
		ServerLifecycleEvents.SERVER_STOPPING.register(Buracos::descarregar);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> LuzDaLanterna.limpar());
		ServerChunkEvents.CHUNK_GENERATE.register((level, chunk) -> {
			if (level.dimension() == Level.OVERWORLD && level.getRandom().nextInt(100) < Buracos.CHANCE) {
				Buracos.PENDENTES.add(chunk.getPos().getMiddleBlockPosition(0));
			}
		});
		ServerTickEvents.END_LEVEL_TICK.register(level -> {
			if (level.dimension() == Level.OVERWORLD) Buracos.tick(level);
			LuzDaLanterna.tick(level);
		});
	}
}
