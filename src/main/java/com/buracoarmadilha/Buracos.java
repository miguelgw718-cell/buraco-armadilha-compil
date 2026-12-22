package com.buracoarmadilha;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

public final class Buracos {
	// Ajustes
	static final int CHANCE = 1;          // % por chunk novo
	static final int DIST_NATURAL = 500;  // distância mínima entre buracos
	static final int DIST_TESTE = 80;     // distância mínima usando a chave
	static final int R = 22;              // interior: 45 x 45
	static final int FUNDO = 14;          // altura da caverna
	static final int INTERVALO = 2;       // ticks entre cada grupo de 3 bedrocks

	static final int TIMIDO = 0, FUGIU = 1, AMIGAVEL = 2, FECHANDO = 3, FECHADO = 4;
	static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	static final Deque<BlockPos> PENDENTES = new ArrayDeque<>();
	private static final List<Buraco> LISTA = new ArrayList<>();
	private static Path arquivo;
	private static int ticks;

	static final class Buraco {
		int cx, cz, teto, estado, mx, mz, lado, desvio, feitos;
		List<BlockPos> fila;
		int piso() { return teto - FUNDO; }
	}

	// ---------- salvar / carregar ----------
	static void carregar(MinecraftServer server) {
		LISTA.clear();
		arquivo = server.getWorldPath(LevelResource.ROOT).resolve("buracos_armadilha.txt");
		if (!Files.exists(arquivo)) return;
		try {
			for (String linha : Files.readAllLines(arquivo)) {
				int[] v = Arrays.stream(linha.split(",")).mapToInt(Integer::parseInt).toArray();
				Buraco b = new Buraco();
				b.cx = v[0]; b.cz = v[1]; b.teto = v[2]; b.estado = v[3]; b.mx = v[4];
				b.mz = v[5]; b.lado = v[6]; b.desvio = v[7]; b.feitos = v[8];
				LISTA.add(b);
			}
		} catch (IOException | RuntimeException e) {
			System.err.println("[Buraco Armadilha] Erro ao ler: " + e);
		}
	}

	static void salvar() {
		if (arquivo == null) return;
		List<String> linhas = LISTA.stream().map(b -> b.cx + "," + b.cz + "," + b.teto + "," + b.estado + ","
				+ b.mx + "," + b.mz + "," + b.lado + "," + b.desvio + "," + b.feitos).toList();
		try {
			Files.write(arquivo, linhas);
		} catch (IOException e) {
			System.err.println("[Buraco Armadilha] Erro ao salvar: " + e);
		}
	}

	static void descarregar(MinecraftServer server) {
		salvar();
		LISTA.clear();
		PENDENTES.clear();
		arquivo = null;
	}

