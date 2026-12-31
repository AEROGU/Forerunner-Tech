package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.LongPredicate;
import java.util.stream.IntStream;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import it.unimi.dsi.fastutil.floats.Float2FloatFunction;
import it.unimi.dsi.fastutil.floats.FloatPredicate;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.SectionPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeEmitterBlock;
import net.mcreator.fbab.dome.DomeEmitterBlockEntity;
import net.mcreator.fbab.dome.DomeEmitterMenu;
import net.mcreator.fbab.dome.DomeReach;

/**
 * Dibuja los domos: la cupula ya cerrada, dentro de las mallas de los chunks (DomeFieldModel), y
 * las animaciones, fotograma a fotograma, igual que LightSheets con los puentes y las barreras.
 *
 * El cliente sabe que domos hay mirando los emisores cargados; no necesita paquetes propios.
 */
@Environment(EnvType.CLIENT)
public final class DomeRenderer {
	static final int SHADE = 225;
	/** Lo que la cupula deja pasar: con esto, un brillo dibujado encima se ve igual que debajo de ella. */
	private static final float OVER_DOME = 0.62f;
	private static final float FLASH_ALPHA = 0.3f;
	/** Brillo del destello que evapora el agua, y capas que lo forman. */
	private static final float BURST_ALPHA = 0.7f;
	private static final int BURST_LAYERS = 4;
	/** Lo que dura y lo que tapa el destello a quien le pasa por encima. */
	private static final int DAZZLE_TICKS = 11;
	private static final float DAZZLE = 1.3f;
	private static final float EYE_BOX = 0.3f;
	/** Niebla de la distancia de renderizado en este fotograma. */
	private static float fogStart, fogEnd;
	private static final double HANDOVER_TICKS = 20;
	private static final int LIT_TICKS = 10;
	/** Posiciones que revisa cada domo por tick, y cada cuanto se puede volver a calcular hasta donde llega. */
	private static final int CHECKS_PER_TICK = 300, RECOMPUTE_TICKS = 10;
	/** La onda: brillo, media longitud en bloques y hasta donde baja, en radianes desde la cima. */
	private static final float WAVE_ALPHA = 0.42f, WAVE_LENGTH = 1.8f, WAVE_REACH = 1.9f;

	/** Lo leen los hilos que construyen los chunks. */
	private static final List<View> VIEWS = new CopyOnWriteArrayList<>();
	private static final List<Ghost> GHOSTS = new ArrayList<>();
	private static final Set<DomeEmitterBlockEntity> EMITTERS = new HashSet<>();
	/** Emisores que han llegado con su chunk: si su domo ya estaba encendido, no se anima. */
	private static final Set<DomeEmitterBlockEntity> LOADED_WITH_CHUNK = new HashSet<>();
	private static long ticks;
	/** Si en este fotograma los ojos estan dentro del agua. */
	private static boolean eyeWet;
	/** Si ha cambiado algun domo en este tick. */
	private static boolean changed;

	/** Trozos de un anillo con campo, y cuando se miro. */
	private record Lit(long time, List<DomeMesh.Patch> patches, List<DomeWater.Side> sides) {
	}

	/** Un domo encendido. */
	private static final class View {
		final Dome dome;
		/** Momento en que empezo a cerrarse, o -1 si ya estaba cerrado al cargarlo. */
		final double start;
		final DomeBeam beam;
		final DomeArcs.End end;
		volatile DomeMesh mesh;
		volatile DomeReach reach;
		/** La parte debilitada, que no dibujan los bloques. */
		volatile DomeFade fade = DomeFade.NONE;
		DomeContact contact = DomeContact.NONE;
		/** Ha cambiado el terreno y falta rehacer su brillo: va en el tick siguiente, para repartir el trabajo. */
		boolean contactPending;
		volatile DomeCrossings crossings = DomeCrossings.NONE;
		/** Ha entrado o salido agua junto a la cupula y falta rehacer lo que depende de ella. */
		boolean waterChanged;
		/** Cerrado: lo dibujan los bloques. */
		volatile boolean shown;
		volatile double finished = -1;
		/** Cuando se construyo la malla de cada posicion, para relevar a la animacion. */
		final Map<Long, MeshSwap> redrawn = new ConcurrentHashMap<>();
		List<DomeMesh.Patch> visible = List.of();
		final Split split = new Split();
		/** A punto de caer: la cupula deja las mallas de los chunks para poder parpadear. */
		volatile boolean loose;
		@Nullable
		LightSparks.Unrest unrest;
		/** Cuando dejo de dibujarla la malla de cada posicion. */
		final Map<Long, MeshSwap> released = new ConcurrentHashMap<>();
		/** Vuelve a los chunks sin destello, porque no acaba de cerrarse. */
		boolean quiet;
		final Map<Integer, Lit> lit = new HashMap<>();

		View(Dome dome, double start) {
			this.dome = dome;
			this.start = start;
			beam = new DomeBeam(dome.radius(), DomeBeam.RIM_ANGLE);
			end = new DomeArcs.End(dome, start, ticks);
		}

		/** Hasta donde ha bajado el campo, como angulo desde la cima. */
		double angle(double now) {
			return shown ? Math.PI : Dome.frontAngle(now - start, dome.radius());
		}

		/** El haz: sube recto hasta la cima y ahi se abre a la vez que nace el campo. */
		DomeBeam beam(double now) {
			double angle = angle(now);
			return angle < DomeBeam.RIM_ANGLE ? new DomeBeam(dome.radius(), angle) : beam;
		}

		/** Parte del haz que ya ha subido. */
		float beamGrowth(double now) {
			return shown ? 1 : (float) Math.min(1, (now - start) / Dome.beamTicks(dome.radius()));
		}

		/** Brillo de la punta del haz: se apaga cuando el campo sigue bajando sin el. */
		float beamFront(double now) {
			return shown ? 0 : (float) Math.clamp(1 - (angle(now) - DomeBeam.RIM_ANGLE) * dome.radius() / LightSheets.GLOW_LENGTH, 0, 1);
		}
	}

	/** Una superficie que se desintegra, con su haz si es un domo entero. */
	private record Ghost(DomeMesh mesh, List<DomeMesh.Patch> patches, double start, @Nullable DomeBeam beam, float beamGrowth, List<DomeWater.Side> sides) {
	}

	private DomeRenderer() {
	}

