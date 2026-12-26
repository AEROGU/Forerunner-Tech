package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

/**
 * Animacion de los puentes de luz al encenderse y apagarse.
 *
 * Es solo visual y solo del cliente: el servidor coloca y quita los bloques de golpe,
 * como siempre, y la colision existe desde el primer tick. Mientras un haz se forma,
 * sus bloques no se dibujan (LightSheetModel) y en su lugar crece una lamina continua.
 * Al completarse vuelven a dibujarse los bloques y la lamina desaparece. Al apagarse,
 * los bloques ya no existen y la lamina se desintegra: se abren agujeros por toda ella
 * a la vez y crecen hasta que no queda nada.
 *
 * Las posiciones a lo largo de un haz se miden en bloques sobre el eje de su
 * orientacion ("along"), creciendo en la direccion en que avanza la luz.
 *
 * Esta clase no la genera MCreator. La registra el bloque de codigo de usuario de
 * ForerunnerBridgesAndBarriersModClient y recibe los cambios de ClientLevelMixin.
 */
@Environment(EnvType.CLIENT)
public final class LightSheets {

	/** Velocidad inicial en bloques por tick y aceleracion: 5 bloques en 7 ticks, 40 en 25. */
	private static final double SPEED = 0.35, ACCELERATION = 0.05;
	/** Lo que tarda en desintegrarse, sea cual sea su largo: ya no hay suelo y debe notarse enseguida. */
	private static final double DISSOLVE_TICKS = 7;
	/** Parte de la lamina que ya falta en el primer instante. */
	private static final float DISSOLVE_START = 0.15f;
	/** Parte de la lamina, junto a los agujeros, que brilla por estar a punto de desaparecer. */
	private static final float DISSOLVE_EDGE = 0.1f;
	/** Haces que empiezan con esta diferencia de ticks o menos avanzan, o se desintegran, como uno solo. */
	private static final int JOIN_TICKS = 2;
	private static final double FLASH_TICKS = 6;
	/** Espera maxima a que el juego vuelva a dibujar los bloques (los que no se ven no se dibujan). */
	private static final double HANDOVER_TICKS = 20;
	/** Margen para que la malla nueva del chunk llegue a la pantalla antes de quitar la lamina. */
	private static final long HANDOVER_NANOS = 50_000_000L;
	/** Tramo de luz que forma parte del modelo del emisor encendido. */
	private static final double EMITTER_LIGHT = 14 / 16.0;

