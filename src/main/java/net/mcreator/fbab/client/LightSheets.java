package net.mcreator.fbab.client;

import net.mcreator.fbab.dome.Dome;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollection;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.emitter.LightPassage;

/**
 * Animacion de los puentes y las barreras de luz al encenderse y apagarse.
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
	static final double DISSOLVE_TICKS = 7;
	/** Parte de la lamina que ya falta en el primer instante. */
	static final float DISSOLVE_START = 0.15f;
	/** Parte de la lamina, junto a los agujeros, que brilla por estar a punto de desaparecer. */
	static final float DISSOLVE_EDGE = 0.1f;
	/** Haces que empiezan con esta diferencia de ticks o menos avanzan, o se desintegran, como uno solo. */
	private static final int JOIN_TICKS = 2;
	static final double FLASH_TICKS = 6;
	/** Espera maxima a que el juego vuelva a dibujar los bloques (los que no se ven no se dibujan). */
	private static final double HANDOVER_TICKS = 20;

	static final int FULL_BRIGHT = 0xF000F0;
	static final float GLOW_LENGTH = 2.5f, GLOW_OFFSET = 0.004f;
	static final float GLOW_ALPHA = 0.85f, FLASH_ALPHA = 0.35f;
	private static final int GLOW_RED = 215, GLOW_GREEN = 250, GLOW_BLUE = 255;
	/**
	 * Con la textura de los bloques, pero sin escribir profundidad: si no, al dibujarse antes que los
	 * bloques translucidos del mundo borrarian los que tienen detras.
	 */
	static final RenderType SURFACE = RenderType.create("forerunner_light_surface", RenderSetup.builder(stage -> RenderPipelines.beaconBeam(new RenderPipelines.BeaconBeamParameters(true, stage)))
			.withTexture("Sampler0", TextureAtlas.LOCATION_BLOCKS, () -> RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.NEAREST, true)).sortOnUpload().createRenderSetup());
	/**
	 * Solo guarda la profundidad de esas superficies, cuando ya se han dibujado: es lo que hace el juego con los
	 * bloques translucidos. Sin ella, Distant Horizons dibuja encima los arboles y el agua lejanos que hay detras.
	 */
	private static final RenderType DEPTH = RenderType.create("forerunner_light_depth", RenderSetup.nonOitBuilder(RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "pipeline/light_depth")).withVertexShader("core/rendertype_beacon_beam").withFragmentShader("core/rendertype_beacon_beam").withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexBinding(0, DefaultVertexFormat.BLOCK).withPrimitiveTopology(PrimitiveTopology.QUADS).withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
			.withColorTargetState(new ColorTargetState(Optional.empty(), ColorTargetState.WRITE_NONE)).build())
			.withTexture("Sampler0", TextureAtlas.LOCATION_BLOCKS).createRenderSetup());
	/** Despues de todo lo demas de este mod, para no tapar lo que se ve a traves de la luz. */
	private static final int DEPTH_ORDER = 9;
	static final Identifier GLOW_TEXTURE = Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "textures/effect/glow.png");

	/** Bloques que no se deben dibujar. Lo consultan los hilos que construyen los chunks. */
	private static final Set<Long> HIDDEN = ConcurrentHashMap.newKeySet();
	/** Bloques que vuelven a dibujarse: momento en que se construyo su malla, o 0 si aun no. */
	private static final Map<Long, MeshSwap> REDRAWN = new ConcurrentHashMap<>();

	/** Bloques de luces a punto de caer, que se dibujan aqui para que parpadeen: momento en que los dejo su chunk, o 0 si aun no. */
	private static final Map<Long, MeshSwap> LOOSE = new ConcurrentHashMap<>();
	/** Laminas de esas luces, por emisor. */
	private static final Map<BlockPos, Sheet> UNSTEADY = new HashMap<>();

	private static final Map<BlockPos, BlockState> PLACED = new HashMap<>();
	private static final Map<BlockPos, BlockState> REMOVED = new HashMap<>();
	private static final List<Sheet> SHEETS = new ArrayList<>();
	private static long ticks;

	private LightSheets() {
	}

	public static void register() {
		LightLook.register();
		ModelLoadingPlugin.register(plugin -> plugin.modifyBlockModelAfterBake().register((model, context) -> LightShape.of(context.state()) != null ? new LightSheetModel(model) : model));
		ClientTickEvents.END_LEVEL_TICK.register(LightSheets::tick);
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> clear());
		LevelRenderEvents.COLLECT_SUBMITS.register(LightSheets::render);
		LightPulses.register();
	}

	/** Lo llama ClientLevelMixin en el hilo del cliente, antes de que se reconstruya el chunk. */
	public static void onBlockChanged(BlockPos changed, BlockState oldState, BlockState newState) {
		LightPulses.onBlockChanged(changed, oldState, newState);
		LightShape was = LightShape.of(oldState), is = LightShape.of(newState);
		if (was == is) {
			if (is == LightShape.SOFT_BARRIER && oldState.getValue(LightPassage.BEAM) != newState.getValue(LightPassage.BEAM))
				redraw(changed);
			return;
		}
		BlockPos pos = changed.immutable();
		if (was != null) {
			if (PLACED.remove(pos) == null)
				REMOVED.put(pos, oldState);
			HIDDEN.remove(pos.asLong());
			REDRAWN.remove(pos.asLong());
			LOOSE.remove(pos.asLong());
		}
		if (is != null) {
			BlockState removed = REMOVED.get(pos);
			if (removed != null && LightShape.of(removed) == is) {
				// Apagado y encendido en el mismo tick: se queda como estaba.
				REMOVED.remove(pos);
			} else {
				PLACED.put(pos, newState);
				HIDDEN.add(pos.asLong());
			}
		}
	}

	/** El juego no ve diferencia entre una barrera con haz de energia dentro y otra sin el: usan el mismo modelo. */
	private static void redraw(BlockPos pos) {
		ClientLevel level = Minecraft.getInstance().level;
		int x = SectionPos.blockToSectionCoord(pos.getX()), y = SectionPos.blockToSectionCoord(pos.getY()), z = SectionPos.blockToSectionCoord(pos.getZ());
		if (level != null)
			level.setSectionRangeDirty(x, y, z, x, y, z);
	}

	/** Si la luz de esa posicion aun no se ve, porque se esta formando. */
	static boolean isHidden(BlockPos pos) {
		return HIDDEN.contains(pos.asLong());
	}

	/** Lo llaman los hilos que construyen los chunks. */
	static boolean shouldDrawBlock(BlockPos pos) {
		long key = pos.asLong();
		if (HIDDEN.contains(key) || LOOSE.computeIfPresent(key, (k, swap) -> swap == MeshSwap.PENDING ? MeshSwap.at(pos) : swap) != null)
			return false;
		REDRAWN.computeIfPresent(key, (k, swap) -> swap == MeshSwap.PENDING ? MeshSwap.at(pos) : swap);
		return true;
	}

	private static void clear() {
		HIDDEN.clear();
		REDRAWN.clear();
		PLACED.clear();
		REMOVED.clear();
		SHEETS.clear();
		LOOSE.clear();
		UNSTEADY.clear();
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
		updateUnsteady(level);
	}

	/** Pasa de los chunks a laminas las luces que estan a punto de caer, y las devuelve cuando se recuperan. */
	private static void updateUnsteady(ClientLevel level) {
		Map<BlockPos, LightSparks.Unrest> now = LightSparks.unsteady();
		for (Iterator<Map.Entry<BlockPos, Sheet>> it = UNSTEADY.entrySet().iterator(); it.hasNext();) {
			Map.Entry<BlockPos, Sheet> entry = it.next();
			if (now.containsKey(entry.getKey()) && LightPulses.beam(entry.getKey()) != null)
				continue;
			it.remove();
			settle(level, entry.getValue());
		}
		now.forEach((emitter, unrest) -> {
			LightPulses.Beam beam = LightPulses.beam(emitter);
			if (beam == null || beam.length == 0)
				return;
			int first = along(beam.cell(0), beam.facing), last = first + beam.length - 1;
			Sheet sheet = UNSTEADY.get(emitter);
			if (sheet == null || sheet.shape != beam.shape || sheet.facing != beam.facing || sheet.last != last) {
				Sheet old = sheet;
				sheet = new Sheet(new Run(beam.shape, beam.facing, beam.emitter.relative(beam.facing, 1 - first), first, last), true, last + 1, ticks);
				UNSTEADY.put(emitter, sheet);
				for (int along = first; along <= last; along++)
					LOOSE.putIfAbsent(sheet.cell(along).asLong(), MeshSwap.PENDING);
				redraw(level, sheet);
				if (old != null) {
					// Ha cambiado de largo: lo que ya no es suyo vuelve a su chunk.
					for (int along = old.first; along <= old.last; along++) {
						if (!old.sameLine(sheet) || along > last)
							LOOSE.remove(old.cell(along).asLong());
					}
					redraw(level, old);
				}
			}
			sheet.unrest = unrest;
		});
	}

	/** Los bloques que quedan de una luz que parpadeaba vuelven a su chunk. */
	private static void settle(ClientLevel level, Sheet sheet) {
		int last = sheet.first - 1;
		while (last < sheet.last && LOOSE.containsKey(sheet.cell(last + 1).asLong()))
			last++;
		for (int along = sheet.first; along <= sheet.last; along++) {
			long key = sheet.cell(along).asLong();
			if (LOOSE.remove(key) != null)
				REDRAWN.put(key, MeshSwap.PENDING);
		}
		if (last < sheet.first)
			return;
		Sheet steady = new Sheet(new Run(sheet.shape, sheet.facing, sheet.foot, sheet.first, last), true, last + 1, ticks);
		steady.finished = ticks;
		steady.quiet = true;
		SHEETS.add(steady);
		redraw(level, steady);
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
		LightPulses.refreshLine(level, run.shape, run.facing, sheet.cell(run.first));
		sheet.behind = emitterLight(level, sheet);
		join(sheet);
	}

	private static void dissolve(ClientLevel level, Run run, double now) {
		Sheet sheet = new Sheet(run, false, run.last + 1, now);
		sheet.fades = sheet.findFades();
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
		sheet.behind = emitterLight(level, sheet);
		join(sheet);
	}

	/** Largo de la luz que hay dentro del emisor, si la lamina sale directamente de uno. */
	private static double emitterLight(ClientLevel level, Sheet sheet) {
		BlockState source = level.getBlockState(sheet.cell(sheet.first - 1));
		return source.is(sheet.shape.emitter(sheet.forming)) && source.getValue(DirectionalBlock.FACING) == sheet.facing ? sheet.shape.emitterLight : 0;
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
			REDRAWN.put(key, MeshSwap.PENDING);
			HIDDEN.remove(key);
		}
		redraw(level, sheet);
	}

	private static void redraw(ClientLevel level, Sheet sheet) {
		SectionPos a = SectionPos.of(sheet.cell(sheet.first)), b = SectionPos.of(sheet.cell(sheet.last));
		level.setSectionRangeDirty(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()), Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()));
	}

	static int along(BlockPos pos, Direction facing) {
		return pos.getX() * facing.getStepX() + pos.getY() * facing.getStepY() + pos.getZ() * facing.getStepZ();
	}

	/** Agrupa los bloques en tramos rectos y sin huecos. */
	private static List<Run> runs(Map<BlockPos, BlockState> blocks) {
		Map<Run, TreeSet<Integer>> lines = new HashMap<>();
		blocks.forEach((pos, state) -> {
			Direction facing = state.getValue(DirectionalBlock.FACING);
			int along = along(pos, facing);
			lines.computeIfAbsent(new Run(LightShape.of(state), facing, pos.relative(facing, -along), 0, 0), key -> new TreeSet<>()).add(along);
		});
		List<Run> runs = new ArrayList<>();
		lines.forEach((line, cells) -> {
			int first = cells.first(), last = first;
			for (int along : cells) {
				if (along > last + 1) {
					runs.add(new Run(line.shape, line.facing, line.foot, first, last));
					first = along;
				}
				last = along;
			}
			runs.add(new Run(line.shape, line.facing, line.foot, first, last));
		});
		return runs;
	}

	private static void render(LevelSubmitContext context) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null)
			return;
		double now = ticks + context.levelState().worldPartialTicks;
		applyChanges(level, now);
		if (SHEETS.isEmpty() && UNSTEADY.isEmpty())
			return;
		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack pose = context.poseStack();
		List<Sheet> sheets = new ArrayList<>(SHEETS);
		sheets.addAll(UNSTEADY.values());
		for (Sheet sheet : sheets) {
			BlockPos origin = sheet.cell(sheet.first);
			pose.pushPose();
			pose.translate(origin.getX() - camera.x + 0.5, origin.getY() - camera.y + 0.5, origin.getZ() - camera.z + 0.5);
			Quaternionf rotation = sheet.shape.rotation(sheet.facing);
			pose.mulPose(new Matrix4f().rotation(rotation));
			pose.translate(-0.5, -0.5, -0.5);

			// Desde aqui la luz avanza hacia -Z y la primera celda ocupa z = 0..1.
			float front = (float) (sheet.front(now) - sheet.first);
			float start = (float) -sheet.behind;
			// En las que parpadean casi nunca cambia, y pueden durar mucho.
			if (sheet.sides == null || (sheet.unrest == null ? sheet.sidesTick != ticks || sheet.sidesCount != SHEETS.size() : ticks - sheet.sidesTick >= 10)) {
				sheet.sides = sides(level, sheet, rotation);
				sheet.sidesTick = ticks;
				if (sheet.forming)
					sheet.fades = sheet.findFades();
				sheet.sidesCount = SHEETS.size();
			}
			List<Side> sides = sheet.sides;
			boolean clear = !isVeiled(level, camera, Vec3.atCenterOf(sheet.cell((sheet.first + sheet.last) / 2)), null);
			if (sheet.forming) {
				submitForming(context, pose, level, sheet, rotation, sides, start, front, now, clear);
			} else {
				submitDissolving(context, pose, sheet, rotation, sides, start, front, now, camera, clear);
			}
			pose.popPose();
		}
	}

	/** Si es probable que haya algo translucido del mundo entre los ojos y ese punto. */
	static boolean isVeiled(ClientLevel level, Vec3 eye, Vec3 target, @Nullable Dome except) {
		BlockPos at = BlockPos.containing(eye);
		return level.getFluidState(at).isEmpty() != level.getFluidState(BlockPos.containing(target)).isEmpty() || isScreened(level, eye, target, except);
	}

	/** Lo mismo sin contar el agua, para lo que ya mira por partes cual queda bajo su superficie. */
	static boolean isScreened(ClientLevel level, Vec3 eye, Vec3 target, @Nullable Dome except) {
		BlockPos at = BlockPos.containing(eye);
		return LightShape.of(level.getBlockState(at)) == LightShape.SOFT_BARRIER && !isHidden(at) || DomeRenderer.separates(eye, target, except);
	}

	/** Una superficie que se ve sin nada translucido delante, o la que hay detras. */
	static void submitSurface(LevelSubmitContext context, PoseStack pose, boolean afterWater, SubmitNodeCollector.CustomGeometryRenderer renderer) {
		submitSurface(context, pose, afterWater, renderer, renderer);
	}

	/** @param depth la misma superficie sin sus agujeros: para la profundidad no importan, y dibujarlos cuesta mucho */
	static void submitSurface(LevelSubmitContext context, PoseStack pose, boolean afterWater, SubmitNodeCollector.CustomGeometryRenderer renderer, SubmitNodeCollector.CustomGeometryRenderer depth) {
		submit(context, pose, SURFACE, 0, afterWater, renderer);
		if (afterWater)
			submit(context, pose, DEPTH, DEPTH_ORDER, true, depth);
	}

	/** Para algo que se dibuja antes que el agua: la que tenga detras ya no se pinta encima. */
	static void submitDepth(LevelSubmitContext context, PoseStack pose, SubmitNodeCollector.CustomGeometryRenderer depth) {
		submit(context, pose, DEPTH, DEPTH_ORDER, false, depth);
	}

	/**
	 * @param afterWater se dibuja despues de lo translucido del mundo: encima del agua que haya detras,
	 *                   pero no se ve a traves de lo que haya delante. Si no, se dibuja antes, y al reves.
	 */
	static void submit(LevelSubmitContext context, PoseStack pose, RenderType type, int order, boolean afterWater, SubmitNodeCollector.CustomGeometryRenderer renderer) {
		if (afterWater && context.submitNodeCollector().order(order) instanceof SubmitNodeCollection nodes) {
			nodes.afterTerrain.submit(new CustomFeatureRenderer.Submit(pose.last().copy(), type, renderer));
		} else {
			context.submitNodeCollector().order(order).submitCustomGeometry(pose, type, renderer);
		}
	}

	private static void submitForming(LevelSubmitContext context, PoseStack pose, ClientLevel level, Sheet sheet, Quaternionf rotation, List<Side> sides, float start, float front, double now, boolean clear) {
		LightShape shape = sheet.shape;
		boolean[] drawn = sheet.cellsToDraw();
		float opacity = sheet.unrest == null ? 1 : sheet.unrest.opacity(now);
		int last = drawn.length - 1;
		boolean cap = shape == LightShape.SOFT_BARRIER && (front <= last || drawn[last] && (front <= last + 0.999f || Block.shouldRenderFace(sheet.state(), level.getBlockState(sheet.cell(sheet.last + 1)), sheet.facing)));
		int capCell = Math.clamp((int) Math.ceil(front) - 1, 0, last);
		float capAlpha = opacity * (sheet.fades[capCell] == null ? 1 : sheet.fades[capCell].alpha(1 - (front - capCell)));
		// El emisor encendido ya dibuja su propia luz: ahi solo va el resplandor.
		submitSurface(context, pose, clear, (p, buffer) -> {
			for (Side side : sides) {
				for (int cell = 0; cell < drawn.length && cell < front; cell++) {
					if (drawn[cell] && !side.hidden[cell + 1])
						surface(p, buffer, rotation, side, cell, side.plane.from(), side.plane.to(), 1 - Math.min(1, front - cell), 1, sheet.fades[cell], opacity);
				}
			}
			if (cap)
				cap(p, buffer, rotation, 1 - front, capAlpha);
		});

		float flash = sheet.finished < 0 || sheet.quiet ? 0 : (float) Math.max(0, 1 - (now - sheet.finished) / FLASH_TICKS);
		if ((sheet.finished >= 0 || sheet.unrest != null) && flash <= 0)
			return;
		submit(context, pose, RenderTypes.beaconBeam(GLOW_TEXTURE, true), 1, clear, (p, buffer) -> {
			boolean flashing = flash > 0;
			if (!flashing && front <= start)
				return;
			float from = flashing ? start : Math.max(start, front - GLOW_LENGTH);
			for (Side side : sides) {
				if (side.plane.edge() || side.plane.inner())
					continue;
				// Por celdas solo si algun vecino tapa parte de la cara.
				for (int cell = from < 0 ? -1 : (int) from; cell < front && cell <= last; cell++) {
					if (side.hidden[cell + 1])
						continue;
					int end = cell;
					while (end < last && end + 1 < front && !side.hidden[end + 2])
						end++;
					float a = Math.max(cell, from), b = Math.min(end + 1, front);
					float alphaA = flashing ? FLASH_ALPHA * flash : GLOW_ALPHA * (a - from) / (front - from);
					float alphaB = flashing ? FLASH_ALPHA * flash : GLOW_ALPHA * (b - from) / (front - from);
					if (b > a)
						glow(p, buffer, side.plane, side.plane.from(), side.plane.to(), 1 - b, 1 - a, alphaB, alphaA, true);
					cell = end;
				}
			}
			if (!flashing)
				tip(p, buffer, shape, front);
		});
	}

	/** Agujeros que crecen por toda la lamina a la vez, con el borde encendido, mientras lo que queda se apaga. */
	private static void submitDissolving(LevelSubmitContext context, PoseStack pose, Sheet sheet, Quaternionf rotation, List<Side> sides, float start, float end, double now, Vec3 camera, boolean clear) {
		float age = (float) Math.clamp((now - sheet.start) / DISSOLVE_TICKS, 0, 1);
		float gone = DISSOLVE_START + (1 - DISSOLVE_START) * age;
		// Si se vuelve a encender, la luz nueva tapa los restos de la anterior.
		double covered = sheet.first + start;
		for (Sheet other : SHEETS) {
			if (other.forming && other.sameLine(sheet) && other.first <= sheet.last && other.last >= sheet.first)
				covered = Math.max(covered, other.front(now));
		}
		float from = (float) (covered - sheet.first);
		if (from >= end || gone >= 1)
			return;
		int[] steps = new int[sheet.last - sheet.first + 2];
		for (int i = 0; i < steps.length; i++) {
			// De lejos no se distinguen los pixeles: se agrupan para dibujar menos.
			double distance = Vec3.atCenterOf(sheet.cell(sheet.first + i - 1)).distanceTo(camera);
			steps[i] = distance < 14 ? 1 : distance < 32 ? 2 : 4;
		}
		float alpha = 1 - 0.5f * age;
		submitSurface(context, pose, clear, (p, buffer) -> {
			for (Side side : sides)
				scan(sheet, side, steps, from, end, gone, 2, (cell, s0, s1, z0, z1) -> surface(p, buffer, rotation, side, cell, s0, s1, z0, z1, cell < 0 ? null : sheet.fades[cell], alpha));
		}, (p, buffer) -> {
			for (Side side : sides) {
				for (int cell = from < 0 ? -1 : (int) from; cell < steps.length - 1 && cell < end; cell++) {
					if (!side.hidden[cell + 1])
						surface(p, buffer, rotation, side, cell, side.plane.from(), side.plane.to(), 1 - Math.min(1, end - cell), 1 - Math.max(0, from - cell), cell < 0 ? null : sheet.fades[cell], alpha);
				}
			}
		});
		submit(context, pose, RenderTypes.beaconBeam(GLOW_TEXTURE, true), 1, clear, (p, buffer) -> {
			for (Side side : sides) {
				if (!side.plane.edge() && !side.plane.inner())
					scan(sheet, side, steps, from, end, gone, gone + DISSOLVE_EDGE, (cell, s0, s1, z0, z1) -> glow(p, buffer, side.plane, s0, s1, z0 - cell, z1 - cell, GLOW_ALPHA, GLOW_ALPHA, sheet.shape == LightShape.SOFT_BARRIER));
			}
		});
	}

	@FunctionalInterface
	private interface Patch {
		/** Rectangulo dentro de una celda, de 0 a 1; z crece hacia el emisor. */
		void draw(int cell, float s0, float s1, float z0, float z1);
	}

	/** Recorre los pixeles de una cara que desaparecen entre min y max, uniendo los seguidos de cada fila. */
	private static void scan(Sheet sheet, Side side, int[] steps, float from, float end, float min, float max, Patch patch) {
		LightShape.Plane plane = side.plane;
		for (int cell = from < 0 ? -1 : (int) from; cell < steps.length - 1 && cell < end; cell++) {
			if (side.hidden[cell + 1])
				continue;
			int step = steps[cell + 1];
			for (int row = 0; row < 16; row += step) {
				// row cuenta desde el lado del emisor, como la luz.
				float a = Math.max(cell + row / 16f, from), b = Math.min(cell + (row + step) / 16f, end);
				if (b <= a)
					continue;
				float z0 = 1 - b + cell, z1 = 1 - a + cell;
				int line = (sheet.first + cell) * 16 + row + step / 2;
				if (plane.edge()) {
					float order = DissolvePattern.at(side.pattern + plane.pixel() / step * step + step / 2, line);
					if (order >= min && order < max)
						patch.draw(cell, plane.from(), plane.to(), z0, z1);
					continue;
				}
				int begin = -1;
				for (int s = 0; s <= 16; s += step) {
					float order = s < 16 ? DissolvePattern.at(side.pattern + s + step / 2, line) : -1;
					boolean inside = order >= min && order < max;
					if (inside && begin < 0) {
						begin = s;
					} else if (!inside && begin >= 0) {
						patch.draw(cell, begin / 16f, s / 16f, z0, z1);
						begin = -1;
					}
				}
			}
		}
	}

	/** Una cara de la lamina: en que celdas la tapa un vecino (empezando por la del emisor) y donde empieza su patron. */
	private record Side(LightShape.Plane plane, TextureAtlasSprite sprite, boolean[] hidden, int pattern) {
	}

	private static List<Side> sides(ClientLevel level, Sheet sheet, Quaternionf rotation) {
		Map<Direction, boolean[]> hidden = new EnumMap<>(Direction.class);
		boolean[] none = new boolean[sheet.last - sheet.first + 2];
		List<Side> sides = new ArrayList<>();
		for (LightShape.Plane plane : sheet.shape.planes) {
			boolean[] cells = plane.cull() == null ? none : hidden.computeIfAbsent(plane.cull(), side -> hiddenCells(level, sheet, toWorld(rotation, side)));
			// Las coordenadas del mundo hacen que el patron siga de una lamina a la de al lado.
			Direction across = toWorld(rotation, plane.horizontal() || plane.edge() ? Direction.EAST : Direction.UP);
			sides.add(new Side(plane, spriteOf(plane), cells, along(sheet.foot, across) * 16));
		}
		return sides;
	}

	static TextureAtlasSprite spriteOf(LightShape.Plane plane) {
		return LightLook.sprite(switch (plane.side()) {
			case UP -> "light_section_animated";
			case DOWN -> "light_section_down_animated";
			case WEST -> "light_section_left_animated";
			default -> "light_section_right_animated";
		});
	}

	static Direction toWorld(Quaternionf rotation, Direction local) {
		Vector3f world = rotation.transform(new Vector3f(local.getStepX(), local.getStepY(), local.getStepZ()));
		return Direction.getApproximateNearest(world.x, world.y, world.z);
	}

	/** Celdas, empezando por la del emisor, cuya cara de ese lado toca otra luz igual o un bloque que la tapa. */
	private static boolean[] hiddenCells(ClientLevel level, Sheet sheet, Direction side) {
		BlockPos foot = sheet.foot.relative(side);
		BlockState state = sheet.state();
		boolean[] hidden = new boolean[sheet.last - sheet.first + 2];
		for (int i = 0; i < hidden.length; i++)
			hidden[i] = !Block.shouldRenderFace(state, level.getBlockState(foot.relative(sheet.facing, sheet.first + i - 1)), side);
		for (Sheet other : SHEETS) {
			if (other.forming || sheet.forming || other.shape != sheet.shape || other.facing != sheet.facing || !other.foot.equals(foot))
				continue;
			for (int i = 0; i < hidden.length; i++)
				hidden[i] |= other.covers(sheet.first + i - 1);
		}
		return hidden;
	}

	/** Un trozo de una cara del modelo: de s0 a s1 a lo ancho y de z0 a z1 dentro de la celda. */
	private static void surface(PoseStack.Pose pose, VertexConsumer buffer, Quaternionf rotation, Side side, int cell, float s0, float s1, float z0, float z1, @Nullable LightEnds.Fade fade, float alpha) {
		float shade = shade(rotation, side.plane.face());
		boolean flip = flipped(side.plane.face());
		for (int i = 0; i < 4; i++) {
			int corner = flip ? 3 - i : i;
			float z = corner == 0 || corner == 3 ? z0 : z1;
			surfaceVertex(pose, buffer, side.plane, side.sprite, shade, cell, corner < 2 ? s0 : s1, z, LightLook.alpha() * (fade == null ? alpha : alpha * fade.alpha(z)));
		}
	}

	static void surfaceVertex(PoseStack.Pose pose, VertexConsumer buffer, LightShape.Plane plane, TextureAtlasSprite sprite, float light, int cell, float s, float z, float alpha) {
		Direction face = plane.face();
		int shade = Math.round(255 * light);
		float u, v;
		switch (plane.side()) {
			case UP -> {
				u = s;
				v = z;
			}
			case DOWN -> {
				u = s;
				v = 1 - z;
			}
			case WEST -> {
				u = z;
				v = plane.to() - s;
			}
			default -> {
				u = 1 - z;
				v = plane.to() - s;
			}
		}
		vertex(pose, buffer, plane, s, 0, z - cell).setColor(shade, shade, shade, Math.round(255 * alpha)).setUv(sprite.getU(u), sprite.getV(v)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, face.getStepX(), face.getStepY(), face.getStepZ());
	}

	/** Las esquinas (s0,z0) (s0,z1) (s1,z1) (s1,z0) miran hacia arriba o hacia el oeste. */
	static boolean flipped(Direction face) {
		return face == Direction.DOWN || face == Direction.EAST;
	}

	/** Un punto de una cara, separado de ella hacia fuera la distancia indicada. */
	static VertexConsumer vertex(PoseStack.Pose pose, VertexConsumer buffer, LightShape.Plane plane, float s, float offset, float z) {
		float at = plane.at() + offset * plane.side().getAxisDirection().getStep();
		return plane.horizontal() ? buffer.addVertex(pose, s, at, z) : buffer.addVertex(pose, at, s, z);
	}

	/** Cara delantera de la barrera blanda. */
	private static void cap(PoseStack.Pose pose, VertexConsumer buffer, Quaternionf rotation, float z, float alpha) {
		TextureAtlasSprite sprite = LightLook.sprite("lightsectionbasecolor");
		int shade = Math.round(255 * shade(rotation, Direction.NORTH));
		for (int i = 0; i < 4; i++) {
			float x = i < 2 ? 1 : 0, y = i == 0 || i == 3 ? 1 : 0;
			buffer.addVertex(pose, x, y, z).setColor(shade, shade, shade, Math.round(255 * alpha * LightLook.alpha())).setUv(sprite.getU(1 - x), sprite.getV(1 - y)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0, 0, -1);
		}
	}

	static TextureAtlasSprite sprite(String name) {
		return Minecraft.getInstance().getAtlasManager().get(new SpriteId(TextureAtlas.LOCATION_BLOCKS, Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "block/" + name)));
	}

	/** Sombreado por orientacion que el juego aplica a las caras de los bloques. */
	static float shade(Quaternionf rotation, Direction face) {
		return switch (toWorld(rotation, face)) {
			case UP -> 1;
			case DOWN -> 0.5f;
			case NORTH, SOUTH -> 0.8f;
			default -> 0.6f;
		};
	}

	/** Resplandor sobre un trozo de una cara, con una opacidad en z0 y otra en z1. */
	static void glow(PoseStack.Pose pose, VertexConsumer buffer, LightShape.Plane plane, float s0, float s1, float z0, float z1, float alpha0, float alpha1, boolean bothSides) {
		boolean flip = flipped(plane.face());
		for (int turn = 0; turn < (bothSides ? 2 : 1); turn++, flip = !flip) {
			for (int i = 0; i < 4; i++) {
				int corner = flip ? 3 - i : i;
				boolean near = corner == 1 || corner == 2;
				glowing(vertex(pose, buffer, plane, corner < 2 ? s0 : s1, GLOW_OFFSET, near ? z1 : z0), pose, near ? alpha1 : alpha0);
			}
		}
	}

	/** Borde brillante del frente, visible por los dos lados. */
	private static void tip(PoseStack.Pose pose, VertexConsumer buffer, LightShape shape, float front) {
		boolean box = shape == LightShape.SOFT_BARRIER;
		float z = 1 - front - (box ? GLOW_OFFSET : 0), bottom = box ? 0 : 8 / 16f, top = box ? 1 : 9 / 16f;
		for (int i = 0; i < 8; i++) {
			int corner = i < 4 ? i : 7 - i;
			glowing(buffer.addVertex(pose, corner == 1 || corner == 2 ? 1 : 0, corner < 2 ? top : bottom, z), pose, shape.tipAlpha);
		}
	}

	static void glowing(VertexConsumer vertex, PoseStack.Pose pose, float alpha) {
		vertex.setColor(GLOW_RED, GLOW_GREEN, GLOW_BLUE, Math.round(255 * alpha)).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
	}

	/** Tramo recto de bloques contiguos. foot es el punto de la recta en el que along vale 0. */
	private record Run(LightShape shape, Direction facing, BlockPos foot, int first, int last) {
	}

	private static final class Sheet {
		final LightShape shape;
		final Direction facing;
		final BlockPos foot;
		final boolean forming;
		int first, last;
		/** Donde estaba el frente al empezar; si se desintegra, hasta donde hay luz. */
		double from;
		double start;
		double finished = -1;
		/** Si esta a punto de caer, como parpadea. */
		@Nullable
		LightSparks.Unrest unrest;
		/** Vuelve a los chunks sin destello, porque no acaba de formarse. */
		boolean quiet;
		/** Luz que queda por detras de la primera celda, dentro del emisor. */
		double behind;
		/** Caras calculadas en sidesTick, cuando habia sidesCount laminas: mirar a los vecinos en cada fotograma es caro. */
		List<Side> sides;
		long sidesTick;
		int sidesCount;
		/** Por cada celda, cuanto se desvanece, o null si tiene toda la fuerza. */
		LightEnds.Fade[] fades;

		Sheet(Run run, boolean forming, double from, double start) {
			this.shape = run.shape;
			this.facing = run.facing;
			this.foot = run.foot;
			this.first = run.first;
			this.last = run.last;
			this.forming = forming;
			this.from = from;
			this.start = start;
		}

		boolean onLine(Run run) {
			return shape == run.shape && facing == run.facing && foot.equals(run.foot);
		}

		boolean sameLine(Sheet other) {
			return shape == other.shape && facing == other.facing && foot.equals(other.foot);
		}

		BlockState state() {
			return shape.light().defaultBlockState().setValue(DirectionalBlock.FACING, facing);
		}

		/** Las dos se forman, o se desintegran, hacia el mismo lado y casi a la vez. */
		boolean startsWith(Sheet other) {
			return forming == other.forming && shape == other.shape && facing == other.facing && finished < 0 && other.finished < 0 && Math.abs(start - other.start) <= JOIN_TICKS;
		}

		BlockPos cell(int along) {
			return foot.relative(facing, along);
		}

		LightEnds.Fade[] findFades() {
			LightEnds.Fade[] fades = new LightEnds.Fade[last - first + 1];
			for (int i = 0; i < fades.length; i++)
				fades[i] = LightEnds.fadeAt(cell(first + i));
			return fades;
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
		boolean[] cellsToDraw() {
			boolean[] draw = new boolean[last - first + 1];
			for (int i = 0; i < draw.length; i++) {
				if (unrest != null) {
					MeshSwap loose = LOOSE.get(cell(first + i).asLong());
					draw[i] = loose != null && loose.isDone();
					continue;
				}
				MeshSwap redrawn = finished < 0 ? null : REDRAWN.get(cell(first + i).asLong());
				draw[i] = redrawn == null || !redrawn.isDone();
			}
			return draw;
		}
	}
}
