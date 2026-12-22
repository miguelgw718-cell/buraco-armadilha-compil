package com.buracoarmadilha;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

public class TestadorItem extends Item {
	public TestadorItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level instanceof ServerLevel server && player instanceof ServerPlayer sp) {
			if (level.dimension() != Level.OVERWORLD) {
				sp.sendOverlayMessage(Component.literal("Só funciona no Overworld."));
			} else {
				var frente = player.blockPosition().relative(player.getDirection(), 8);
				boolean ok = Buracos.criar(server, frente.getX(), frente.getZ(), Buracos.DIST_TESTE, 20);
				sp.sendOverlayMessage(Component.literal(ok ? "Buraco criado 8 blocos à frente!"
						: "Não dá aqui: há outro buraco perto, água ou terreno ruim."));
			}
		}
		return InteractionResult.SUCCESS;
	}
}
