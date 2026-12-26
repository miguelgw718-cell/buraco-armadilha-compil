package com.buracoarmadilha;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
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
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

public final class Buracos {
	// Ajustes
	static final int CHANCE = 1;          // % por chunk novo
	static final int DIST_NATURAL = 500;  // distância mínima entre buracos
	static final int DIST_TESTE = 100;     // distância mínima usando a chave
	static final int R = 22;              // interior: 45 x 45
	static final int FUNDO = 14;          // altura da caverna
	static final int ROCHA = 5;           // espessura das paredes de pedra
	static final int MIOLO = R + ROCHA;   // caverna + paredes de pedra
	static final int B = MIOLO + 16;      // casca de bedrock, depois do labirinto externo
	static final int CHANCE_AGUA = 44;    // em 10000 (0,44%)

	static final int TIMIDO = 0, FUGIU = 1, AMIGAVEL = 2, FECHANDO = 3, FECHADO = 4;
	static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	static final Deque<BlockPos> PENDENTES = new ArrayDeque<>();
	private static final List<Buraco> LISTA = new ArrayList<>();
	private static Path arquivo;
	private static int ticks;

	static final class Buraco {
		int cx, cz, teto, estado, mx, mz, lado, desvio, feitos, paredes, fx, fz, agua, rx, ry, rz;
		List<BlockPos> filaTeto, filaParede;
		int blocosBoca, espera;
		Enchente enchente;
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
				if (v.length != 17 || v[16] != 4) continue; // buraco da versão antiga
				Buraco b = new Buraco();
				b.cx = v[0]; b.cz = v[1]; b.teto = v[2]; b.estado = v[3]; b.mx = v[4];
				b.mz = v[5]; b.lado = v[6]; b.desvio = v[7]; b.feitos = v[8]; b.paredes = v[9];
				b.fx = v[10]; b.fz = v[11]; b.agua = v[12]; b.rx = v[13]; b.ry = v[14]; b.rz = v[15];
				LISTA.add(b);
			}
		} catch (IOException | RuntimeException e) {
			System.err.println("[Buraco Armadilha] Erro ao ler: " + e);
		}
	}

	static void salvar() {
		if (arquivo == null) return;
		List<String> linhas = LISTA.stream().map(b -> b.cx + "," + b.cz + "," + b.teto + "," + b.estado + ","
				+ b.mx + "," + b.mz + "," + b.lado + "," + b.desvio + "," + b.feitos + "," + b.paredes + ","
				+ b.fx + "," + b.fz + "," + b.agua + "," + b.rx + "," + b.ry + "," + b.rz + ",4").toList();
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
		for (int dx = -B; dx <= B; dx += 17) {
			for (int dz = -B; dz <= B; dz += 17) {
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

	private static BlockState parede(Random r) {
		int n = r.nextInt(100);
		if (n < 2) return minerio(r);
		Block bl = n < 50 ? Blocks.STONE : n < 62 ? Blocks.ANDESITE : n < 72 ? Blocks.DIORITE
				: n < 82 ? Blocks.GRANITE : n < 91 ? Blocks.TUFF : Blocks.DEEPSLATE;
		return bl.defaultBlockState();
	}

	/** Ponto a "dist" blocos do centro na direção d, deslocado "lat" para o lado. */
	private static BlockPos ponto(Buraco b, Direction d, int dist, int lat, int altura) {
		return new BlockPos(b.cx, b.piso() + altura, b.cz).relative(d, dist).relative(d.getClockWise(), lat);
	}

	/** Camada da porta (1 = chão), fixa para cada buraco. */
	private static int alturaPorta(Buraco b) {
		return 1 + new Random(BlockPos.asLong(b.cx, b.desvio, b.cz)).nextInt(9);
	}

	private static void cavar(ServerLevel level, Buraco b, Direction d, int de, int ate, int lat1, int lat2, int alt) {
		for (int i = de; i <= ate; i++) {
			for (int l = lat1; l <= lat2; l++) {
				for (int k = 1; k <= alt; k++) level.setBlock(ponto(b, d, i, l, k), Blocks.AIR.defaultBlockState(), FLAGS);
			}
		}
	}

	private static void construir(ServerLevel level, Buraco b, Random r) {
		int piso = b.piso();
		BlockState ar = Blocks.AIR.defaultBlockState();
		for (int dx = -B; dx <= B; dx++) {
			for (int dz = -B; dz <= B; dz++) {
				boolean naRocha = Math.max(Math.abs(dx), Math.abs(dz)) > R;
				for (int y = piso - 3; y <= b.teto; y++) {
					BlockState s;
					if (y == piso - 3) s = Blocks.BEDROCK.defaultBlockState();
					else if (y <= piso) s = r.nextInt(100) < 14 ? minerio(r) : rocha(r);
					else if (y == b.teto && Math.max(Math.abs(dx), Math.abs(dz)) > MIOLO) s = Blocks.BEDROCK.defaultBlockState();
					else if (naRocha || y == b.teto) s = parede(r);
					else if (y == b.teto - 1 && r.nextInt(100) < 30) s = rocha(r);
					else s = ar;
					por(level, b.cx + dx, y, b.cz + dz, s);
				}
			}
		}
		// Chão irregular fora dos labirintos e luz no chão
		double f1 = r.nextDouble() * 6, f2 = r.nextDouble() * 6;
		for (int dx = -R; dx <= R; dx++) {
			for (int dz = -R; dz <= R; dz++) {
				int ax = Math.abs(dx), az = Math.abs(dz);
				boolean labirinto = ax >= 3 && ax <= 21 && az >= 3 && az <= 21 && !(dx > 0 && dz > 0);
				boolean trilho = dx > 0 && dz > 0 && (dz == 5 || dz == 11 || dz == 17);
				int h = 0;
				if (!labirinto && !trilho) {
					double onda = Math.sin(dx * 0.5 + f1) + Math.cos(dz * 0.42 + f2) + Math.sin((dx + dz) * 0.27);
					h = Math.max(0, Math.min(2, (int) Math.round(onda * 0.8) + (r.nextInt(100) < 7 ? 1 : 0)));
				}
				for (int k = 1; k <= h; k++) por(level, b.cx + dx, piso + k, b.cz + dz, rocha(r));
				if (Math.floorMod(dx, 11) == 0 && Math.floorMod(dz, 11) == 0) {
					por(level, b.cx + dx, piso + h + 1, b.cz + dz, Blocks.SOUL_LANTERN.defaultBlockState());
				}
			}
		}
		labirinto(level, b, r, -1, -1);
		labirinto(level, b, r, -1, 1);
		labirinto(level, b, r, 1, -1);
		mina(level, b, r);

		Direction d = Direction.from2DDataValue(b.lado), j = d.getOpposite();
		int jan = -b.desvio;

		// Buracos naturais de vários tamanhos na camada de pedra
		for (int i = 0; i < 26; i++) {
			Direction face = Direction.from2DDataValue(r.nextInt(4));
			int lat = r.nextInt(2 * R - 4) - (R - 2);
			if (face == d && Math.abs(lat - b.desvio) < 7 || face == j && Math.abs(lat - jan) < 6) continue;
			double largura = 1 + r.nextDouble() * 2.5, alto = 1 + r.nextDouble() * 2, fundo = 1 + r.nextDouble() * 3.5;
			int meio = 1 + r.nextInt(3);
			for (int a = 0; a <= (int) fundo; a++) {
				for (int l = -4; l <= 4; l++) {
					for (int k = 1; k <= 7; k++) {
						double n = Math.pow(a / fundo, 2) + Math.pow(l / largura, 2) + Math.pow((k - meio) / alto, 2);
						if (n <= 0.8 + r.nextDouble() * 0.5) level.setBlock(ponto(b, face, R + 1 + a, lat + l, k), ar, FLAGS);
					}
				}
			}
		}

		List<BlockPos> salas = labirintoExterno(level, b, r, d);

		// Corredores tortos ligando a caverna ao labirinto externo
		for (int i = 0; i < 8; i++) {
			Direction face = Direction.from2DDataValue(i % 4);
			int lat = r.nextInt(2 * R - 8) - (R - 4);
			if (face == d && Math.abs(lat - b.desvio) < 10) lat = b.desvio + (b.desvio > 0 ? -12 : 12);
			if (face == j && Math.abs(lat - jan) < 6) lat += jan > 0 ? -9 : 9;
			for (int a = R; a <= MIOLO + 4; a++) {
				if (r.nextInt(3) == 0) lat += r.nextBoolean() ? 1 : -1;
				cavar(level, b, face, a, a, lat, lat + 1, 2 + r.nextInt(2));
			}
		}

		// Janela de vidro indestrutível numa parede da caverna
		for (int a = R + 1; a <= R + 4; a++) {
			for (int l = -2; l <= 2; l++) {
				for (int k = 0; k <= 4; k++) {
					boolean dentro = a < R + 4 && Math.abs(l) < 2 && k > 0 && k < 4;
					BlockState s = dentro ? ar : k == 0 || a == R + 4
							? (r.nextInt(3) == 0 ? Blocks.DIAMOND_ORE : Blocks.AMETHYST_BLOCK).defaultBlockState() : rocha(r);
					level.setBlock(ponto(b, j, a, jan + l, k), s, FLAGS);
				}
			}
		}
		level.setBlock(ponto(b, j, R + 3, jan, 1), Blocks.SOUL_LANTERN.defaultBlockState(), FLAGS);
		cavar(level, b, j, R - 1, R, jan - 1, jan + 1, 3);
		for (int l = -1; l <= 1; l++) {
			for (int k = 2; k <= 3; k++) {
				level.setBlock(ponto(b, j, R + 1, jan + l, k), BuracoMod.VIDRO.defaultBlockState(), FLAGS);
			}
		}

		// Porta trancada na parede, com passagem revestida de bedrock até a escada
		int h = alturaPorta(b), lado = b.desvio > 0 ? -1 : 1;
		// plataforma em frente à porta e escada de pedra até o chão
		for (int passo = 0; passo < Math.max(h, 2); passo++) {
			int topo = passo == 0 ? h - 1 : h - 1 - (passo - 1);
			int de = passo == 0 ? -1 : passo + 1, ate = passo == 0 ? 1 : passo + 1;
			for (int l = de; l <= ate; l++) {
				int lat = b.desvio + (passo == 0 ? l : lado * l);
				for (int a = R - 1; a <= R; a++) {
					for (int k = 1; k <= topo; k++) level.setBlock(ponto(b, d, a, lat, k), rocha(r), FLAGS);
					for (int k = topo + 1; k <= topo + 4 && piso + k < b.teto; k++) level.setBlock(ponto(b, d, a, lat, k), ar, FLAGS);
				}
			}
		}
		for (int a = R + 1; a <= B; a++) {
			for (int l = -1; l <= 1; l++) {
				for (int k = h - 1; k <= h + 3; k++) {
					boolean vao = l == 0 && k >= h && k <= h + 2 && a > R + 1;
					level.setBlock(ponto(b, d, a, b.desvio + l, k), vao ? ar : Blocks.BEDROCK.defaultBlockState(), FLAGS);
				}
			}
		}
		Direction lateral = d.getClockWise();
		BlockPos porta = ponto(b, d, B, b.desvio, h);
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
		BlockPos entrada = ponto(b, d, R + 1, b.desvio, h);
		BlockState folha = BuracoMod.PORTA.defaultBlockState().setValue(DoorBlock.FACING, d);
		level.setBlock(entrada, folha.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), FLAGS);
		level.setBlock(entrada.above(), folha.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), FLAGS);

		// A chave fica na sala mais distante da porta
		BlockPos salaChave = salas.stream().max(Comparator.comparingDouble(p -> p.distSqr(entrada))).orElseThrow();
		bau(level, salaChave, new ItemStack(BuracoMod.CHAVE));
		// Um baú de suprimentos em lugar aleatório da caverna, com lanterna
		BlockPos sup = new BlockPos(b.cx + r.nextInt(2 * R - 5) - (R - 3), piso + 1, b.cz + r.nextInt(2 * R - 5) - (R - 3));
		bau(level, sup, new ItemStack(BuracoMod.LANTERNA), new ItemStack(Items.BREAD, 8), new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.TORCH, 16));
		// Duas mudas plantadas na grama
		for (int i = 0; i < 2; i++) {
			BlockPos muda = new BlockPos(b.cx + (i == 0 ? -1 : 1) * (4 + r.nextInt(12)), piso + 1, b.cz + r.nextInt(3) - 1);
			level.setBlock(muda.below(), Blocks.GRASS_BLOCK.defaultBlockState(), FLAGS);
			level.setBlock(muda.above(), ar, FLAGS);
			level.setBlock(muda, Blocks.OAK_SAPLING.defaultBlockState(), FLAGS);
		}
	}

	private static void bau(ServerLevel level, BlockPos pos, ItemStack... itens) {
		level.setBlock(pos.below(), Blocks.COBBLESTONE.defaultBlockState(), FLAGS);
		level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), FLAGS);
		level.setBlock(pos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
		if (level.getBlockEntity(pos) instanceof Container c) {
			for (int i = 0; i < itens.length; i++) c.setItem(10 + i * 2, itens[i]);
		}
	}

	/** Corredores e salas em volta da caverna. Nenhum deles leva à saída. Devolve o centro das salas. */
	private static List<BlockPos> labirintoExterno(ServerLevel level, Buraco b, Random r, Direction d) {
		int ini = -(B - 3), n = (2 * (B - 3)) / 3;
		boolean[][] pode = new boolean[n][n], visto = new boolean[n][n];
		List<int[]> celulas = new ArrayList<>();
		Direction lat = d.getClockWise();
		for (int i = 0; i < n; i++) {
			for (int k = 0; k < n; k++) {
				boolean ok = true;
				for (int q = 0; q < 4; q++) {
					int x = ini + 3 * i + q % 2, z = ini + 3 * k + q / 2;
					int dist = Math.max(Math.abs(x), Math.abs(z));
					boolean naPassagem = x * d.getStepX() + z * d.getStepZ() > R
							&& Math.abs(x * lat.getStepX() + z * lat.getStepZ() - b.desvio) <= 2;
					ok &= dist > MIOLO && dist < B - 1 && !naPassagem;
				}
				pode[i][k] = ok;
				if (ok) celulas.add(new int[]{i, k});
			}
		}
		Deque<int[]> pilha = new ArrayDeque<>();
		int[] primeira = celulas.get(r.nextInt(celulas.size()));
		pilha.push(primeira);
		visto[primeira[0]][primeira[1]] = true;
		int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
		List<int[]> abertas = new ArrayList<>();
		while (!pilha.isEmpty()) {
			int[] c = pilha.peek();
			List<int[]> viz = new ArrayList<>();
			for (int[] v : dirs) {
				int i = c[0] + v[0], k = c[1] + v[1];
				if (i >= 0 && k >= 0 && i < n && k < n && pode[i][k] && !visto[i][k]) viz.add(new int[]{i, k});
			}
			if (viz.isEmpty()) { pilha.pop(); continue; }
			int[] p = viz.get(r.nextInt(viz.size()));
			visto[p[0]][p[1]] = true;
			pilha.push(p);
			abertas.add(p);
			int x0 = ini + 3 * Math.min(c[0], p[0]), x1 = ini + 3 * Math.max(c[0], p[0]) + 1;
			int z0 = ini + 3 * Math.min(c[1], p[1]), z1 = ini + 3 * Math.max(c[1], p[1]) + 1;
			for (int x = x0; x <= x1; x++) {
				for (int z = z0; z <= z1; z++) {
					int alt = r.nextInt(100) < 15 ? 4 : 3;
					for (int y = 1; y <= alt; y++) por(level, b.cx + x, b.piso() + y, b.cz + z, Blocks.AIR.defaultBlockState());
				}
			}
		}
		// Salas 5x5 espalhadas
		List<BlockPos> salas = new ArrayList<>();
		Collections.shuffle(abertas, r);
		for (int[] c : abertas) {
			int x = ini + 3 * c[0], z = ini + 3 * c[1];
			int dist = Math.max(Math.abs(x), Math.abs(z));
			BlockPos centro = new BlockPos(b.cx + x, b.piso() + 1, b.cz + z);
			boolean longe = salas.stream().allMatch(o -> o.distSqr(centro) > 196);
			boolean foraDaPassagem = x * d.getStepX() + z * d.getStepZ() <= R
					|| Math.abs(x * lat.getStepX() + z * lat.getStepZ() - b.desvio) > 5;
			if (dist < MIOLO + 4 || dist > B - 5 || !longe || !foraDaPassagem) continue;
			for (int dx = -2; dx <= 2; dx++) {
				for (int dz = -2; dz <= 2; dz++) {
					for (int y = 0; y < 4; y++) por(level, centro.getX() + dx, centro.getY() + y, centro.getZ() + dz, Blocks.AIR.defaultBlockState());
				}
			}
			if (salas.size() % 3 == 0) level.setBlock(centro.offset(2, 0, 2), Blocks.SOUL_LANTERN.defaultBlockState(), FLAGS);
			salas.add(centro);
			if (salas.size() == 10) break;
		}
		return salas;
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
				if (r.nextInt(100) < 2) por(level, x, b.piso() + alt + 1, z, Blocks.LANTERN.defaultBlockState());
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
	}

	// ---------- a boca do buraco (formato irregular) ----------
	/** Colunas da boca: {dx, dz, 1 = funda, 0 = só a borda de cima}. */
	private static List<int[]> boca(int mx, int mz) {
		Random r = new Random(BlockPos.asLong(mx, 0, mz));
		double f1 = r.nextDouble() * 6, f2 = r.nextDouble() * 6;
		List<int[]> lista = new ArrayList<>();
		for (int dx = -3; dx <= 3; dx++) {
			for (int dz = -3; dz <= 3; dz++) {
				double ang = Math.atan2(dz, dx), dist = Math.hypot(dx, dz);
				double raio = 2.0 + 0.6 * Math.sin(3 * ang + f1) + 0.35 * Math.sin(5 * ang + f2);
				boolean funda = Math.max(Math.abs(dx), Math.abs(dz)) <= 1 || dist <= raio;
				if (funda || dist <= raio + 0.9) lista.add(new int[]{dx, dz, funda ? 1 : 0});
			}
		}
		return lista;
	}

	private static void abrirBoca(ServerLevel level, Buraco b) {
		for (int[] c : boca(b.mx, b.mz)) {
			int x = b.mx + c[0], z = b.mz + c[1], topo = altura(level, x, z);
			for (int y = c[2] == 1 ? b.teto - 1 : topo - 2; y <= topo + 1; y++) {
				por(level, x, y, z, Blocks.AIR.defaultBlockState());
			}
		}
	}

	private static void taparBoca(ServerLevel level, Buraco b) {
		for (int[] c : boca(b.mx, b.mz)) {
			int x = b.mx + c[0], z = b.mz + c[1];
			// copia uma coluna fora da boca para o terreno parecer natural
			int ref = x + 8, topo = altura(level, ref, z);
			for (int y = b.teto; y < topo; y++) {
				por(level, x, y, z, level.getBlockState(new BlockPos(ref, y, z)));
			}
		}
	}

	/** fugir = vai para longe do jogador; senão, chega perto (mas não embaixo dele). */
	private static void mover(ServerLevel level, Buraco b, ServerPlayer p, boolean fugir) {
		int melhorX = b.mx, melhorZ = b.mz;
		double melhor = -Double.MAX_VALUE;
		for (int dx = -(R - 5); dx <= R - 5; dx += 3) {
			for (int dz = -(R - 5); dz <= R - 5; dz += 3) {
				int x = b.cx + dx, z = b.cz + dz;
				double doJogador = Math.hypot(x + 0.5 - p.getX(), z + 0.5 - p.getZ());
				if (Math.hypot(x - b.mx, z - b.mz) < 9 || doJogador < 9) continue;
				double nota = fugir ? doJogador : -doJogador;
				if (nota > melhor) { melhor = nota; melhorX = x; melhorZ = z; }
			}
		}
		taparBoca(level, b);
		b.mx = melhorX;
		b.mz = melhorZ;
		abrirBoca(level, b);
		level.playSound(null, new BlockPos(b.mx, altura(level, b.mx + 8, b.mz), b.mz),
				SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 2.0F, 0.5F);
	}

	static void tick(ServerLevel level) {
		ticks++;
		BlockPos novo = PENDENTES.poll();
		if (novo != null) criar(level, novo.getX(), novo.getZ(), DIST_NATURAL, 12);

		for (Buraco b : LISTA) {
			if (b.agua > 0) agua(level, b);
			if (b.estado == FECHADO) continue;
			if (b.estado == FECHANDO) { fechar(level, b); continue; }
			for (ServerPlayer p : level.players()) {
				if (p.isSpectator()) continue;
				boolean dentro = Math.abs(p.getX() - b.cx - 0.5) <= MIOLO && Math.abs(p.getZ() - b.cz - 0.5) <= MIOLO
						&& p.getY() < b.teto - 1 && p.getY() > b.piso() - 3;
				if (dentro) {
					p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 160));
					b.estado = FECHANDO;
					rachar(level, b, p);
					salvar();
					break;
				}
				double dist = Math.hypot(p.getX() - b.mx - 0.5, p.getZ() - b.mz - 0.5);
				if (p.getY() < b.teto || p.getY() > b.teto + 40) continue;
				if (b.estado != AMIGAVEL && dist < 5) {
					// guarda onde o jogador estava: o movimento do buraco não conta como distância
					b.fx = p.blockPosition().getX();
					b.fz = p.blockPosition().getZ();
					mover(level, b, p, true);
					b.estado = FUGIU;
					salvar();
				} else if (b.estado == FUGIU && dist > 16 && dist < 90
						&& Math.hypot(p.getX() - b.fx, p.getZ() - b.fz) > 20) {
					mover(level, b, p, false);
					b.estado = AMIGAVEL;
					salvar();
				} else if (b.estado == AMIGAVEL && dist < 4) {
					p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 160));
				}
			}
		}
	}

	// ---------- bedrock ----------
	private static void montarFilas(Buraco b) {
		List<BlockPos> primeiro = new ArrayList<>(), teto = new ArrayList<>(), paredes = new ArrayList<>();
		Set<BlockPos> livres = new HashSet<>();
		Direction d = Direction.from2DDataValue(b.lado);
		for (int k = 0; k <= 2; k++) livres.add(ponto(b, d, B, b.desvio, alturaPorta(b) + k));
		Set<Long> naBoca = new HashSet<>();
		for (int[] c : boca(b.mx, b.mz)) naBoca.add(BlockPos.asLong(b.mx + c[0], b.teto, b.mz + c[1]));
		for (int dx = -B; dx <= B; dx++) {
			for (int dz = -B; dz <= B; dz++) {
				BlockPos alto = new BlockPos(b.cx + dx, b.teto, b.cz + dz);
				if (naBoca.contains(alto.asLong())) primeiro.add(alto);
				else if (Math.max(Math.abs(dx), Math.abs(dz)) <= MIOLO) teto.add(alto);
				if (Math.abs(dx) != B && Math.abs(dz) != B) continue;
				for (int y = b.piso() - 2; y < b.teto; y++) {
					BlockPos pos = new BlockPos(b.cx + dx, y, b.cz + dz);
					if (!livres.contains(pos)) paredes.add(pos);
				}
			}
		}
		Random r = new Random(BlockPos.asLong(b.cx, b.teto, b.cz));
		Collections.shuffle(teto, r);
		Collections.shuffle(paredes, r);
		b.blocosBoca = primeiro.size();
		primeiro.addAll(teto); // o buraco por onde você caiu fecha primeiro
		b.filaTeto = primeiro;
		b.filaParede = paredes;
	}

	private static void colocar(ServerLevel level, BlockPos pos, boolean mace) {
		level.setBlock(pos, Blocks.BEDROCK.defaultBlockState(), FLAGS);
		level.playSound(null, pos, mace ? SoundEvents.MACE_SMASH_GROUND : SoundType.STONE.getPlaceSound(),
				SoundSource.BLOCKS, 2.0F, 1.0F);
	}

	private static void fechar(ServerLevel level, Buraco b) {
		if (b.filaTeto == null) montarFilas(b);
		if (ticks % 2 == 0) { // teto: 3 blocos a cada 0,1 s
			for (int i = 0; i < 3 && b.feitos < b.filaTeto.size(); i++) {
				boolean mace = b.feitos < b.blocosBoca;
				colocar(level, b.filaTeto.get(b.feitos++), mace);
			}
		}
		if (b.feitos >= b.blocosBoca) { // paredes: 3 blocos a cada 0,02 s (2,5 grupos por tick)
			int quantos = 3 * (ticks % 2 == 0 ? 2 : 3);
			for (int i = 0; i < quantos && b.paredes < b.filaParede.size(); i++) {
				colocar(level, b.filaParede.get(b.paredes++), false);
			}
		}
		if (b.feitos >= b.filaTeto.size() && b.paredes >= b.filaParede.size()) {
			b.estado = FECHADO;
			b.filaTeto = null;
			b.filaParede = null;
			salvar();
		} else if (ticks % 40 == 0) {
			salvar();
		}
	}

	// ---------- água ----------
	/** Usado pelo procurador: aponta o bloco rachado mais próximo. */
	static void procurar(ServerLevel level, ServerPlayer p) {
		Buraco perto = LISTA.stream().filter(b -> b.agua == 1)
				.min(Comparator.comparingDouble(b -> p.distanceToSqr(b.rx + 0.5, b.ry + 0.5, b.rz + 0.5))).orElse(null);
		if (perto == null) {
			p.sendOverlayMessage(Component.literal("Nenhum bloco rachado. Ele surge quando um buraco te prende."));
			return;
		}
		Vec3 olho = p.getEyePosition();
		Vec3 alvo = new Vec3(perto.rx + 0.5, perto.ry + 0.5, perto.rz + 0.5);
		Vec3 rumo = alvo.subtract(olho);
		double dist = rumo.length();
		for (double i = 1.5; i < Math.min(dist, 16); i += 0.7) {
			Vec3 ponto = olho.add(rumo.scale(i / dist));
			level.sendParticles(ParticleTypes.END_ROD, ponto.x, ponto.y - 0.3, ponto.z, 1, 0, 0, 0, 0);
		}
		level.sendParticles(ParticleTypes.END_ROD, alvo.x, alvo.y, alvo.z, 40, 0.6, 0.6, 0.6, 0);
		p.sendOverlayMessage(Component.literal("Bloco rachado a " + (int) dist + " blocos: X " + perto.rx + " Y " + perto.ry + " Z " + perto.rz));
	}

	private static void rachar(ServerLevel level, Buraco b, ServerPlayer p) {
		// parede mais próxima do jogador
		double px = p.getX() - b.cx, pz = p.getZ() - b.cz;
		Direction d = Math.abs(px) > Math.abs(pz) ? (px > 0 ? Direction.EAST : Direction.WEST)
				: (pz > 0 ? Direction.SOUTH : Direction.NORTH);
		int lat = level.getRandom().nextInt(7) - 3;
		Direction porta = Direction.from2DDataValue(b.lado);
		if (d == porta) d = d.getClockWise(); // nunca embaixo da escada da porta
		if (d == porta.getOpposite() && Math.abs(lat + b.desvio) < 4) lat = -b.desvio + 5; // longe da janela
		cavar(level, b, d, R - 1, R, lat, lat, 2);
		BlockPos pos = ponto(b, d, R + 1, lat, 1); // sempre na primeira camada
		level.setBlock(pos, Blocks.CRACKED_STONE_BRICKS.defaultBlockState(), FLAGS);
		b.rx = pos.getX(); b.ry = pos.getY(); b.rz = pos.getZ();
		b.agua = 1;
		b.espera = level.getRandom().nextInt(10000) < CHANCE_AGUA ? 100 : -1; // quebra sozinho
	}

	private static void agua(ServerLevel level, Buraco b) {
		BlockPos rachado = new BlockPos(b.rx, b.ry, b.rz);
		if (b.agua == 1) {
			if (b.espera > 0 && --b.espera == 0) level.destroyBlock(rachado, false);
			if (level.getBlockState(rachado).is(Blocks.CRACKED_STONE_BRICKS)) return;
			b.agua = 2;
			level.playSound(null, rachado, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 2.0F, 0.6F);
			salvar();
		}
		if (b.enchente == null) b.enchente = new Enchente(b, rachado);
		if (b.enchente.passo(level)) {
			b.agua = 0;
			b.enchente = null;
			salvar();
		}
	}

	/** Espalha água rasa por uma camada, sobe o nível até encher e passa para a de cima. */
	static final class Enchente {
		private static final int[] NIVEIS = {5, 3, 1, 0}; // 7 = rasa, 0 = bloco cheio
		private final Buraco b;
		private final Deque<BlockPos> frente = new ArrayDeque<>();
		private final Set<BlockPos> vistos = new HashSet<>();
		private final List<BlockPos> camada = new ArrayList<>();
		private int y, etapa, tempo;

		Enchente(Buraco b, BlockPos inicio) {
			this.b = b;
			y = inicio.getY();
			adicionar(inicio);
		}

		private void adicionar(BlockPos p) {
			if (Math.abs(p.getX() - b.cx) < B && Math.abs(p.getZ() - b.cz) < B
					&& p.getY() > b.piso() && p.getY() < b.teto && vistos.add(p)) frente.add(p);
		}

		private static void molhar(ServerLevel level, BlockPos p, int nivel) {
			BlockState s = level.getBlockState(p);
			if (s.isAir() || s.is(Blocks.LIGHT) || s.is(Blocks.WATER) && s.getValue(LiquidBlock.LEVEL) > nivel) {
				// 512 = não agenda o fluxo normal da água
				level.setBlock(p, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, nivel), FLAGS | 512);
			}
		}

		/** Devolve true quando a caverna está cheia. */
		boolean passo(ServerLevel level) {
			if (!frente.isEmpty()) {
				for (int i = 0; i < 40 && !frente.isEmpty(); i++) {
					BlockPos p = frente.poll();
					BlockState s = level.getBlockState(p);
					if (!s.isAir() && !s.is(Blocks.LIGHT) && !s.is(Blocks.WATER)) continue;
					molhar(level, p, 7);
					camada.add(p);
					for (Direction d : Direction.Plane.HORIZONTAL) adicionar(p.relative(d));
					adicionar(p.below());
				}
				return false;
			}
			if (++tempo % 15 != 0) return false;
			if (etapa < NIVEIS.length) {
				for (BlockPos p : camada) molhar(level, p, NIVEIS[etapa]);
				etapa++;
				return false;
			}
			// camada cheia: sobe um andar
			List<BlockPos> abaixo = new ArrayList<>(camada);
			camada.clear();
			etapa = 0;
			y++;
			for (BlockPos p : abaixo) {
				if (p.getY() == y - 1) adicionar(p.above());
			}
			return frente.isEmpty();
		}
	}
}
