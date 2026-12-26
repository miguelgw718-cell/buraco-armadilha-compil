package com.buracoarmadilha;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;

/** Porta que não quebra, ignora redstone e só abre com a chave da saída. */
public class PortaTrancada extends DoorBlock {
	public PortaTrancada(Properties properties) {
		super(BlockSetType.IRON, properties);
	}

	@Override
	protected InteractionResult useItemOn(ItemStack item, BlockState state, Level level, BlockPos pos,
			Player player, InteractionHand hand, BlockHitResult hit) {
		boolean temChave = item.is(BuracoMod.CHAVE);
		if (!level.isClientSide()) {
			if (temChave) {
				setOpen(player, level, state, pos, !state.getValue(OPEN));
			} else if (player instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND) {
				sp.sendOverlayMessage(Component.literal("Trancada. Procure a chave nas salas."));
				level.playSound(null, pos, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 1.0F, 1.0F);
			}
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean movedByPiston) {
	}
}