	private static final float BOTTOM = 8 / 16f, TOP = 9 / 16f;
	private static final int FULL_BRIGHT = 0xF000F0;
	private static final float GLOW_LENGTH = 2.5f, GLOW_OFFSET = 0.004f;
	private static final float GLOW_ALPHA = 0.85f, FLASH_ALPHA = 0.35f;
	private static final int GLOW_RED = 215, GLOW_GREEN = 250, GLOW_BLUE = 255;
	private static final Identifier GLOW_TEXTURE = Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "textures/effect/glow.png");

	/** Bloques que no se deben dibujar. Lo consultan los hilos que construyen los chunks. */
	private static final Set<Long> HIDDEN = ConcurrentHashMap.newKeySet();
	/** Bloques que vuelven a dibujarse: momento en que se construyo su malla, o 0 si aun no. */
	private static final Map<Long, Long> REDRAWN = new ConcurrentHashMap<>();

	private static final Map<BlockPos, Direction> PLACED = new HashMap<>();
	private static final Map<BlockPos, Direction> REMOVED = new HashMap<>();
	private static final List<Sheet> SHEETS = new ArrayList<>();
	private static long ticks;

	private LightSheets() {
	}

	public static void register() {
		ModelLoadingPlugin.register(plugin -> plugin.modifyBlockModelAfterBake().register((model, context) -> isLight(context.state()) ? new LightSheetModel(model) : model));
		ClientTickEvents.END_LEVEL_TICK.register(LightSheets::tick);
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> clear());
		LevelRenderEvents.COLLECT_SUBMITS.register(LightSheets::render);
	}

	private static boolean isLight(BlockState state) {
		return state.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE);
	}

	/** Lo llama ClientLevelMixin en el hilo del cliente, antes de que se reconstruya el chunk. */
	public static void onBlockChanged(BlockPos changed, BlockState oldState, BlockState newState) {
		boolean was = isLight(oldState), is = isLight(newState);
		if (was == is)
			return;
		BlockPos pos = changed.immutable();
		if (is) {
			// Apagado y encendido en el mismo tick: se queda como estaba.
			if (REMOVED.remove(pos) == null) {
				PLACED.put(pos, newState.getValue(DirectionalBlock.FACING));
				HIDDEN.add(pos.asLong());
			}
		} else {
			if (PLACED.remove(pos) == null)
				REMOVED.put(pos, oldState.getValue(DirectionalBlock.FACING));
			HIDDEN.remove(pos.asLong());
			REDRAWN.remove(pos.asLong());
		}
	}

	/** Lo llaman los hilos que construyen los chunks. */
	static boolean shouldDrawBlock(BlockPos pos) {
		long key = pos.asLong();
		if (HIDDEN.contains(key))
			return false;
		REDRAWN.computeIfPresent(key, (k, time) -> time == 0 ? System.nanoTime() : time);
		return true;
	}

	private static void clear() {
		HIDDEN.clear();
		REDRAWN.clear();
		PLACED.clear();
		REMOVED.clear();
		SHEETS.clear();
	}

	private static void tick(ClientLevel level) {
		ticks++;
		applyChanges(level, ticks);
		for (Iterator<Sheet> it = SHEETS.iterator(); it.hasNext();) {
			Sheet sheet = it.next();
			if (!sheet.forming) {
				if (ticks - sheet.start >= DISSOLVE_TICKS)
					it.remove();
			} else if (sheet.finished < 0) {
				if (sheet.front(ticks) >= sheet.last + 1)
					showBlocks(level, sheet);
			} else if (ticks - sheet.finished > HANDOVER_TICKS) {
				for (int along = sheet.first; along <= sheet.last; along++)
					REDRAWN.remove(sheet.cell(along).asLong());
				it.remove();
			}
		}
	}

	/** Se llama tambien antes de cada fotograma: si esperara al tick, al apagarse habria un instante sin luz. */
	private static void applyChanges(ClientLevel level, double now) {
		if (!REMOVED.isEmpty()) {
			for (Run run : runs(REMOVED))
				dissolve(level, run, now);
			REMOVED.clear();
		}
		if (!PLACED.isEmpty()) {
			for (Run run : runs(PLACED))
				form(level, run, now);
			PLACED.clear();
		}
	}

	private static void form(ClientLevel level, Run run, double now) {
		Sheet sheet = new Sheet(run, true, run.first, now);
		sheet.behind = emitterLight(level, sheet, ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER_ON);
		join(sheet);
	}

	private static void dissolve(ClientLevel level, Run run, double now) {
		Sheet sheet = new Sheet(run, false, run.last + 1, now);
		for (Iterator<Sheet> it = SHEETS.iterator(); it.hasNext();) {
			Sheet other = it.next();
			if (!other.forming || !other.onLine(run) || other.first > run.last || other.last < run.first)
				continue;
			if (other.finished < 0)
				sheet.from = Math.clamp(other.front(now), run.first, run.last + 1);
			// Lo que quede antes del corte sigue formandose.
			other.last = run.first - 1;
			if (other.last < other.first)
				it.remove();
		}
		sheet.behind = emitterLight(level, sheet, ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER);
		join(sheet);
	}

	/** Largo de la luz que hay dentro del emisor, si la lamina sale directamente de uno. */
	private static double emitterLight(ClientLevel level, Sheet sheet, Block emitter) {
		BlockState source = level.getBlockState(sheet.cell(sheet.first - 1));
		return source.is(emitter) && source.getValue(DirectionalBlock.FACING) == sheet.facing ? EMITTER_LIGHT : 0;
	}

	/** Anade la lamina, uniendola a las que empezaron con ella: un haz largo puede llegar en varios paquetes. */
	private static void join(Sheet sheet) {
		for (Sheet other : SHEETS) {
			if (sheet.startsWith(other))
				sheet.start = Math.min(sheet.start, other.start);
		}
		for (Iterator<Sheet> it = SHEETS.iterator(); sheet.forming && it.hasNext();) {
			Sheet other = it.next();
			if (!sheet.startsWith(other) || !other.foot.equals(sheet.foot))
				continue;
			boolean before = other.last + 1 == sheet.first;
			if (!before && sheet.last + 1 != other.first)
				continue;
			Sheet near = before ? other : sheet, far = before ? sheet : other;
			double from = near.from;
			sheet.behind = near.behind;
			sheet.first = near.first;
			sheet.last = far.last;
			sheet.from = from;
			it.remove();
		}
		SHEETS.add(sheet);
	}

	private static void showBlocks(ClientLevel level, Sheet sheet) {
		sheet.finished = ticks;
		for (int along = sheet.first; along <= sheet.last; along++) {
			long key = sheet.cell(along).asLong();
			REDRAWN.put(key, 0L);
			HIDDEN.remove(key);
		}
		SectionPos a = SectionPos.of(sheet.cell(sheet.first)), b = SectionPos.of(sheet.cell(sheet.last));
		level.setSectionRangeDirty(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()), Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()));
	}

	private static int along(BlockPos pos, Direction facing) {
		return pos.getX() * facing.getStepX() + pos.getY() * facing.getStepY() + pos.getZ() * facing.getStepZ();
	}

	/** Agrupa los bloques en tramos rectos y sin huecos. */
	private static List<Run> runs(Map<BlockPos, Direction> blocks) {
		Map<Run, TreeSet<Integer>> lines = new HashMap<>();
		blocks.forEach((pos, facing) -> {
			int along = along(pos, facing);
			lines.computeIfAbsent(new Run(facing, pos.relative(facing, -along), 0, 0), key -> new TreeSet<>()).add(along);
		});
		List<Run> runs = new ArrayList<>();
		lines.forEach((line, cells) -> {
			int first = cells.first(), last = first;
			for (int along : cells) {
				if (along > last + 1) {
					runs.add(new Run(line.facing, line.foot, first, last));
					first = along;
				}
				last = along;
			}
			runs.add(new Run(line.facing, line.foot, first, last));
		});
		return runs;
	}

	private static void render(LevelSubmitContext context) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null)
			return;
		double now = ticks + context.levelState().worldPartialTicks;
		applyChanges(level, now);
		if (SHEETS.isEmpty())
			return;
		long nanos = System.nanoTime();
		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack pose = context.poseStack();
		for (Sheet sheet : SHEETS) {
			BlockPos origin = sheet.cell(sheet.first);
			pose.pushPose();
			pose.translate(origin.getX() - camera.x + 0.5, origin.getY() - camera.y + 0.5, origin.getZ() - camera.z + 0.5);
			Quaternionf rotation = rotation(sheet.facing);
			pose.mulPose(new Matrix4f().rotation(rotation));
			pose.translate(-0.5, -0.5, -0.5);

			// Desde aqui la luz avanza hacia -Z y la primera celda ocupa z = 0..1.
			float front = (float) (sheet.front(now) - sheet.first);
			float start = (float) -sheet.behind;
			if (!sheet.forming) {
				submitDissolving(context, pose, level, sheet, rotation, start, front, now, camera);
				pose.popPose();
				continue;
			}
			boolean[] drawn = sheet.cellsToDraw(nanos);
			boolean[] left = innerEdges(level, sheet, rotation, -1), right = innerEdges(level, sheet, rotation, 1);
			// El emisor encendido ya dibuja su propia luz: ahi solo va el resplandor.
			context.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.translucentMovingBlock(), (p, buffer) -> drawSurface(p, buffer, rotation, drawn, left, right, front));

			float flash = sheet.finished < 0 ? 0 : (float) Math.max(0, 1 - (now - sheet.finished) / FLASH_TICKS);
			if (sheet.finished < 0 || flash > 0)
				context.submitNodeCollector().order(1).submitCustomGeometry(pose, RenderTypes.beaconBeam(GLOW_TEXTURE, true), (p, buffer) -> {
					if (flash > 0) {
						glow(p, buffer, start, front, FLASH_ALPHA * flash, FLASH_ALPHA * flash);
					} else if (front > start) {
						glow(p, buffer, Math.max(start, front - GLOW_LENGTH), front, 0, GLOW_ALPHA);
						tip(p, buffer, front);
					}
				});
			pose.popPose();
		}
	}

	/** Agujeros que crecen por toda la lamina a la vez, con el borde encendido, mientras lo que queda se apaga. */
	private static void submitDissolving(LevelSubmitContext context, PoseStack pose, ClientLevel level, Sheet sheet, Quaternionf rotation, float start, float end, double now, Vec3 camera) {
		float age = (float) Math.clamp((now - sheet.start) / DISSOLVE_TICKS, 0, 1);
		float gone = DISSOLVE_START + (1 - DISSOLVE_START) * age;
		// Si se vuelve a encender, la luz nueva tapa los restos de la anterior.
		double covered = sheet.first + start;
		for (Sheet other : SHEETS) {
			if (other.forming && other.facing == sheet.facing && other.foot.equals(sheet.foot) && other.first <= sheet.last && other.last >= sheet.first)
				covered = Math.max(covered, other.front(now));
		}
		float from = (float) (covered - sheet.first);
		if (from >= end || gone >= 1)
			return;
		boolean[] left = innerEdges(level, sheet, rotation, -1), right = innerEdges(level, sheet, rotation, 1);
		int[] steps = new int[sheet.last - sheet.first + 2];
		for (int i = 0; i < steps.length; i++) {
			// De lejos no se distinguen los pixeles: se agrupan para dibujar menos.
			double distance = Vec3.atCenterOf(sheet.cell(sheet.first + i - 1)).distanceTo(camera);
			steps[i] = distance < 14 ? 1 : distance < 32 ? 2 : 4;
		}
		int side = along(sheet.foot, side(rotation, 1));
		context.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.translucentMovingBlock(), (p, buffer) -> {
			Sprites sprites = new Sprites();
			float alpha = 1 - 0.5f * age;
			scan(sheet, side, steps, from, end, gone, 2, (cell, x0, x1, z0, z1) -> surface(p, buffer, rotation, sprites, cell, x0, x1, z0, z1, alpha, x0 == 0 && !left[cell + 1], x1 == 1 && !right[cell + 1]));
		});
		context.submitNodeCollector().order(1).submitCustomGeometry(pose, RenderTypes.beaconBeam(GLOW_TEXTURE, true), (p, buffer) -> scan(sheet, side, steps, from, end, gone, gone + DISSOLVE_EDGE, (cell, x0, x1, z0, z1) -> {
			float top = TOP + GLOW_OFFSET, bottom = BOTTOM - GLOW_OFFSET;
			glowVertex(p, buffer, x0, top, z0 - cell, GLOW_ALPHA);
			glowVertex(p, buffer, x0, top, z1 - cell, GLOW_ALPHA);
			glowVertex(p, buffer, x1, top, z1 - cell, GLOW_ALPHA);
			glowVertex(p, buffer, x1, top, z0 - cell, GLOW_ALPHA);

			glowVertex(p, buffer, x0, bottom, z1 - cell, GLOW_ALPHA);
			glowVertex(p, buffer, x0, bottom, z0 - cell, GLOW_ALPHA);
			glowVertex(p, buffer, x1, bottom, z0 - cell, GLOW_ALPHA);
			glowVertex(p, buffer, x1, bottom, z1 - cell, GLOW_ALPHA);
		}));
	}

	@FunctionalInterface
	private interface Patch {
		/** Rectangulo dentro de una celda, de 0 a 1; z crece hacia el emisor. */
		void draw(int cell, float x0, float x1, float z0, float z1);
	}

	/** Recorre los pixeles que desaparecen entre min y max, uniendo los seguidos de cada fila. */
	private static void scan(Sheet sheet, int side, int[] steps, float from, float end, float min, float max, Patch patch) {
		for (int cell = from < 0 ? -1 : (int) from; cell < steps.length - 1 && cell < end; cell++) {
			int step = steps[cell + 1];
			for (int row = 0; row < 16; row += step) {
				// row cuenta desde el lado del emisor, como la luz.
				float a = Math.max(cell + row / 16f, from), b = Math.min(cell + (row + step) / 16f, end);
				if (b <= a)
					continue;
				int line = (sheet.first + cell) * 16 + row + step / 2;
				int begin = -1;
				for (int x = 0; x <= 16; x += step) {
					float order = x < 16 ? DissolvePattern.at(side * 16 + x + step / 2, line) : -1;
					boolean inside = order >= min && order < max;
					if (inside && begin < 0) {
						begin = x;
					} else if (!inside && begin >= 0) {
						patch.draw(cell, begin / 16f, x / 16f, 1 - b + cell, 1 - a + cell);
						begin = -1;
					}
				}
			}
		}
	}

	/** Hacia donde queda, en el mundo, el lado izquierdo (-1) o derecho (1) de la lamina. */
	private static Direction side(Quaternionf rotation, int x) {
		Vector3f side = rotation.transform(new Vector3f(x, 0, 0));
		return Direction.getApproximateNearest(side.x, side.y, side.z);
	}

	/** Celdas, empezando por la del emisor, cuyo borde toca otra luz y por tanto no se dibuja. */
	private static boolean[] innerEdges(ClientLevel level, Sheet sheet, Quaternionf rotation, int x) {
		Direction side = side(rotation, x);
		BlockPos foot = sheet.foot.relative(side);
		boolean[] inner = new boolean[sheet.last - sheet.first + 2];
		for (int i = 0; i < inner.length; i++) {
			int along = sheet.first + i - 1;
			inner[i] = isLight(level.getBlockState(foot.relative(sheet.facing, along)));
		}
		for (Sheet other : SHEETS) {
			if (other.forming || sheet.forming || other.facing != sheet.facing || !other.foot.equals(foot))
				continue;
			for (int i = 0; i < inner.length; i++)
				inner[i] |= other.covers(sheet.first + i - 1);
		}
		return inner;
	}

	/** La misma rotacion que aplica el blockstate a un modelo que apunta al norte. */
	private static Quaternionf rotation(Direction facing) {
		return switch (facing) {
			case UP -> new Quaternionf().rotationX(Mth.HALF_PI);
			case DOWN -> new Quaternionf().rotationX(-Mth.HALF_PI);
			case EAST -> new Quaternionf().rotationY(-Mth.HALF_PI);
			case SOUTH -> new Quaternionf().rotationY(Mth.PI);
			case WEST -> new Quaternionf().rotationY(Mth.HALF_PI);
			default -> new Quaternionf();
		};
	}

	/** La lamina que se forma, celda a celda y cortada en el frente. */
	private static void drawSurface(PoseStack.Pose pose, VertexConsumer buffer, Quaternionf rotation, boolean[] drawn, boolean[] left, boolean[] right, float front) {
		Sprites sprites = new Sprites();
		for (int cell = 0; cell < drawn.length && cell < front; cell++) {
			if (drawn[cell])
				surface(pose, buffer, rotation, sprites, cell, 0, 1, 1 - Math.min(1, front - cell), 1, 1, !left[cell + 1], !right[cell + 1]);
		}
	}

	/** Un trozo de las caras del modelo light_bridge; los bordes, solo si se piden. */
	private static void surface(PoseStack.Pose pose, VertexConsumer buffer, Quaternionf rotation, Sprites sprites, int cell, float x0, float x1, float z0, float z1, float alpha, boolean left, boolean right) {
		// z0 y z1 van dentro de la celda, como la textura.
		float far = z0 - cell, near = z1 - cell;
		quad(pose, buffer, rotation, Direction.UP, sprites.up, alpha, x0, TOP, far, x0, z0, x0, TOP, near, x0, z1, x1, TOP, near, x1, z1, x1, TOP, far, x1, z0);
		quad(pose, buffer, rotation, Direction.DOWN, sprites.down, alpha, x0, BOTTOM, near, x0, 1 - z1, x0, BOTTOM, far, x0, 1 - z0, x1, BOTTOM, far, x1, 1 - z0, x1, BOTTOM, near, x1, 1 - z1);
		if (left)
			quad(pose, buffer, rotation, Direction.WEST, sprites.left, alpha, 0, TOP, far, z0, 0, 0, BOTTOM, far, z0, 1 / 16f, 0, BOTTOM, near, z1, 1 / 16f, 0, TOP, near, z1, 0);
		if (right)
			quad(pose, buffer, rotation, Direction.EAST, sprites.right, alpha, 1, TOP, near, 1 - z1, 0, 1, BOTTOM, near, 1 - z1, 1 / 16f, 1, BOTTOM, far, 1 - z0, 1 / 16f, 1, TOP, far, 1 - z0, 0);
	}

	private static final class Sprites {
		final TextureAtlasSprite up = sprite("light_section_animated"), down = sprite("light_section_down_animated");
		final TextureAtlasSprite left = sprite("light_section_left_animated"), right = sprite("light_section_right_animated");
	}

	private static TextureAtlasSprite sprite(String name) {
		return Minecraft.getInstance().getAtlasManager().get(new SpriteId(TextureAtlas.LOCATION_BLOCKS, Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "block/" + name)));
	}

	/** Cuatro vertices de cinco valores: x, y, z, u, v. */
	private static void quad(PoseStack.Pose pose, VertexConsumer buffer, Quaternionf rotation, Direction face, TextureAtlasSprite sprite, float alpha, float... v) {
		Vector3f normal = rotation.transform(new Vector3f(face.getStepX(), face.getStepY(), face.getStepZ()));
		int shade = Math.round(255 * shade(normal));
		for (int i = 0; i < 20; i += 5) {
			buffer.addVertex(pose, v[i], v[i + 1], v[i + 2]).setColor(shade, shade, shade, Math.round(255 * alpha)).setUv(sprite.getU(v[i + 3]), sprite.getV(v[i + 4])).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, face.getStepX(), face.getStepY(),
					face.getStepZ());
		}
	}

	/** Sombreado por orientacion que el juego aplica a las caras de los bloques. */
	private static float shade(Vector3f normal) {
		if (Math.abs(normal.y) > 0.5f)
			return normal.y > 0 ? 1 : 0.5f;
		return Math.abs(normal.z) > 0.5f ? 0.8f : 0.6f;
	}

	/** Resplandor sobre las dos caras grandes, de alphaA en el tramo a hasta alphaB en el b. */
	private static void glow(PoseStack.Pose pose, VertexConsumer buffer, float a, float b, float alphaA, float alphaB) {
		float near = 1 - a, far = 1 - b;
		for (float y : new float[]{TOP + GLOW_OFFSET, BOTTOM - GLOW_OFFSET}) {
			glowVertex(pose, buffer, 0, y, far, alphaB);
			glowVertex(pose, buffer, 0, y, near, alphaA);
			glowVertex(pose, buffer, 1, y, near, alphaA);
			glowVertex(pose, buffer, 1, y, far, alphaB);

			glowVertex(pose, buffer, 1, y, far, alphaB);
			glowVertex(pose, buffer, 1, y, near, alphaA);
			glowVertex(pose, buffer, 0, y, near, alphaA);
			glowVertex(pose, buffer, 0, y, far, alphaB);
		}
	}

	/** Borde brillante del frente, visible por los dos lados. */
	private static void tip(PoseStack.Pose pose, VertexConsumer buffer, float front) {
		float z = 1 - front;
		glowVertex(pose, buffer, 0, TOP, z, 1);
		glowVertex(pose, buffer, 1, TOP, z, 1);
		glowVertex(pose, buffer, 1, BOTTOM, z, 1);
		glowVertex(pose, buffer, 0, BOTTOM, z, 1);

		glowVertex(pose, buffer, 0, BOTTOM, z, 1);
		glowVertex(pose, buffer, 1, BOTTOM, z, 1);
		glowVertex(pose, buffer, 1, TOP, z, 1);
		glowVertex(pose, buffer, 0, TOP, z, 1);
	}

	private static void glowVertex(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float z, float alpha) {
		buffer.addVertex(pose, x, y, z).setColor(GLOW_RED, GLOW_GREEN, GLOW_BLUE, Math.round(255 * alpha)).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
	}

	/** Tramo recto de bloques contiguos. foot es el punto de la recta en el que along vale 0. */
	private record Run(Direction facing, BlockPos foot, int first, int last) {
	}

	private static final class Sheet {
		final Direction facing;
		final BlockPos foot;
		final boolean forming;
		int first, last;
		/** Donde estaba el frente al empezar; si se desintegra, hasta donde hay luz. */
		double from;
		double start;
		double finished = -1;
		/** Luz que queda por detras de la primera celda, dentro del emisor. */
		double behind;

		Sheet(Run run, boolean forming, double from, double start) {
			this.facing = run.facing;
			this.foot = run.foot;
			this.first = run.first;
			this.last = run.last;
			this.forming = forming;
			this.from = from;
			this.start = start;
		}

		boolean onLine(Run run) {
			return facing == run.facing && foot.equals(run.foot);
		}

		/** Las dos se forman, o se desintegran, hacia el mismo lado y casi a la vez. */
		boolean startsWith(Sheet other) {
			return forming == other.forming && facing == other.facing && finished < 0 && other.finished < 0 && Math.abs(start - other.start) <= JOIN_TICKS;
		}

		BlockPos cell(int along) {
			return foot.relative(facing, along);
		}

		double front(double now) {
			if (!forming)
				return from;
			double age = Math.max(0, now - start);
			return Math.min(last + 1, from + SPEED * age + ACCELERATION * age * age);
		}

		/** Si la celda tiene luz que dibujar, contando la que hay dentro del emisor. */
		boolean covers(int along) {
			return along >= first - (behind > 0 ? 1 : 0) && along < from;
		}

		/** Las celdas cuyos bloques ya se ven dejan de dibujarse como lamina. */
		boolean[] cellsToDraw(long nanos) {
			boolean[] draw = new boolean[last - first + 1];
			for (int i = 0; i < draw.length; i++) {
				Long redrawn = finished < 0 ? null : REDRAWN.get(cell(first + i).asLong());
				draw[i] = redrawn == null || redrawn == 0 || nanos - redrawn < HANDOVER_NANOS;
			}
			return draw;
		}
	}
}