	// ---------- criação ----------
	private static int altura(ServerLevel level, int x, int z) {
		level.getChunk(x >> 4, z >> 4); // garante que o chunk existe
		return level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z);
	}

	static boolean criar(ServerLevel level, int cx, int cz, int distancia, int desnivel) {
		for (Buraco b : LISTA) {
			if (Math.hypot(b.cx - cx, b.cz - cz) < distancia) return false;
		}
		int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
		for (int dx = -R; dx <= R; dx += 11) {
			for (int dz = -R; dz <= R; dz += 11) {
				int h = altura(level, cx + dx, cz + dz);
				if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, cx + dx, cz + dz) > h
						&& !level.getFluidState(new BlockPos(cx + dx, h, cz + dz)).isEmpty()) return false;
				min = Math.min(min, h);
				max = Math.max(max, h);
			}
		}
		if (max - min > desnivel || min - 6 - FUNDO - 3 <= level.getMinY() + 1) return false;

		Buraco b = new Buraco();
		Random r = new Random(level.getSeed() ^ BlockPos.asLong(cx, 0, cz));
		b.cx = cx; b.cz = cz; b.teto = min - 6; b.mx = cx; b.mz = cz;
		b.lado = r.nextInt(4); b.desvio = r.nextInt(2 * R - 3) - (R - 2);
		LISTA.add(b);
		construir(level, b, r);
		abrirBoca(level, b);
		salvar();
		return true;
	}

	private static void por(ServerLevel level, int x, int y, int z, BlockState s) {
		level.setBlock(new BlockPos(x, y, z), s, FLAGS);
	}

	private static BlockState rocha(Random r) {
		Block[] blocos = {Blocks.STONE, Blocks.STONE, Blocks.STONE, Blocks.ANDESITE, Blocks.TUFF, Blocks.COBBLESTONE, Blocks.GRAVEL};
		return blocos[r.nextInt(blocos.length - 1)].defaultBlockState();
	}

	private static BlockState minerio(Random r) {
		int n = r.nextInt(100);
		Block b = n < 24 ? Blocks.COAL_ORE : n < 42 ? Blocks.COPPER_ORE : n < 62 ? Blocks.IRON_ORE
				: n < 72 ? Blocks.GOLD_ORE : n < 82 ? Blocks.REDSTONE_ORE : n < 90 ? Blocks.LAPIS_ORE
				: n < 95 ? Blocks.DIAMOND_ORE : Blocks.EMERALD_ORE;
		return b.defaultBlockState();
	}

	private static void construir(ServerLevel level, Buraco b, Random r) {
		int piso = b.piso(), borda = R + 1;
		BlockState ar = Blocks.AIR.defaultBlockState();
		// Casca, chão (com minérios) e a bedrock 3 blocos abaixo do chão
		for (int dx = -borda; dx <= borda; dx++) {
			for (int dz = -borda; dz <= borda; dz++) {
				boolean parede = Math.abs(dx) == borda || Math.abs(dz) == borda;
				for (int y = piso - 3; y <= b.teto; y++) {
					BlockState s;
					if (y == piso - 3) s = Blocks.BEDROCK.defaultBlockState();
					else if (y <= piso) s = r.nextInt(100) < 14 ? minerio(r) : rocha(r);
					else if (parede || y == b.teto) s = r.nextInt(100) < 10 ? minerio(r) : rocha(r);
					else if (y == b.teto - 1 && r.nextInt(100) < 30) s = rocha(r);
					else if (Math.abs(dx) == R || Math.abs(dz) == R) s = r.nextBoolean() && y < piso + 4 ? rocha(r) : ar;
					else s = ar;
					por(level, b.cx + dx, y, b.cz + dz, s);
				}
			}
		}
		// Três labirintos de minério
		labirinto(level, b, r, -1, -1);
		labirinto(level, b, r, -1, 1);
		labirinto(level, b, r, 1, -1);
		mina(level, b, r);

		// Porta de saída (sem bedrock) e escada até a superfície
		Direction d = Direction.from2DDataValue(b.lado), lateral = d.getClockWise();
		BlockPos porta = new BlockPos(b.cx, piso + 1, b.cz).relative(d, borda).relative(lateral, b.desvio);
		for (int i = 1; i <= 3; i++) {
			for (int j = -1; j <= 1; j++) {
				for (int k = 0; k < 3; k++) level.setBlock(porta.relative(d, -i).relative(lateral, j).above(k), ar, FLAGS);
			}
		}
		for (int i = 1; i <= 48; i++) {
			BlockPos degrau = porta.relative(d, i).above(i - 1);
			level.setBlock(degrau.below(), Blocks.COBBLESTONE.defaultBlockState(), FLAGS);
			for (int k = 0; k < 3; k++) {
				level.setBlock(degrau.above(k), ar, FLAGS);
				level.setBlock(degrau.above(k).relative(lateral), Blocks.COBBLESTONE.defaultBlockState(), FLAGS);
				level.setBlock(degrau.above(k).relative(lateral, -1), Blocks.COBBLESTONE.defaultBlockState(), FLAGS);
			}
			if (i % 5 == 2) level.setBlock(degrau, Blocks.TORCH.defaultBlockState(), FLAGS);
			if (degrau.getY() >= altura(level, degrau.getX(), degrau.getZ())) break;
			level.setBlock(degrau.above(3), Blocks.COBBLESTONE.defaultBlockState(), FLAGS);
		}
		BlockState folha = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, d);
		level.setBlock(porta, folha.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), FLAGS);
		level.setBlock(porta.above(), folha.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), FLAGS);
	}

	private static void labirinto(ServerLevel level, Buraco b, Random r, int sx, int sz) {
		int n = 9, t = 2 * n + 1;
		boolean[][] livre = new boolean[t][t];
		Deque<int[]> pilha = new ArrayDeque<>();
		pilha.push(new int[]{1, 1});
		livre[1][1] = true;
		int[][] dirs = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
		while (!pilha.isEmpty()) {
			int[] c = pilha.peek();
			List<int[]> viz = new ArrayList<>();
			for (int[] d : dirs) {
				int x = c[0] + d[0], z = c[1] + d[1];
				if (x > 0 && z > 0 && x < t && z < t && !livre[x][z]) viz.add(new int[]{x, z});
			}
			if (viz.isEmpty()) { pilha.pop(); continue; }
			int[] p = viz.get(r.nextInt(viz.size()));
			livre[(c[0] + p[0]) / 2][(c[1] + p[1]) / 2] = true;
			livre[p[0]][p[1]] = true;
			pilha.push(p);
		}
		for (int i = 0; i < t; i++) {
			for (int j = 0; j < t; j++) {
				// aberturas nas bordas para entrar no labirinto
				boolean abertura = (i == 0 || j == 0 || i == t - 1 || j == t - 1) && (i == n || j == n);
				if (livre[i][j] || abertura) continue;
				int x = b.cx + sx * (3 + i), z = b.cz + sz * (3 + j);
				int alt = 3 + r.nextInt(2);
				for (int y = 1; y <= alt; y++) por(level, x, b.piso() + y, z, r.nextInt(100) < 45 ? minerio(r) : rocha(r));
				if (r.nextInt(100) < 4) por(level, x, b.piso() + alt + 1, z, Blocks.LANTERN.defaultBlockState());
			}
		}
	}

	private static void mina(ServerLevel level, Buraco b, Random r) {
		int y = b.piso() + 1;
		for (int i = 4; i <= 19; i += 5) {
			for (int j = 5; j <= 17; j += 6) {
				int x = b.cx + i, z = b.cz + j;
				for (int k = 0; k < 3; k++) {
					por(level, x, y + k, z - 2, Blocks.OAK_FENCE.defaultBlockState());
					por(level, x, y + k, z + 2, Blocks.OAK_FENCE.defaultBlockState());
				}
				for (int w = -2; w <= 2; w++) por(level, x, y + 3, z + w, Blocks.OAK_PLANKS.defaultBlockState());
				por(level, x, y + 2, z, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
			}
		}
		for (int i = 3; i <= 20; i++) {
			for (int j = 5; j <= 17; j += 6) por(level, b.cx + i, y, b.cz + j, Blocks.RAIL.defaultBlockState().rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90));
		}
		for (int v = 0; v < 25; v++) { // veios entre os trilhos
			int x = b.cx + 3 + r.nextInt(18), z = b.cz + (r.nextBoolean() ? 8 : 14) + r.nextInt(2);
			BlockState s = minerio(r);
			for (int k = 0; k <= r.nextInt(3); k++) por(level, x, y + k, z, s);
		}
		BlockPos bau = new BlockPos(b.cx + 20, y, b.cz + 20);
		level.setBlock(bau, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
		if (level.getBlockEntity(bau) instanceof Container c) {
			c.setItem(11, new ItemStack(Items.BREAD, 8));
			c.setItem(13, new ItemStack(Items.IRON_PICKAXE));
			c.setItem(15, new ItemStack(Items.TORCH, 32));
		}
	}

	// ---------- a boca do buraco (3x3) ----------
	private static void abrirBoca(ServerLevel level, Buraco b) {
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				int x = b.mx + dx, z = b.mz + dz, topo = altura(level, x, z);
				for (int y = b.teto - 1; y <= topo + 1; y++) por(level, x, y, z, Blocks.AIR.defaultBlockState());
			}
		}
	}

	private static void taparBoca(ServerLevel level, Buraco b) {
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				int x = b.mx + dx, z = b.mz + dz;
				// copia a coluna vizinha para o terreno parecer natural
				int ref = x + 3, topo = altura(level, ref, z);
				for (int y = b.teto; y < topo; y++) {
					por(level, x, y, z, level.getBlockState(new BlockPos(ref, y, z)));
				}
			}
		}
	}

	/** fugir = vai para longe do jogador; senão, chega perto (mas não embaixo dele). */
	private static void mover(ServerLevel level, Buraco b, ServerPlayer p, boolean fugir) {
		int melhorX = b.mx, melhorZ = b.mz;
		double melhor = -Double.MAX_VALUE;
		for (int dx = -(R - 4); dx <= R - 4; dx += 3) {
			for (int dz = -(R - 4); dz <= R - 4; dz += 3) {
				int x = b.cx + dx, z = b.cz + dz;
				double doJogador = Math.hypot(x + 0.5 - p.getX(), z + 0.5 - p.getZ());
				if (Math.hypot(x - b.mx, z - b.mz) < 7 || doJogador < 9) continue;
				double nota = fugir ? doJogador : -doJogador;
				if (nota > melhor) { melhor = nota; melhorX = x; melhorZ = z; }
			}
		}
		taparBoca(level, b);
		b.mx = melhorX;
		b.mz = melhorZ;
		abrirBoca(level, b);
		level.playSound(null, new BlockPos(b.mx, altura(level, b.mx + 3, b.mz), b.mz),
				SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 2.0F, 0.5F);
	}

	// ---------- tick ----------
	static void tick(ServerLevel level) {
		ticks++;
		BlockPos novo = PENDENTES.poll();
		if (novo != null) criar(level, novo.getX(), novo.getZ(), DIST_NATURAL, 12);

		for (Buraco b : LISTA) {
			if (b.estado == FECHADO) continue;
			if (b.estado == FECHANDO) { fechar(level, b); continue; }
			for (ServerPlayer p : level.players()) {
				if (p.isSpectator()) continue;
				boolean dentro = Math.abs(p.getX() - b.cx - 0.5) <= R + 0.5 && Math.abs(p.getZ() - b.cz - 0.5) <= R + 0.5
						&& p.getY() < b.teto - 1 && p.getY() > b.piso() - 3;
				if (dentro) {
					p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 160));
					b.estado = FECHANDO;
					salvar();
					break;
				}
				double dist = Math.hypot(p.getX() - b.mx - 0.5, p.getZ() - b.mz - 0.5);
				if (p.getY() < b.teto || p.getY() > b.teto + 40) continue;
				if (b.estado != AMIGAVEL && dist < 4.5) {
					mover(level, b, p, true);
					b.estado = FUGIU;
					salvar();
				} else if (b.estado == FUGIU && dist > 24 && dist < 80) {
					mover(level, b, p, false);
					b.estado = AMIGAVEL;
					salvar();
				} else if (b.estado == AMIGAVEL && dist < 3) {
					p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 160));
				}
			}
		}
	}

	// ---------- bedrock, 3 por vez ----------
	private static List<BlockPos> montarFila(Buraco b) {
		List<BlockPos> boca = new ArrayList<>(), resto = new ArrayList<>();
		int borda = R + 1;
		Direction d = Direction.from2DDataValue(b.lado);
		BlockPos porta = new BlockPos(b.cx, b.piso() + 1, b.cz).relative(d, borda).relative(d.getClockWise(), b.desvio);
		for (int dx = -borda; dx <= borda; dx++) {
			for (int dz = -borda; dz <= borda; dz++) {
				int x = b.cx + dx, z = b.cz + dz;
				if (Math.abs(x - b.mx) <= 1 && Math.abs(z - b.mz) <= 1) boca.add(new BlockPos(x, b.teto, z));
				else resto.add(new BlockPos(x, b.teto, z));
				if (Math.abs(dx) != borda && Math.abs(dz) != borda) continue;
				for (int y = b.piso() - 2; y < b.teto; y++) {
					BlockPos pos = new BlockPos(x, y, z);
					if (!pos.equals(porta) && !pos.equals(porta.above())) resto.add(pos);
				}
			}
		}
		Collections.shuffle(resto, new Random(BlockPos.asLong(b.cx, b.teto, b.cz)));
		boca.addAll(resto); // o teto por onde você caiu fecha primeiro
		return boca;
	}

	private static void fechar(ServerLevel level, Buraco b) {
		if (ticks % INTERVALO != 0) return;
		if (b.fila == null) b.fila = montarFila(b);
		for (int i = 0; i < 3 && b.feitos < b.fila.size(); i++) {
			BlockPos pos = b.fila.get(b.feitos++);
			level.setBlock(pos, Blocks.BEDROCK.defaultBlockState(), FLAGS);
			level.playSound(null, pos, SoundEvents.MACE_SMASH_GROUND, SoundSource.BLOCKS, 2.0F, 1.0F);
		}
		if (b.feitos >= b.fila.size()) {
			b.estado = FECHADO;
			b.fila = null;
			salvar();
		} else if (ticks % 40 == 0) {
			salvar();
		}
	}
}