	public static void register() {
		registerScreen();
		DomeHeat.register();
		ModelLoadingPlugin.register(plugin -> plugin.modifyBlockModelAfterBake().register((model, context) -> context.state().is(DomeContent.FIELD) ? new DomeFieldModel(model) : model));
		ClientBlockEntityEvents.BLOCK_ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof DomeEmitterBlockEntity emitter)
				EMITTERS.add(emitter);
		});
		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
			for (BlockEntity entity : chunk.getBlockEntities().values()) {
				if (entity instanceof DomeEmitterBlockEntity emitter) {
					EMITTERS.add(emitter);
					LOADED_WITH_CHUNK.add(emitter);
				}
			}
		});
		ClientTickEvents.END_LEVEL_TICK.register(DomeRenderer::tick);
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> {
			VIEWS.clear();
			GHOSTS.clear();
			DomeArcs.clear();
			TunnelRenderer.clear();
			EMITTERS.removeIf(emitter -> emitter.getLevel() != level);
			LOADED_WITH_CHUNK.clear();
		});
		LevelRenderEvents.COLLECT_SUBMITS.register(DomeRenderer::render);
		// El campo choca por bloques, pero su contorno no debe verse sobre la superficie lisa.
		LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outline) -> {
			ClientLevel level = Minecraft.getInstance().level;
			return level == null || !DomeContent.isField(level.getBlockState(outline.pos()));
		});
	}

	private static void registerScreen() {
		MenuScreens.ScreenConstructor<DomeEmitterMenu, DomeEmitterScreen> screen = DomeEmitterScreen::new;
		Registry.register(BuiltInClientRegistries.MENU_SCREEN, BuiltInRegistries.MENU.getKey(DomeContent.EMITTER_MENU), screen);
	}

	private static void tick(ClientLevel level) {
		ticks++;
		TunnelRenderer.tick();
		GHOSTS.removeIf(ghost -> ticks - ghost.start >= LightSheets.DISSOLVE_TICKS);
		Map<BlockPos, View> known = new HashMap<>();
		for (View view : VIEWS)
			known.put(view.dome.center(), view);
		for (Iterator<DomeEmitterBlockEntity> it = EMITTERS.iterator(); it.hasNext();) {
			DomeEmitterBlockEntity emitter = it.next();
			BlockPos center = emitter.getBlockPos();
			View view = known.get(center);
			if (emitter.isRemoved() || emitter.getLevel() != level) {
				it.remove();
				if (view != null && level.getBlockEntity(center) instanceof DomeEmitterBlockEntity)
					continue;
				if (view != null)
					turnOff(level, view, level.hasChunk(SectionPos.blockToSectionCoord(center.getX()), SectionPos.blockToSectionCoord(center.getZ())));
				if (!(level.getBlockEntity(center) instanceof DomeEmitterBlockEntity))
					TunnelRenderer.remove(center, level.hasChunk(SectionPos.blockToSectionCoord(center.getX()), SectionPos.blockToSectionCoord(center.getZ())));
				continue;
			}
			boolean on = emitter.getBlockState().getValue(DomeEmitterBlock.POWERED);
			if (!on)
				TunnelRenderer.remove(center, true);
			// En un tunel no hay cupula: solo se cierran sus lados.
			boolean tunnel = on && TunnelRenderer.update(level, emitter, LOADED_WITH_CHUNK.contains(emitter));
			if (view != null && (!on || tunnel || view.dome.radius() != emitter.radius())) {
				turnOff(level, view, true);
				view = null;
			}
			if (view == null && on && !tunnel)
				turnOn(level, new Dome(center.immutable(), emitter.radius()), LOADED_WITH_CHUNK.contains(emitter));
		}
		LOADED_WITH_CHUNK.clear();
		TunnelRenderer.finishTick(level);
		if (changed)
			DomeArcs.update(VIEWS.stream().map(view -> view.end).toList(), ticks);
		changed = false;
		DomeArcs.tick(ticks);
		for (View view : VIEWS) {
			if (!view.shown && ticks - view.start >= Dome.formTicks(view.dome.radius())) {
				finish(level, view);
			} else if (view.finished >= 0 && ticks - view.finished > HANDOVER_TICKS) {
				view.visible = List.of();
				view.redrawn.clear();
				view.finished = -1;
			}
			if (view.contactPending)
				updateContact(level, view);
			else if (view.shown && view.finished < 0 && view.reach.age(level) >= RECOMPUTE_TICKS && (view.waterChanged || view.reach.isStale(level, view.dome, ticks * CHECKS_PER_TICK, CHECKS_PER_TICK)))
				updateReach(level, view, true);
			if (view.shown && view.crossings.isStale(level, view.dome, view.reach, ticks * CHECKS_PER_TICK, CHECKS_PER_TICK)) {
				DomeCrossings before = view.crossings;
				view.crossings = DomeCrossings.of(level, view.mesh, view.reach, view.fade.cells);
				if (!before.leavesSame(view.crossings))
					redraw(level, view.dome);
			}
			updateUnrest(level, view);
		}
	}

	private static void updateUnrest(ClientLevel level, View view) {
		view.unrest = LightSparks.unsteady().get(view.dome.center());
		boolean loose = view.shown && view.unrest != null;
		if (loose && !view.loose) {
			view.visible = visible(level, view);
			view.released.clear();
			if (view.finished >= 0) {
				// Aun no habia vuelto del todo a los chunks.
				for (DomeMesh.Patch patch : view.visible) {
					if (!view.redrawn.containsKey(patch.cell()))
						view.released.put(patch.cell(), MeshSwap.DONE);
				}
			}
			view.finished = -1;
			view.redrawn.clear();
			view.loose = true;
			redraw(level, view.dome);
		} else if (!loose && view.loose) {
			view.visible = visible(level, view);
			view.quiet = true;
			view.finished = ticks;
			view.loose = false;
			redraw(level, view.dome);
		} else if (loose && ticks % RECOMPUTE_TICKS == 0) {
			view.visible = visible(level, view);
		}
	}

	/** Un domo que ya estaba encendido al cargar el chunk aparece cerrado. */
	private static void turnOn(ClientLevel level, Dome dome, boolean alreadyOn) {
		View view = new View(dome, alreadyOn ? -1 : ticks);
		VIEWS.add(view);
		changed = true;
		view.mesh = mesh(view);
		updateReach(level, view, false);
		// Al final: los hilos que construyen los chunks lo dibujan en cuanto esta cerrado, y necesitan todo lo anterior.
		view.shown = alreadyOn;
		if (alreadyOn) {
			reclipNeighbors(level, view, false);
			redraw(level, dome);
		} else {
			view.visible = visible(level, view);
		}
	}

	private static void finish(ClientLevel level, View view) {
		view.shown = true;
		view.finished = ticks;
		// Los trozos de otros domos que quedan dentro de este se desintegran ahora.
		reclipNeighbors(level, view, true);
		redraw(level, view.dome);
	}

	/**
	 * Los bloques del campo pueden desaparecer entre dos ticks, a la vez que se apaga su emisor. Si la animacion
	 * esperara al tick siguiente, mientras tanto se verian los huecos.
	 */
	private static void turnOffStale(ClientLevel level) {
		for (int i = VIEWS.size() - 1; i >= 0; i--) {
			View view = VIEWS.get(i);
			BlockPos center = view.dome.center();
			if (!level.hasChunk(SectionPos.blockToSectionCoord(center.getX()), SectionPos.blockToSectionCoord(center.getZ())))
				continue;
			if (!(level.getBlockEntity(center) instanceof DomeEmitterBlockEntity emitter) || !emitter.getBlockState().getValue(DomeEmitterBlock.POWERED) || emitter.radius() != view.dome.radius())
				turnOff(level, view, true);
		}
	}

	private static void turnOff(ClientLevel level, View view, boolean animate) {
		VIEWS.remove(view);
		changed = true;
		if (!animate) {
			DomeArcs.forget(view.dome);
			return;
		}
		double height = view.dome.radius() * Math.cos(view.angle(ticks));
		List<DomeMesh.Patch> patches = new ArrayList<>();
		for (DomeMesh.Patch patch : lit(level, view.mesh, view.reach, view.mesh.patches, view.reach::holds)) {
			if (patch.middle().y >= height)
				patches.add(patch);
		}
		GHOSTS.add(new Ghost(view.mesh, patches, ticks, view.beam(ticks), view.beamGrowth(ticks), sides(level, view.dome, patches)));
		if (view.shown)
			redraw(level, patches);
		reclipNeighbors(level, view, false);
	}

	/** Un domo se recorta con los que ya estaban cerrados o empezaron antes; los demas lo recortan a el al cerrarse. */
	private static DomeMesh mesh(View view) {
		return new DomeMesh(view.dome, others(view));
	}

	private static List<Dome> others(View view) {
		List<Dome> others = new ArrayList<>();
		for (View other : VIEWS) {
			if (other != view && (other.shown || other.start <= view.start))
				others.add(other.dome);
		}
		return others;
	}

	private static void reclipNeighbors(ClientLevel level, View changed, boolean dissolve) {
		for (View view : VIEWS) {
			if (view == changed || !view.dome.overlaps(changed.dome))
				continue;
			DomeMesh old = view.mesh;
			DomeReach before = view.reach;
			view.mesh = mesh(view);
			updateReach(level, view, false);
			if (!view.shown || view.loose || view.finished >= 0)
				view.visible = visible(level, view);
			if (!view.shown)
				continue;
			redraw(level, view.dome);
			if (!dissolve)
				continue;
			List<DomeMesh.Patch> inside = new ArrayList<>();
			BlockPos center = view.dome.center(), other = changed.dome.center();
			int radius = changed.dome.radius();
			for (DomeMesh.Patch patch : old.patches) {
				Vector3f middle = patch.middle();
				if (middle.distanceSquared(other.getX() - center.getX(), other.getY() - center.getY(), other.getZ() - center.getZ()) < radius * radius)
					inside.add(patch);
			}
			List<DomeMesh.Patch> gone = lit(level, old, before, inside, before::holds);
			GHOSTS.add(new Ghost(old, gone, ticks, null, 0, sides(level, view.dome, gone)));
		}
	}

	/** Calcula hasta donde llega el campo: sus bloques pueden no haber llegado o no estar ya. */
	private static void updateReach(ClientLevel level, View view, boolean redraw) {
		LongSet before = view.fade.cells;
		DomeCrossings crossed = view.crossings;
		view.waterChanged = false;
		view.reach = new DomeReach(level, others(view), view.dome);
		view.fade = DomeFade.of(level, view.mesh, view.reach);
		if (redraw)
			view.contactPending = true;
		else
			updateContact(level, view);
		view.crossings = DomeCrossings.of(level, view.mesh, view.reach, view.fade.cells);
		view.lit.clear();
		if (redraw && !(before.equals(view.fade.cells) && crossed.leavesSame(view.crossings)))
			redraw(level, view.dome);
	}

	private static void updateContact(ClientLevel level, View view) {
		view.contact = DomeContact.of(level, view.mesh, view.reach, view.fade);
		view.contactPending = false;
	}

	/** Los trozos con campo que no estan debilitados. */
	private static List<DomeMesh.Patch> visible(ClientLevel level, View view) {
		List<DomeMesh.Patch> visible = lit(level, view.mesh, view.reach, view.mesh.patches, view.reach::holds);
		visible.removeIf(patch -> view.fade.cells.contains(patch.cell()));
		return visible;
	}

	/** Si en esa posicion hay campo o podria haberlo. En las demas, el trozo de cupula lo dibuja un vecino. */
	private static boolean takesField(BlockState state) {
		return state.is(DomeContent.FIELD) || DomeReach.canHold(state);
	}

	/** El trozo de una posicion solida, sin lo que asomaria por debajo de ella en un tunel. */
	@Nullable
	private static DomeMesh.Patch aboveGround(DomeMesh mesh, DomeReach reach, DomeMesh.Patch patch) {
		if (reach.holds(patch.cell()))
			return patch;
		// Si debajo sigue habiendo campo, tampoco se corta: el bloque no es el suelo, sino algo suelto.
		DomeMesh.Vertex lowest = patch.shape().get(0);
		for (DomeMesh.Vertex p : patch.shape())
			lowest = p.y() < lowest.y() ? p : lowest;
		if (reach.holds(BlockPos.asLong(mesh.dome.center().getX() + Math.round(lowest.x()), mesh.dome.center().getY() + Math.round(lowest.y()), mesh.dome.center().getZ() + Math.round(lowest.z()))))
			return patch;
		float bottom = BlockPos.getY(patch.cell()) - mesh.dome.center().getY() - 0.5f;
		List<DomeMesh.Vertex> shape = DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, -1, 0, -bottom));
		return shape.size() < 3 ? null : new DomeMesh.Patch(patch.corners(), shape, patch.middle(), patch.column(), patch.row(), patch.cell());
	}

	/** Si los trozos de esa posicion se ven enteros: tiene campo, y tambien las que la rodean y no ocupa el terreno. */
	static boolean isWhole(DomeReach reach, long cell) {
		if (reach.isSolid(cell))
			return false;
		for (int side = 0; side < 27; side++) {
			long near = BlockPos.offset(cell, side % 3 - 1, side / 3 % 3 - 1, side / 9 - 1);
			if (reach.energy().get(near) < DomeReach.FLOOR && reach.isShell(near) && !reach.isSolid(near))
				return false;
		}
		return true;
	}

	/**
	 * Lo que se ve de una parte de la cupula: se corta por los bloques, para que acabe justo donde acaba el campo.
	 *
	 * @param whole si se ve entera, segun isWhole
	 * @param soft  si pasa del campo al sitio libre que tenga al lado, porque el borde lo pone DomeFade
	 */
	static List<List<DomeMesh.Vertex>> shown(DomeMesh mesh, DomeReach reach, List<DomeMesh.Vertex> shape, boolean whole, boolean soft) {
		if (whole)
			return List.of(shape);
		int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
		for (DomeMesh.Vertex p : shape) {
			int x = Math.round(p.x()), y = Math.round(p.y()), z = Math.round(p.z());
			x0 = Math.min(x0, x);
			y0 = Math.min(y0, y);
			z0 = Math.min(z0, z);
			x1 = Math.max(x1, x);
			y1 = Math.max(y1, y);
			z1 = Math.max(z1, z);
		}
		// Lo normal es que se vea entero, y entonces no hace falta cortarlo.
		boolean clear = true;
		for (int x = x0; clear && x <= x1; x++) {
			for (int y = y0; clear && y <= y1; y++) {
				for (int z = z0; clear && z <= z1; z++) {
					long cell = BlockPos.asLong(mesh.dome.center().getX() + x, mesh.dome.center().getY() + y, mesh.dome.center().getZ() + z);
					clear = reach.isShell(cell) && (soft || reach.isSolid(cell) || reach.energy().get(cell) >= DomeReach.FLOOR);
				}
			}
		}
		if (clear)
			return List.of(shape);
		List<List<DomeMesh.Vertex>> shown = new ArrayList<>();
		whole = true;
		for (int x = x0; x <= x1; x++) {
			for (int y = y0; y <= y1; y++) {
				for (int z = z0; z <= z1; z++) {
					List<DomeMesh.Vertex> part = shape;
					if (x0 < x1)
						part = DomeMesh.clip(DomeMesh.clip(part, new DomeMesh.Cut(1, 0, 0, x + 0.5f)), new DomeMesh.Cut(-1, 0, 0, 0.5f - x));
					if (y0 < y1)
						part = DomeMesh.clip(DomeMesh.clip(part, new DomeMesh.Cut(0, 1, 0, y + 0.5f)), new DomeMesh.Cut(0, -1, 0, 0.5f - y));
					if (z0 < z1)
						part = DomeMesh.clip(DomeMesh.clip(part, new DomeMesh.Cut(0, 0, 1, z + 0.5f)), new DomeMesh.Cut(0, 0, -1, 0.5f - z));
					if (part.size() < 3)
						continue;
					if (isShown(mesh.dome.center(), reach, part, x, y, z, soft)) {
						shown.add(part);
					} else {
						whole = false;
					}
				}
			}
		}
		return whole ? List.of(shape) : shown;
	}

	/** Si se ve la parte de la cupula que cae en ese bloque: manda la posicion del borde mas cercana, sin contar el terreno que tenga encima. */
	private static boolean isShown(BlockPos center, DomeReach reach, List<DomeMesh.Vertex> part, int x, int y, int z, boolean soft) {
		long nearest = BlockPos.asLong(center.getX() + x, center.getY() + y, center.getZ() + z);
		if (!reach.isShell(nearest)) {
			Vector3f middle = new Vector3f();
			for (DomeMesh.Vertex p : part)
				middle.add(p.x() / part.size(), p.y() / part.size(), p.z() / part.size());
			float distance = Float.MAX_VALUE;
			for (int side = 0; side < 27; side++) {
				int cx = x + side % 3 - 1, cy = y + side / 3 % 3 - 1, cz = z + side / 9 - 1;
				long cell = BlockPos.asLong(center.getX() + cx, center.getY() + cy, center.getZ() + cz);
				float next = middle.distanceSquared(cx, cy, cz);
				if (next < distance && reach.isShell(cell) && (cy <= y || !reach.isSolid(cell))) {
					distance = next;
					nearest = cell;
				}
			}
		}
		return (soft ? reach.isShell(nearest) : reach.isSolid(nearest)) || reach.energy().get(nearest) >= DomeReach.FLOOR;
	}

	/** Los trozos con campo, segun lo diga field. */
	private static List<DomeMesh.Patch> lit(ClientLevel level, DomeMesh mesh, DomeReach reach, List<DomeMesh.Patch> patches, LongPredicate field) {
		List<DomeMesh.Patch> lit = new ArrayList<>();
		for (DomeMesh.Patch patch : patches) {
			if (!isLit(level, patch.cell(), field))
				continue;
			DomeMesh.Patch above = takesField(level.getBlockState(BlockPos.of(patch.cell()))) ? patch : aboveGround(mesh, reach, patch);
			if (above != null)
				lit.add(above);
		}
		return lit;
	}

	private static boolean isLit(ClientLevel level, long cell, LongPredicate field) {
		if (field.test(cell))
			return true;
		if (takesField(level.getBlockState(BlockPos.of(cell))))
			return false;
		int x = BlockPos.getX(cell), y = BlockPos.getY(cell), z = BlockPos.getZ(cell);
		for (int side = 0; side < 27; side++) {
			if (field.test(BlockPos.asLong(x + side % 3 - 1, y + side / 3 % 3 - 1, z + side / 9 - 1)))
				return true;
		}
		return false;
	}

	/** Trozos de un anillo que se ven ahora, para que la onda no pase por los tuneles. */
	private static Lit litRing(ClientLevel level, View view, DomeMesh mesh, int ring) {
		Lit lit = view.lit.get(ring);
		if (lit == null || ticks - lit.time >= LIT_TICKS) {
			BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
			List<DomeMesh.Patch> patches = lit(level, mesh, view.reach, mesh.rings.get(ring), cell -> !view.fade.cells.contains(cell) && level.getBlockState(pos.set(cell)).is(DomeContent.FIELD));
			lit = new Lit(ticks, patches, sides(level, view.dome, patches));
			view.lit.put(ring, lit);
		}
		return lit;
	}

	/** Trozos de una cupula que rodean a un punto. */
	record Area(View view, List<DomeMesh.Patch> patches, List<DomeWater.Side> sides) {
	}

	/** Lo que toca cada uno de esos trozos. */
	private static List<DomeWater.Side> sides(ClientLevel level, Dome dome, List<DomeMesh.Patch> patches) {
		DomeCrossings.Water water = new DomeCrossings.Water(level, dome);
		return patches.stream().map(patch -> water.sideOf(patch.cell(), patch.middle())).toList();
	}

	/** Altura del agua que cubre un emisor, desde el centro de su bloque: negativo infinito si no la hay, e infinito si pasa del limite. */
	static float waterOver(ClientLevel level, BlockPos emitter, double limit) {
		BlockPos.MutableBlockPos pos = emitter.mutable().move(0, 1, 0);
		FluidState fluid = level.getFluidState(pos);
		if (fluid.isEmpty())
			fluid = level.getFluidState(pos.move(0, -1, 0));
		float surface = Float.NEGATIVE_INFINITY;
		while (!fluid.isEmpty()) {
			surface = pos.getY() - emitter.getY() - 0.5f + fluid.getOwnHeight();
			if (surface > limit)
				return Float.POSITIVE_INFINITY;
			fluid = level.getFluidState(pos.move(0, 1, 0));
		}
		return surface;
	}

	/** Los trozos que se mueven aparte de los chunks, repartidos segun se vean o no a traves del agua. */
	private static final class Split {
		private List<DomeMesh.Patch> patches;
		private List<Part> parts;
		private DomeCrossings crossings;

		/** Un trozo, o lo que queda de el a un lado de la superficie del agua. */
		record Part(DomeMesh.Patch patch, List<DomeMesh.Vertex> shape, DomeWater.Side side) {
		}

		/** @param water los cruces con el agua: se rehacen cuando esta cambia, y entonces tambien esto. En los domos grandes cuesta. */
		List<Part> parts(Dome dome, List<DomeMesh.Patch> current, DomeCrossings water) {
			if (crossings == water && patches != current && isSame(patches, current))
				patches = current;
			if (patches != current || crossings != water) {
				patches = current;
				crossings = water;
				ClientLevel level = Minecraft.getInstance().level;
				List<DomeWater.Side> sides = sides(level, dome, current);
				BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
				parts = new ArrayList<>(current.size());
				for (int i = 0; i < current.size(); i++) {
					DomeMesh.Patch patch = current.get(i);
					float surface = sides.get(i) == DomeWater.Side.HELD ? Float.NaN : DomeCrossings.surfaceAt(level, pos.set(patch.cell())) - dome.center().getY() - 0.5f;
					if (Float.isNaN(surface) || !DomeCrossings.crosses(patch.shape(), surface)) {
						parts.add(new Part(patch, patch.shape(), sides.get(i)));
					} else {
						parts.add(new Part(patch, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, -1, 0, -surface)), DomeWater.Side.AIR));
						parts.add(new Part(patch, DomeMesh.clip(patch.shape(), new DomeMesh.Cut(0, 1, 0, surface)), DomeWater.Side.WATER));
					}
				}
			}
			return parts;
		}

		/** Mientras parpadea se vuelven a buscar cada poco, y casi siempre son los mismos. */
		private static boolean isSame(@Nullable List<DomeMesh.Patch> before, List<DomeMesh.Patch> now) {
			if (before == null || before.size() != now.size())
				return false;
			for (int i = 0; i < now.size(); i++) {
				DomeMesh.Patch a = before.get(i), b = now.get(i);
				if (a != b && (a.cell() != b.cell() || !a.shape().equals(b.shape())))
					return false;
			}
			return true;
		}

		/** Los trozos enteros que van antes que el agua, o los demas. */
		static List<DomeMesh.Patch> whole(List<DomeMesh.Patch> patches, List<DomeWater.Side> sides, boolean behind, boolean outside) {
			return IntStream.range(0, patches.size()).filter(i -> sides.get(i).isBehindWater(outside, eyeWet) == behind).mapToObj(patches::get).toList();
		}
	}

	/** Si los ojos estan dentro del agua: entonces es lo de fuera lo que se ve a traves de su superficie. */
	static boolean isEyeWet() {
		return eyeWet;
	}

	/** Las cupulas que pasan por ese punto, y sus trozos con campo hasta esa distancia. */
	static List<Area> around(ClientLevel level, Vec3 point, float range) {
		List<Area> areas = new ArrayList<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (View view : VIEWS) {
			Vector3f hit = point.subtract(Vec3.atCenterOf(view.dome.center())).toVector3f();
			if (Math.abs(hit.length() - view.dome.radius()) > range)
				continue;
			List<DomeMesh.Patch> near = new ArrayList<>();
			for (DomeMesh.Patch patch : view.mesh.patches) {
				if (patch.middle().distanceSquared(hit) < (range + 1) * (range + 1))
					near.add(patch);
			}
			near = lit(level, view.mesh, view.reach, near, cell -> level.getBlockState(pos.set(cell)).is(DomeContent.FIELD));
			if (!near.isEmpty())
				areas.add(new Area(view, near, sides(level, view.dome, near)));
		}
		return areas;
	}

	/** Un punto al azar de una cupula, cerca de otro si se da alguno, o null si ha caido donde no hay campo. */
	@Nullable
	static Vec3 pointOn(ClientLevel level, BlockPos center, RandomSource random, @Nullable Vec3 near) {
		for (View view : VIEWS) {
			if (!view.dome.center().equals(center) || view.mesh.patches.isEmpty())
				continue;
			Vec3 middle = Vec3.atCenterOf(center), point;
			if (near != null) {
				point = near.subtract(middle).add(random.nextGaussian() * 2, random.nextGaussian() * 2, random.nextGaussian() * 2);
				if (Math.abs(point.length() - view.dome.radius()) > 6)
					return null;
			} else {
				point = new Vec3(view.mesh.patches.get(random.nextInt(view.mesh.patches.size())).middle());
			}
			point = middle.add(point.normalize().scale(view.dome.radius()));
			return DomeContent.isField(level.getBlockState(BlockPos.containing(point))) ? point : null;
		}
		return null;
	}

	/** Brillo de un trozo de cupula, segun la distancia al punto dado. touches dice si brilla algo cerca de una distancia. */
	static void submitArea(LevelSubmitContext context, Area area, Vec3 point, Vec3 camera, Float2FloatFunction alpha, FloatPredicate touches) {
		if (!VIEWS.contains(area.view))
			return;
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Dome dome = area.view.dome;
		Vector3f eye = moveTo(pose, dome, camera), hit = point.subtract(Vec3.atCenterOf(dome.center())).toVector3f();
		int pieces = point.distanceToSqr(camera) < 24 * 24 ? 4 : 2;
		submitGlow(context, pose, eye, dome.radius(), isVeiled(dome, camera), (p, buffer, side, strength) -> {
			Quad[] draw = new Quad[2];
			for (int i = 0; i < 2; i++) {
				boolean inside = i == 1;
				draw[i] = (a, b, c, d) -> {
					float la = strength * lightAt(a, hit, alpha), lb = strength * lightAt(b, hit, alpha), lc = strength * lightAt(c, hit, alpha), ld = strength * lightAt(d, hit, alpha);
					if (la + lb + lc + ld > 0)
						glow(p, buffer, inside, la, lb, lc, ld, a, b, c, d);
				};
			}
			for (int n = 0; n < area.patches.size(); n++) {
				DomeMesh.Patch patch = area.patches.get(n);
				boolean inside = seenFromInside(patch, eye);
				if (!side.test(inside, area.sides.get(n)) || !touches.test(patch.middle().distance(hit)))
					continue;
				if (patch.shape().size() != 4 || patch.shape().get(0) != patch.corners()[0]) {
					quads(patch.shape(), inside, draw[inside ? 1 : 0]);
					continue;
				}
				for (int i = 0; i < pieces; i++) {
					for (int j = 0; j < pieces; j++) {
						float u0 = i / (float) pieces, u1 = (i + 1f) / pieces, v0 = j / (float) pieces, v1 = (j + 1f) / pieces;
						quads(List.of(point(patch, u0, v0), point(patch, u0, v1), point(patch, u1, v1), point(patch, u1, v0)), inside, draw[inside ? 1 : 0]);
					}
				}
			}
		});
		pose.popPose();
	}

	private static float lightAt(DomeMesh.Vertex p, Vector3f hit, Float2FloatFunction alpha) {
		return alpha.get(hit.distance(p.x(), p.y(), p.z()));
	}

	/** Vuelve a dibujar solo las secciones donde estan esos trozos, sin esperar a que el servidor quite sus bloques. */
	private static void redraw(ClientLevel level, List<DomeMesh.Patch> patches) {
		Set<SectionPos> sections = new HashSet<>();
		for (DomeMesh.Patch patch : patches)
			sections.add(SectionPos.of(BlockPos.of(patch.cell())));
		for (SectionPos section : sections)
			level.setSectionRangeDirty(section.x(), section.y(), section.z(), section.x(), section.y(), section.z());
	}

	private static void redraw(ClientLevel level, Dome dome) {
		BlockPos center = dome.center();
		int reach = dome.radius() + 2;
		level.setSectionRangeDirty(SectionPos.blockToSectionCoord(center.getX() - reach), SectionPos.blockToSectionCoord(center.getY() - reach), SectionPos.blockToSectionCoord(center.getZ() - reach), SectionPos.blockToSectionCoord(center.getX() + reach),
				SectionPos.blockToSectionCoord(center.getY() + reach), SectionPos.blockToSectionCoord(center.getZ() + reach));
	}

	static void onWaterChanged(BlockPos pos) {
		for (View view : VIEWS)
			view.waterChanged |= Math.abs(Math.sqrt(view.dome.center().distSqr(pos)) - view.dome.radius()) < 3;
	}

	static boolean hasDomes() {
		return !VIEWS.isEmpty();
	}

	/** El domo cuya superficie pasa por esa posicion o a menos de tres bloques, o null. Si hay varios, el mas cercano. */
	@Nullable
	static Dome domeAt(BlockPos pos) {
		Dome best = null;
		double nearest = 3;
		for (View view : VIEWS) {
			double distance = Math.abs(Math.sqrt(view.dome.center().distSqr(pos)) - view.dome.radius());
			if (view.mesh != null && distance < nearest) {
				nearest = distance;
				best = view.dome;
			}
		}
		return best;
	}

	@Nullable
	static DomeMesh meshOf(Dome dome) {
		for (View view : VIEWS) {
			if (view.dome.equals(dome))
				return view.mesh;
		}
		return null;
	}

	/** Todos los trozos de cupula de esa posicion, los dibuje quien los dibuje. */
	static void forEachCell(BlockPos pos, BiConsumer<DomeMesh, List<DomeMesh.Patch>> action) {
		for (View view : VIEWS) {
			DomeMesh mesh = view.mesh;
			List<DomeMesh.Patch> patches = mesh == null ? null : mesh.byCell.get(pos.asLong());
			if (patches != null)
				action.accept(mesh, patches);
		}
	}

	/** Si los trozos de esa posicion no estan en la malla del chunk, sino que se dibujan aparte. */
	static boolean isApart(DomeMesh mesh, long cell) {
		for (View view : VIEWS) {
			if (view.mesh == mesh)
				return !view.shown || view.loose || view.fade.cells.contains(cell) || view.crossings.cells.contains(cell);
		}
		return false;
	}

	/** Si la cara de fuera de los trozos de esa posicion se dibuja aparte. */
	static boolean isOutwardApart(DomeMesh mesh, long cell) {
		for (View view : VIEWS) {
			if (view.mesh == mesh)
				return view.crossings.outward.contains(cell);
		}
		return false;
	}

	/** Trozos que dibuja un bloque de campo: los suyos y los de las posiciones vecinas que ocupa el terreno. */
	static void forEachPatch(BlockAndTintGetter level, BlockPos pos, BiConsumer<DomeMesh, DomeMesh.Patch> action) {
		for (View view : VIEWS) {
			DomeMesh mesh = view.mesh;
			if (!view.shown || mesh == null)
				continue;
			drawCell(view, mesh, pos, pos.asLong(), action);
			for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
				long cell = near.asLong();
				if (mesh.byCell.containsKey(cell) && !takesField(level.getBlockState(near)) && pos.equals(substitute(level, near.immutable())))
					drawCell(view, mesh, pos, cell, (own, patch) -> {
						DomeMesh.Patch above = aboveGround(own, view.reach, patch);
						if (above != null)
							action.accept(own, above);
					});
			}
		}
	}

	private static void drawCell(View view, DomeMesh mesh, BlockPos pos, long cell, BiConsumer<DomeMesh, DomeMesh.Patch> action) {
		List<DomeMesh.Patch> patches = mesh.byCell.get(cell);
		if (patches == null || view.fade.cells.contains(cell) || view.crossings.cells.contains(cell))
			return;
		if (view.loose) {
			view.released.computeIfAbsent(cell, key -> MeshSwap.at(pos));
			return;
		}
		for (DomeMesh.Patch patch : patches)
			action.accept(mesh, patch);
		if (view.finished >= 0)
			view.redrawn.computeIfAbsent(cell, key -> MeshSwap.at(pos));
	}

	private static boolean isSwapped(Map<Long, MeshSwap> swaps, long cell) {
		MeshSwap swap = swaps.get(cell);
		if (swap == null || !swap.isDone())
			return false;
		if (swap != MeshSwap.DONE)
			swaps.put(cell, MeshSwap.DONE);
		return true;
	}

	/** El bloque de campo mas cercano a una posicion que no lo tiene. */
	@Nullable
	private static BlockPos substitute(BlockAndTintGetter level, BlockPos cell) {
		BlockPos best = null;
		double nearest = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
			double distance = pos.distSqr(cell);
			if (distance < nearest && level.getBlockState(pos).is(DomeContent.FIELD)) {
				nearest = distance;
				best = pos.immutable();
			}
		}
		return best;
	}

	private static void render(LevelSubmitContext context) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null)
			return;
		turnOffStale(level);
		double now = ticks + context.levelState().worldPartialTicks;
		Vec3 camera = context.levelState().cameraRenderState.pos;
		fogStart = context.levelState().cameraRenderState.fogData.renderDistanceStart;
		fogEnd = context.levelState().cameraRenderState.fogData.renderDistanceEnd;
		eyeWet = !level.getFluidState(BlockPos.containing(camera)).isEmpty();
		for (View view : VIEWS) {
			if (!view.visible.isEmpty())
				renderForming(context, view, now, camera);
			renderEdges(context, view, now, camera);
			renderEnergy(context, view, now, camera);
			double burst = DomeHeat.burstAge(view.dome.center(), context.levelState().worldPartialTicks);
			if (burst >= 0)
				renderBurst(context, view, burst, camera);
		}
		DomeArcs.render(context, now, camera);
		TunnelRenderer.render(context, level, context.levelState().worldPartialTicks, camera);
		for (Ghost ghost : GHOSTS)
			renderDissolving(context, ghost, now, camera);
	}

	/** Coloca el origen en el centro del emisor y devuelve la camara vista desde ahi. */
	/** Si los ojos y ese punto estan a distinto lado de algun domo ya formado. */
	static boolean separates(Vec3 eye, Vec3 target, @Nullable Dome except) {
		if (TunnelRenderer.separates(eye, target))
			return true;
		for (View view : VIEWS) {
			if (!view.shown || view.dome.equals(except))
				continue;
			// Donde la linea entre los dos corta la esfera. Dentro de otro domo unido no hay cupula.
			Vec3 way = target.subtract(eye), from = eye.subtract(Vec3.atCenterOf(view.dome.center()));
			double a = way.lengthSqr(), b = from.dot(way), root = b * b - a * (from.lengthSqr() - view.dome.radius() * view.dome.radius());
			if (root <= 0 || a <= 0)
				continue;
			root = Math.sqrt(root);
			if (isCrossing(view, eye, way, (-b - root) / a) || isCrossing(view, eye, way, (-b + root) / a))
				return true;
		}
		return false;
	}

	private static boolean isCrossing(View view, Vec3 eye, Vec3 way, double at) {
		if (at <= 0 || at >= 1)
			return false;
		Vec3 point = eye.add(way.scale(at));
		for (View other : VIEWS) {
			if (other != view && other.shown && other.dome.overlaps(view.dome) && other.dome.center().distToCenterSqr(point) < other.dome.radius() * other.dome.radius())
				return false;
		}
		return true;
	}

	/**
	 * Si se ve a traves de otra luz. El agua no cuenta: cada trozo de la cupula sabe a que lado de su superficie
	 * esta, y el emisor puede tener agua dentro o no sin que eso diga nada del resto.
	 */
	private static boolean isVeiled(Dome dome, Vec3 camera) {
		return LightSheets.isScreened(Minecraft.getInstance().level, camera, Vec3.atCenterOf(dome.center()), dome);
	}

	private static Vector3f moveTo(PoseStack pose, Dome dome, Vec3 camera) {
		double x = dome.center().getX() + 0.5 - camera.x, y = dome.center().getY() + 0.5 - camera.y, z = dome.center().getZ() + 0.5 - camera.z;
		pose.translate(x, y, z);
		return new Vector3f((float) -x, (float) -y, (float) -z);
	}

	private static boolean seenFromInside(DomeMesh.Patch patch, Vector3f eye) {
		return seenFromInside(patch.middle(), eye);
	}

	static boolean seenFromInside(Vector3f middle, Vector3f eye) {
		return (eye.x - middle.x) * middle.x + (eye.y - middle.y) * middle.y + (eye.z - middle.z) * middle.z < 0;
	}

	/** El haz del emisor y, con el domo cerrado, una onda que sube por el y baja por toda la cupula. */
	/** Que caras tocan: segun se vean desde dentro o desde fuera del domo, y segun esten o no en el agua. */
	@FunctionalInterface
	interface GlowSide {
		boolean test(boolean inside, DomeWater.Side side);
	}

	/** Dibuja el brillo de las caras que tocan. */
	@FunctionalInterface
	interface GlowPart {
		void draw(PoseStack.Pose pose, VertexConsumer buffer, GlowSide side, float strength);
	}

	/**
	 * Un brillo pegado a la cupula. Lo que se ve sin nada delante va despues que el agua, para que la
	 * que tiene detras no lo apague; lo que se ve a traves de la propia cupula o de la superficie del agua, antes.
	 */
	static void submitGlow(LevelSubmitContext context, PoseStack pose, Vector3f eye, int radius, boolean veiled, GlowPart part) {
		RenderType type = RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true);
		if (veiled) {
			LightSheets.submit(context, pose, type, 1, false, (p, buffer) -> part.draw(p, buffer, (inside, side) -> true, 1));
			return;
		}
		boolean outside = eye.length() >= radius, eyeWet = DomeRenderer.eyeWet;
		LightSheets.submit(context, pose, type, 1, false, (p, buffer) -> part.draw(p, buffer, (inside, side) -> outside && inside || side.isBehindWater(outside, eyeWet), 1));
		LightSheets.submit(context, pose, type, 1, true, (p, buffer) -> part.draw(p, buffer, (inside, side) -> !(outside && inside || side.isBehindWater(outside, eyeWet)), OVER_DOME));
	}

	private static void renderEnergy(LevelSubmitContext context, View view, double now, Vec3 camera) {
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Vector3f eye = moveTo(pose, view.dome, camera);
		int radius = view.dome.radius();
		float reach = radius * WAVE_REACH, wave = -1;
		if (view.shown) {
			// Recorre lo mismo por el haz que por la cupula, pero no repite el tramo del embudo.
			double age = now - view.start - Dome.formTicks(radius);
			wave = (float) (age * (0.35 + radius / 50.0) % (view.beam.straight + reach + WAVE_LENGTH * 2));
		}
		DomeBeam beam = view.beam(now);
		// Desde dentro del domo no hay nada delante del haz. Desde fuera se ve a traves de la cupula.
		boolean screened = LightSheets.isScreened(Minecraft.getInstance().level, camera, Vec3.atCenterOf(view.dome.center()).add(0, radius * 0.5, 0), null);
		// Inestable: se estrecha y se apaga a tirones, sin seguir a la cupula, y lo rodean los rayos.
		float steady = view.loose ? 0.45f + 0.55f * view.unrest.opacity(now + 500) : 1;
		float pulse = wave, tip = beam.length * view.beamGrowth(now);
		beam.split(waterOver(Minecraft.getInstance().level, view.dome.center(), radius), eyeWet, screened, (from, to, clear) -> {
			beam.submit(context, pose, eye, from, to, tip, steady, pulse, now, view.beamFront(now), clear);
			// Visto a traves de la cupula se dibuja antes que el agua, y el mar de detras lo apagaria.
			if (!clear)
				beam.submitBacking(context, pose, eye, from, to, tip, steady);
			if (view.loose)
				beam.submitBolts(context, pose, eye, from, to, view.unrest, now, clear);
		});
		float onDome = wave < 0 ? -1 : wave - view.beam.straight;
		if (onDome > 0) {
			DomeMesh mesh = view.mesh;
			ClientLevel level = Minecraft.getInstance().level;
			submitGlow(context, pose, eye, radius, isVeiled(view.dome, camera), (p, buffer, side, strength) -> {
				int first = Math.max(0, (int) (onDome - WAVE_LENGTH) - 1), last = Math.min(mesh.rings.size() - 1, (int) (onDome + WAVE_LENGTH) + 1);
				for (int ring = first; ring <= last; ring++) {
					Lit lit = litRing(level, view, mesh, ring);
					for (int i = 0; i < lit.patches.size(); i++) {
						DomeMesh.Patch patch = lit.patches.get(i);
						boolean inside = seenFromInside(patch, eye);
						if (side.test(inside, lit.sides.get(i)))
							quads(patch.shape(), inside, (a, b, c, d) -> glow(p, buffer, inside, strength * waveAt(mesh, a, onDome, reach), strength * waveAt(mesh, b, onDome, reach), strength * waveAt(mesh, c, onDome, reach), strength * waveAt(mesh, d, onDome, reach), a, b, c, d));
					}
				}
			});
		}
		pose.popPose();
	}

	/** Brillo de la onda en un punto de la cupula. Se va apagando al alejarse de la cima. */
	private static float waveAt(DomeMesh mesh, DomeMesh.Vertex point, float wave, float reach) {
		float distance = mesh.fromTop(point.y());
		return WAVE_ALPHA * Math.max(0, 1 - Math.abs(distance - wave) / WAVE_LENGTH) * Math.clamp(1.2f - distance / reach, 0, 1);
	}

	/** Donde el campo se acaba o toca el terreno. */
	private static void renderEdges(LevelSubmitContext context, View view, double now, Vec3 camera) {
		if (view.fade == DomeFade.NONE && view.contact == DomeContact.NONE && view.crossings == DomeCrossings.NONE)
			return;
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Vector3f eye = moveTo(pose, view.dome, camera);
		int radius = view.dome.radius();
		float height = view.shown ? -radius - 1 : (float) (radius * Math.cos(view.angle(now)));
		boolean veiled = isVeiled(view.dome, camera);
		// Mientras se forma, los cruces se dibujan con el resto de la cupula.
		if (view.shown && view.visible.isEmpty())
			view.crossings.submit(context, pose, eye, radius, veiled);
		view.fade.submit(context, pose, eye, radius, veiled, height, now, view.loose ? view.unrest.opacity(now) : 1);
		view.contact.submit(context, pose, eye, radius, veiled, height, now);
		pose.popPose();
	}

	private static void renderForming(LevelSubmitContext context, View view, double now, Vec3 camera) {
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Vector3f eye = moveTo(pose, view.dome, camera);
		boolean veiled = isVeiled(view.dome, camera), outside = eye.length() > view.dome.radius();
		int radius = view.dome.radius();
		boolean closed = view.shown;
		double angle = view.angle(now);
		if (angle <= 0) {
			pose.popPose();
			return;
		}
		float height = closed ? -radius - 1 : (float) (radius * Math.cos(angle)), front = (float) angle * radius;
		float flash = closed && !view.loose && !view.quiet ? (float) Math.max(0, 1 - (now - view.finished) / LightSheets.FLASH_TICKS) : 0;
		List<DomeMesh.Patch> drawn = new ArrayList<>();
		List<List<DomeMesh.Vertex>> shapes = new ArrayList<>();
		List<Boolean> handed = new ArrayList<>();
		DomeMesh.Cut above = new DomeMesh.Cut(0, -1, 0, -height);
		List<List<Integer>> parts = List.of(new ArrayList<>(), new ArrayList<>());
		for (Split.Part piece : view.split.parts(view.dome, view.visible, view.crossings)) {
			DomeMesh.Patch patch = piece.patch;
			boolean handedOver;
			if (view.loose) {
				handedOver = !view.crossings.cells.contains(patch.cell()) && !isSwapped(view.released, patch.cell());
			} else {
				handedOver = closed && isSwapped(view.redrawn, patch.cell());
			}
			// Esa cara nunca esta en los chunks.
			handedOver &= !view.crossings.outward.contains(patch.cell()) || seenFromInside(patch, eye);
			if (handedOver && flash <= 0 || patch.middle().y < height - 1.5f)
				continue;
			List<DomeMesh.Vertex> shape = closed ? piece.shape : DomeMesh.clip(piece.shape, above);
			if (shape.size() < 3)
				continue;
			parts.get(veiled || piece.side.isBehindWater(outside, eyeWet) ? 0 : 1).add(drawn.size());
			drawn.add(patch);
			shapes.add(shape);
			handed.add(handedOver);
		}
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		int opacity = view.loose ? Math.round(255 * view.unrest.opacity(now)) : 255;
		for (int part = 0; part < 2; part++) {
			List<Integer> own = parts.get(part);
			boolean clear = part == 1;
			if (own.isEmpty())
				continue;
			LightSheets.submitSurface(context, pose, clear, (p, buffer) -> {
				for (int i : own) {
					if (!handed.get(i))
						quads(shapes.get(i), seenFromInside(drawn.get(i), eye), (a, b, c, d) -> surface(p, buffer, sprite, opacity, a, b, c, d));
				}
			});
			if (closed && flash <= 0)
				continue;
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, clear, (p, buffer) -> {
				for (int i : own) {
					DomeMesh.Patch patch = drawn.get(i);
					boolean inside = seenFromInside(patch, eye);
					if (closed) {
						quads(shapes.get(i), inside, (a, b, c, d) -> glow(p, buffer, inside, FLASH_ALPHA * flash, FLASH_ALPHA * flash, FLASH_ALPHA * flash, FLASH_ALPHA * flash, a, b, c, d));
					} else if (view.mesh.fromTop(patch.middle().y) > front - LightSheets.GLOW_LENGTH - 1) {
						quads(shapes.get(i), inside, (a, b, c, d) -> glow(p, buffer, inside, glowAt(view.mesh.fromTop(a.y()), front), glowAt(view.mesh.fromTop(b.y()), front), glowAt(view.mesh.fromTop(c.y()), front), glowAt(view.mesh.fromTop(d.y()), front), a, b, c, d));
					}
				}
			});
		}
		pose.popPose();
	}

	/** El destello que evapora el agua: una esfera de luz que sale del emisor, y la cupula que se enciende cuando llega. */
	private static void renderBurst(LevelSubmitContext context, View view, double age, Vec3 camera) {
		int radius = view.dome.radius(), ticks = DomeHeat.burstTicks(radius);
		float most = Minecraft.getInstance().options.hideLightningFlash().get() ? 0.15f : BURST_ALPHA;
		// Mientras crece esta dentro de la cupula: desde fuera se ve a traves de ella. Al llegar va por delante.
		boolean arrived = age >= ticks, screened = LightSheets.isScreened(Minecraft.getInstance().level, camera, Vec3.atCenterOf(view.dome.center()), arrived ? view.dome : null);
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Vector3f eye = moveTo(pose, view.dome, camera);
		float surface = waterOver(Minecraft.getInstance().level, view.dome.center(), radius);
		// Varias capas seguidas, cada vez mas tenues hacia dentro, para que la onda tenga cuerpo.
		for (int layer = 0; layer < BURST_LAYERS; layer++) {
			float size = (float) Math.min(1, (age - layer * 0.45) / ticks), left = 1 - layer / (float) BURST_LAYERS;
			float alpha = age < ticks ? most * left * left : layer == 0 ? most * (float) Math.max(0, 1 - (age - ticks) / DomeHeat.AFTERGLOW_TICKS) : 0;
			if (size <= 0.02f || alpha <= 0)
				continue;
			pose.pushPose();
			// Un pelo menor que la cupula, para no coincidir con ella.
			float scale = arrived ? 1 : size * (1 - 0.02f / radius);
			pose.scale(scale, scale, scale);
			Vector3f from = new Vector3f(eye).div(scale);
			for (boolean wet : surface == Float.NEGATIVE_INFINITY ? new boolean[] {false} : new boolean[] {false, true}) {
				boolean clear = !screened && wet == eyeWet;
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), clear ? 2 : -1, clear, (p, buffer) -> {
					for (DomeMesh.Patch patch : view.mesh.patches) {
						if (patch.middle().y * scale < surface != wet)
							continue;
						boolean inside = seenFromInside(patch, from);
						quads(patch.shape(), inside, (a, b, c, d) -> glow(p, buffer, inside, alpha, alpha, alpha, alpha, a, b, c, d));
					}
				});
			}
			pose.popPose();
		}
		pose.popPose();
		renderDazzle(context, radius, age, eye.length() / radius, most);
	}

	/** Al pasar, el destello deslumbra un momento a quien este dentro. Tapa ademas los chunks que aun no se han rehecho sin su agua. */
	static void renderDazzle(LevelSubmitContext context, int radius, double age, float distance, float most) {
		double since = age - Dome.burstTicks(radius) * distance + 1;
		if (distance >= 1 || since <= 0 || since >= DAZZLE_TICKS)
			return;
		float alpha = most * DAZZLE * (float) Math.min(1, Math.min(since, (DAZZLE_TICKS - since) / (DAZZLE_TICKS - 4)));
		PoseStack pose = context.poseStack();
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 4, true, (p, buffer) -> {
			// Un cubo pegado a los ojos.
			for (Direction face : Direction.values()) {
				Vector3f out = face.step(), side = (face.getAxis() == Direction.Axis.Y ? Direction.EAST : Direction.UP).step(), along = new Vector3f(out).cross(side);
				for (int i = 0; i < 4; i++) {
					int u = i == 0 || i == 3 ? -1 : 1, v = i < 2 ? -1 : 1;
					Vector3f at = new Vector3f(out).add(new Vector3f(side).mul(u)).add(new Vector3f(along).mul(v)).mul(EYE_BOX);
					LightSheets.glowing(buffer.addVertex(p, at.x(), at.y(), at.z()), p, alpha);
				}
			}
		});
	}

	/** Brillo a cierta distancia de la cima: maximo en el frente y nulo a GLOW_LENGTH bloques de el. */
	private static float glowAt(float distance, float front) {
		return LightSheets.GLOW_ALPHA * Math.clamp(1 - (front - distance) / LightSheets.GLOW_LENGTH, 0, 1);
	}

	private static void renderDissolving(LevelSubmitContext context, Ghost ghost, double now, Vec3 camera) {
		float age = (float) Math.clamp((now - ghost.start) / LightSheets.DISSOLVE_TICKS, 0, 1);
		float gone = LightSheets.DISSOLVE_START + (1 - LightSheets.DISSOLVE_START) * age;
		if (gone >= 1)
			return;
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Vector3f eye = moveTo(pose, ghost.mesh.dome, camera);
		Dome dome = ghost.mesh.dome;
		boolean veiled = isVeiled(dome, camera);
		if (ghost.beam != null)
			ghost.beam.split(waterOver(Minecraft.getInstance().level, dome.center(), dome.radius()), eyeWet, veiled || eye.length() >= dome.radius(),
					(from, to, ahead) -> ghost.beam.submit(context, pose, eye, from, to, ghost.beam.length * ghost.beamGrowth, 1 - age, -1, now, 0, ahead));
		int opacity = Math.round(255 * (1 - 0.5f * age));
		TextureAtlasSprite sprite = LightLook.sprite("light_section_animated");
		boolean outside = eye.length() > dome.radius();
		List<DomeMesh.Patch> hidden = veiled ? ghost.patches : Split.whole(ghost.patches, ghost.sides, true, outside), clear = veiled ? List.of() : Split.whole(ghost.patches, ghost.sides, false, outside);
		if (!hidden.isEmpty())
			dissolve(context, pose, ghost, eye, gone, opacity, sprite, hidden, false);
		if (!clear.isEmpty())
			dissolve(context, pose, ghost, eye, gone, opacity, sprite, clear, true);
		pose.popPose();
	}

	private static void dissolve(LevelSubmitContext context, PoseStack pose, Ghost ghost, Vector3f eye, float gone, int opacity, TextureAtlasSprite sprite, List<DomeMesh.Patch> patches, boolean clear) {
		LightSheets.submitSurface(context, pose, clear, (p, buffer) -> {
			for (DomeMesh.Patch patch : patches)
				scan(ghost.mesh, patch, eye, gone, 2, (a, b, c, d) -> surface(p, buffer, sprite, opacity, a, b, c, d));
		}, (p, buffer) -> {
			for (DomeMesh.Patch patch : patches)
				quads(patch.shape(), seenFromInside(patch, eye), (a, b, c, d) -> surface(p, buffer, sprite, opacity, a, b, c, d));
		});
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, clear, (p, buffer) -> {
			for (DomeMesh.Patch patch : patches) {
				boolean inside = seenFromInside(patch, eye);
				scan(ghost.mesh, patch, eye, gone, gone + LightSheets.DISSOLVE_EDGE, (a, b, c, d) -> glow(p, buffer, inside, LightSheets.GLOW_ALPHA, LightSheets.GLOW_ALPHA, LightSheets.GLOW_ALPHA, LightSheets.GLOW_ALPHA, a, b, c, d));
			}
		});
	}

	/** Los pixeles de un trozo que desaparecen entre min y max, uniendo los seguidos de cada fila. */
	private static void scan(DomeMesh mesh, DomeMesh.Patch patch, Vector3f eye, float min, float max, Quad action) {
		float distance = patch.middle().distance(eye);
		int step = distance < 9 ? 1 : distance < 24 ? 2 : distance < 48 ? 4 : 8;
		boolean inside = seenFromInside(patch, eye), whole = patch.shape().size() == 4 && patch.shape().get(0) == patch.corners()[0];
		for (int row = 0; row < 16; row += step) {
			int begin = -1;
			for (int column = 0; column <= 16; column += step) {
				boolean draw = false;
				if (column < 16) {
					float order = DissolvePattern.at(patch.column() * 16 + column + step / 2, patch.row() * 16 + row + step / 2);
					draw = order >= min && order < max;
					if (draw && !whole) {
						DomeMesh.Vertex point = point(patch, (column + step / 2f) / 16, (row + step / 2f) / 16);
						draw = mesh.keeps(point.x(), point.y(), point.z());
					}
				}
				if (draw && begin < 0) {
					begin = column;
				} else if (!draw && begin >= 0) {
					float left = begin / 16f, right = column / 16f, top = row / 16f, bottom = (row + step) / 16f;
					DomeMesh.Vertex a = point(patch, left, top), b = point(patch, left, bottom), c = point(patch, right, bottom), d = point(patch, right, top);
					if (inside) {
						action.draw(d, c, b, a);
					} else {
						action.draw(a, b, c, d);
					}
					begin = -1;
				}
			}
		}
	}

	static DomeMesh.Vertex point(DomeMesh.Patch patch, float u, float v) {
		DomeMesh.Vertex[] c = patch.corners();
		float a = (1 - u) * (1 - v), b = (1 - u) * v, d = u * v, e = u * (1 - v);
		return new DomeMesh.Vertex(c[0].x() * a + c[1].x() * b + c[2].x() * d + c[3].x() * e, c[0].y() * a + c[1].y() * b + c[2].y() * d + c[3].y() * e, c[0].z() * a + c[1].z() * b + c[2].z() * d + c[3].z() * e, c[0].u() * a + c[1].u() * b + c[2].u() * d + c[3].u() * e,
				c[0].v() * a + c[1].v() * b + c[2].v() * d + c[3].v() * e);
	}

	@FunctionalInterface
	interface Quad {
		void draw(DomeMesh.Vertex a, DomeMesh.Vertex b, DomeMesh.Vertex c, DomeMesh.Vertex d);
	}

	/** Divide un poligono en cuadrilateros. Visto desde dentro del domo, el sentido de giro es el contrario. */
	static void quads(List<DomeMesh.Vertex> shape, boolean inside, Quad action) {
		for (int i = 1; i + 1 < shape.size(); i += 2) {
			DomeMesh.Vertex a = shape.get(0), b = shape.get(i), c = shape.get(i + 1), d = shape.get(Math.min(i + 2, shape.size() - 1));
			if (inside) {
				action.draw(d, c, b, a);
			} else {
				action.draw(a, b, c, d);
			}
		}
	}

	/**
	 * Lo que deja ver la niebla que tapa el final de lo cargado. El sombreador de estos trozos la mide de frente,
	 * no por distancia: a los lados de la pantalla se quedaba corta y flotaban en ella.
	 */
	static float clearOfFog(PoseStack.Pose pose, DomeMesh.Vertex p) {
		Matrix4f at = pose.pose();
		float x = p.x() * at.m00() + at.m30(), y = p.y() * at.m11() + at.m31(), z = p.z() * at.m22() + at.m32();
		float distance = Math.max((float) Math.sqrt(x * x + z * z), Math.abs(y));
		return distance <= fogStart || fogEnd <= fogStart ? 1 : Math.max(0, 1 - (distance - fogStart) / (fogEnd - fogStart));
	}

	static void surface(PoseStack.Pose pose, VertexConsumer buffer, TextureAtlasSprite sprite, int opacity, DomeMesh.Vertex... corners) {
		float alpha = opacity * LightLook.alpha();
		for (DomeMesh.Vertex p : corners)
			buffer.addVertex(pose, p.x(), p.y(), p.z()).setColor(SHADE, SHADE, SHADE, Math.round(alpha * clearOfFog(pose, p))).setUv(sprite.getU(p.u()), sprite.getV(p.v())).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightSheets.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
	}

	/** El brillo va un poco por delante de la superficie, hacia quien mira. */
	static void glow(PoseStack.Pose pose, VertexConsumer buffer, boolean inside, float alphaA, float alphaB, float alphaC, float alphaD, DomeMesh.Vertex a, DomeMesh.Vertex b, DomeMesh.Vertex c, DomeMesh.Vertex d) {
		float scale = inside ? 0.999f : 1.001f;
		LightSheets.glowing(buffer.addVertex(pose, a.x() * scale, a.y() * scale, a.z() * scale), pose, alphaA * clearOfFog(pose, a));
		LightSheets.glowing(buffer.addVertex(pose, b.x() * scale, b.y() * scale, b.z() * scale), pose, alphaB * clearOfFog(pose, b));
		LightSheets.glowing(buffer.addVertex(pose, c.x() * scale, c.y() * scale, c.z() * scale), pose, alphaC * clearOfFog(pose, c));
		LightSheets.glowing(buffer.addVertex(pose, d.x() * scale, d.y() * scale, d.z() * scale), pose, alphaD * clearOfFog(pose, d));
	}
}
