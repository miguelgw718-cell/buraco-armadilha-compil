package com.buracoarmadilha;

import java.util.*;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.Vec3;

/** Ilumina com blocos de luz invisíveis o caminho para onde o jogador aponta. */
public final class LuzDaLanterna {
	private static final Map<ServerLevel, Set<BlockPos>> LUZES = new HashMap<>();
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	static void tick(ServerLevel level) {
		Set<BlockPos> novas = new HashSet<>();
		for (ServerPlayer p : level.players()) {
			if (p.isSpectator() || !p.isHolding(BuracoMod.LANTERNA)) continue;
			Vec3 olho = p.getEyePosition(), olhar = p.getLookAngle();
			BlockPos ultimo = BlockPos.containing(olho);
			marcar(level, ultimo, novas);
			for (int i = 1; i <= 14; i++) {
				BlockPos pos = BlockPos.containing(olho.add(olhar.scale(i)));
				if (!livre(level, pos)) break;
				ultimo = pos;
				if (i % 4 == 0) marcar(level, pos, novas);
			}
			marcar(level, ultimo, novas);
		}
		Set<BlockPos> antigas = LUZES.getOrDefault(level, Set.of());
		for (BlockPos pos : antigas) {
			if (!novas.contains(pos)) apagar(level, pos);
		}
		for (BlockPos pos : novas) {
			if (level.getBlockState(pos).isAir()) {
				level.setBlock(pos, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 14), FLAGS);
			}
		}
		LUZES.put(level, novas);
	}

	private static boolean livre(ServerLevel level, BlockPos pos) {
		return level.getBlockState(pos).isAir() || level.getBlockState(pos).is(Blocks.LIGHT);
	}

	private static void marcar(ServerLevel level, BlockPos pos, Set<BlockPos> novas) {
		Set<BlockPos> antigas = LUZES.getOrDefault(level, Set.of());
		// só controla blocos vazios ou luzes que a própria lanterna criou
		if (level.getBlockState(pos).isAir() && !level.getBlockState(pos).is(Blocks.LIGHT) || antigas.contains(pos)) {
			novas.add(pos);
		}
	}

	private static void apagar(ServerLevel level, BlockPos pos) {
		if (level.getBlockState(pos).is(Blocks.LIGHT)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
	}

	static void limpar() {
		LUZES.forEach((level, posicoes) -> posicoes.forEach(pos -> apagar(level, pos)));
		LUZES.clear();
	}
}
