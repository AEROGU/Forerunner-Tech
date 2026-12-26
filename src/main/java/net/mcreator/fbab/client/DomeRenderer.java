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

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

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
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeEmitterBlock;
import net.mcreator.fbab.dome.DomeEmitterBlockEntity;

/**
 * Dibuja los domos: la cupula ya cerrada, dentro de las mallas de los chunks (DomeFieldModel), y
 * las animaciones, fotograma a fotograma, igual que LightSheets con los puentes y las barreras.
 *
 * El cliente sabe que domos hay mirando los emisores cargados; no necesita paquetes propios.
 */
@Environment(EnvType.CLIENT)
public final class DomeRenderer {
	static final int SHADE = 225;
	private static final float FLASH_ALPHA = 0.3f;
	private static final double HANDOVER_TICKS = 20;
	/** La onda: brillo, media longitud en bloques y hasta donde baja, en radianes desde la cima. */
	private static final float WAVE_ALPHA = 0.42f, WAVE_LENGTH = 1.8f, WAVE_REACH = 1.9f;

	/** Lo leen los hilos que construyen los chunks. */
	private static final List<View> VIEWS = new CopyOnWriteArrayList<>();
	private static final List<Ghost> GHOSTS = new ArrayList<>();
	private static final Set<DomeEmitterBlockEntity> EMITTERS = new HashSet<>();
	/** Emisores que han llegado con su chunk: si su domo ya estaba encendido, no se anima. */
	private static final Set<DomeEmitterBlockEntity> LOADED_WITH_CHUNK = new HashSet<>();
	private static long ticks;
	/** Si ha cambiado algun domo en este tick. */
	private static boolean changed;

	/** Un domo encendido. */
	private static final class View {
		final Dome dome;
		/** Momento en que empezo a cerrarse, o -1 si ya estaba cerrado al cargarlo. */
		final double start;
		final DomeBeam beam;
		final DomeArcs.End end;
		volatile DomeMesh mesh;
		/** Cerrado: lo dibujan los bloques. */
		volatile boolean shown;
		volatile double finished = -1;
		/** Cuando se construyo la malla de cada posicion, para relevar a la animacion. */
		final Map<Long, Long> redrawn = new ConcurrentHashMap<>();
		List<DomeMesh.Patch> visible = List.of();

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
	private record Ghost(DomeMesh mesh, List<DomeMesh.Patch> patches, double start, @Nullable DomeBeam beam, float beamGrowth) {
	}

	private DomeRenderer() {
	}

	public static void register() {
		DomeEmitterBlock.screenOpener = pos -> {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof DomeEmitterBlockEntity emitter)
				minecraft.gui.setScreen(new DomeEmitterScreen(emitter));
		};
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
			EMITTERS.removeIf(emitter -> emitter.getLevel() != level);
			LOADED_WITH_CHUNK.clear();
		});
		LevelRenderEvents.COLLECT_SUBMITS.register(DomeRenderer::render);
		// El campo choca por bloques, pero su contorno no debe verse sobre la superficie lisa.
		LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outline) -> {
			ClientLevel level = Minecraft.getInstance().level;
			return level == null || !level.getBlockState(outline.pos()).is(DomeContent.FIELD);
		});
	}

	private static void tick(ClientLevel level) {
		ticks++;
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
				continue;
			}
			boolean on = emitter.getBlockState().getValue(DomeEmitterBlock.POWERED);
			if (view != null && (!on || view.dome.radius() != emitter.radius())) {
				turnOff(level, view, true);
				view = null;
			}
			if (view == null && on)
				turnOn(level, new Dome(center.immutable(), emitter.radius()), LOADED_WITH_CHUNK.contains(emitter));
		}
		LOADED_WITH_CHUNK.clear();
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
		}
	}

	/** Un domo que ya estaba encendido al cargar el chunk aparece cerrado. */
	private static void turnOn(ClientLevel level, Dome dome, boolean alreadyOn) {
		View view = new View(dome, alreadyOn ? -1 : ticks);
		view.shown = alreadyOn;
		VIEWS.add(view);
		changed = true;
		view.mesh = mesh(view);
		if (alreadyOn) {
			reclipNeighbors(level, view, false);
			redraw(level, dome);
		} else {
			view.visible = visible(level, view.mesh.patches);
		}
	}

	private static void finish(ClientLevel level, View view) {
		view.shown = true;
		view.finished = ticks;
		// Los trozos de otros domos que quedan dentro de este se desintegran ahora.
		reclipNeighbors(level, view, true);
		redraw(level, view.dome);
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
		for (DomeMesh.Patch patch : view.shown ? visible(level, view.mesh.patches) : view.visible) {
			if (patch.middle().y >= height)
				patches.add(patch);
		}
		GHOSTS.add(new Ghost(view.mesh, patches, ticks, view.beam(ticks), view.beamGrowth(ticks)));
		reclipNeighbors(level, view, false);
	}

	/** Un domo se recorta con los que ya estaban cerrados o empezaron antes; los demas lo recortan a el al cerrarse. */
	private static DomeMesh mesh(View view) {
		List<Dome> others = new ArrayList<>();
		for (View other : VIEWS) {
			if (other != view && (other.shown || other.start <= view.start))
				others.add(other.dome);
		}
		return new DomeMesh(view.dome, others);
	}

	private static void reclipNeighbors(ClientLevel level, View changed, boolean dissolve) {
		for (View view : VIEWS) {
			if (view == changed || !view.dome.overlaps(changed.dome))
				continue;
			DomeMesh old = view.mesh;
			view.mesh = mesh(view);
			if (!view.shown || view.finished >= 0)
				view.visible = visible(level, view.mesh.patches);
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
			GHOSTS.add(new Ghost(old, visible(level, inside), ticks, null, 0));
		}
	}

	/** Descarta los trozos enterrados en el terreno. */
	private static List<DomeMesh.Patch> visible(ClientLevel level, List<DomeMesh.Patch> patches) {
		List<DomeMesh.Patch> visible = new ArrayList<>();
		for (DomeMesh.Patch patch : patches) {
			BlockPos cell = BlockPos.of(patch.cell());
			boolean buried = true;
			for (BlockPos pos : BlockPos.betweenClosed(cell.offset(-1, -1, -1), cell.offset(1, 1, 1))) {
				if (!level.getBlockState(pos).isSolidRender()) {
					buried = false;
					break;
				}
			}
			if (!buried)
				visible.add(patch);
		}
		return visible;
	}

	private static void redraw(ClientLevel level, Dome dome) {
		BlockPos center = dome.center();
		int reach = dome.radius() + 2;
		level.setSectionRangeDirty(SectionPos.blockToSectionCoord(center.getX() - reach), SectionPos.blockToSectionCoord(center.getY() - reach), SectionPos.blockToSectionCoord(center.getZ() - reach), SectionPos.blockToSectionCoord(center.getX() + reach),
				SectionPos.blockToSectionCoord(center.getY() + reach), SectionPos.blockToSectionCoord(center.getZ() + reach));
	}

	/** Trozos que dibuja un bloque de campo: los suyos y los de las posiciones vecinas que ocupa el terreno. */
	static void forEachPatch(BlockAndTintGetter level, BlockPos pos, BiConsumer<DomeMesh, DomeMesh.Patch> action) {
		for (View view : VIEWS) {
			DomeMesh mesh = view.mesh;
			if (!view.shown || mesh == null)
				continue;
			drawCell(view, mesh, pos.asLong(), action);
			for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
				long cell = near.asLong();
				if (mesh.byCell.containsKey(cell) && !level.getBlockState(near).is(DomeContent.FIELD) && pos.equals(substitute(level, near.immutable())))
					drawCell(view, mesh, cell, action);
			}
		}
	}

	private static void drawCell(View view, DomeMesh mesh, long cell, BiConsumer<DomeMesh, DomeMesh.Patch> action) {
		List<DomeMesh.Patch> patches = mesh.byCell.get(cell);
		if (patches == null)
			return;
		for (DomeMesh.Patch patch : patches)
			action.accept(mesh, patch);
		if (view.finished >= 0)
			view.redrawn.putIfAbsent(cell, System.nanoTime());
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
		if (Minecraft.getInstance().level == null)
			return;
		double now = ticks + context.levelState().worldPartialTicks;
		Vec3 camera = context.levelState().cameraRenderState.pos;
		for (View view : VIEWS) {
			if (!view.visible.isEmpty())
				renderForming(context, view, now, camera);
			renderEnergy(context, view, now, camera);
		}
		DomeArcs.render(context, now, camera);
		for (Ghost ghost : GHOSTS)
			renderDissolving(context, ghost, now, camera);
	}

	/** Coloca el origen en el centro del emisor y devuelve la camara vista desde ahi. */
	private static Vector3f moveTo(PoseStack pose, Dome dome, Vec3 camera) {
		double x = dome.center().getX() + 0.5 - camera.x, y = dome.center().getY() + 0.5 - camera.y, z = dome.center().getZ() + 0.5 - camera.z;
		pose.translate(x, y, z);
		return new Vector3f((float) -x, (float) -y, (float) -z);
	}

	private static boolean seenFromInside(DomeMesh.Patch patch, Vector3f eye) {
		Vector3f middle = patch.middle();
		return (eye.x - middle.x) * middle.x + (eye.y - middle.y) * middle.y + (eye.z - middle.z) * middle.z < 0;
	}

	/** El haz del emisor y, con el domo cerrado, una onda que sube por el y baja por toda la cupula. */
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
		beam.submit(context, pose, eye, beam.length * view.beamGrowth(now), 1, wave, now, view.beamFront(now));
		float onDome = wave < 0 ? -1 : wave - view.beam.straight;
		if (onDome > 0) {
			DomeMesh mesh = view.mesh;
			context.submitNodeCollector().order(1).submitCustomGeometry(pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), (p, buffer) -> {
				int first = Math.max(0, (int) (onDome - WAVE_LENGTH) - 1), last = Math.min(mesh.rings.size() - 1, (int) (onDome + WAVE_LENGTH) + 1);
				for (int ring = first; ring <= last; ring++) {
					for (DomeMesh.Patch patch : mesh.rings.get(ring)) {
						boolean inside = seenFromInside(patch, eye);
						quads(patch.shape(), inside, (a, b, c, d) -> glow(p, buffer, inside, waveAt(mesh, a, onDome, reach), waveAt(mesh, b, onDome, reach), waveAt(mesh, c, onDome, reach), waveAt(mesh, d, onDome, reach), a, b, c, d));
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

	private static void renderForming(LevelSubmitContext context, View view, double now, Vec3 camera) {
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Vector3f eye = moveTo(pose, view.dome, camera);
		int radius = view.dome.radius();
		boolean closed = view.finished >= 0;
		double angle = view.angle(now);
		if (angle <= 0) {
			pose.popPose();
			return;
		}
		float height = closed ? -radius - 1 : (float) (radius * Math.cos(angle)), front = (float) angle * radius;
		float flash = closed ? (float) Math.max(0, 1 - (now - view.finished) / LightSheets.FLASH_TICKS) : 0;
		long nanos = System.nanoTime();
		List<DomeMesh.Patch> drawn = new ArrayList<>();
		List<List<DomeMesh.Vertex>> shapes = new ArrayList<>();
		DomeMesh.Cut above = new DomeMesh.Cut(0, -1, 0, -height);
		for (DomeMesh.Patch patch : view.visible) {
			Long time = closed ? view.redrawn.get(patch.cell()) : null;
			boolean handedOver = time != null && nanos - time >= LightSheets.HANDOVER_NANOS;
			if (handedOver && flash <= 0 || patch.middle().y < height - 1.5f)
				continue;
			List<DomeMesh.Vertex> shape = closed ? patch.shape() : DomeMesh.clip(patch.shape(), above);
			if (shape.size() < 3)
				continue;
			drawn.add(patch);
			shapes.add(handedOver ? null : shape);
		}
		TextureAtlasSprite sprite = LightSheets.sprite("light_section_animated");
		context.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.translucentMovingBlock(), (p, buffer) -> {
			for (int i = 0; i < drawn.size(); i++) {
				if (shapes.get(i) != null)
					quads(shapes.get(i), seenFromInside(drawn.get(i), eye), (a, b, c, d) -> surface(p, buffer, sprite, 255, a, b, c, d));
			}
		});
		if (!closed || flash > 0) {
			context.submitNodeCollector().order(1).submitCustomGeometry(pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), (p, buffer) -> {
				for (int i = 0; i < drawn.size(); i++) {
					DomeMesh.Patch patch = drawn.get(i);
					boolean inside = seenFromInside(patch, eye);
					if (closed) {
						quads(patch.shape(), inside, (a, b, c, d) -> glow(p, buffer, inside, FLASH_ALPHA * flash, FLASH_ALPHA * flash, FLASH_ALPHA * flash, FLASH_ALPHA * flash, a, b, c, d));
					} else if (view.mesh.fromTop(patch.middle().y) > front - LightSheets.GLOW_LENGTH - 1) {
						quads(shapes.get(i), inside, (a, b, c, d) -> glow(p, buffer, inside, glowAt(view.mesh.fromTop(a.y()), front), glowAt(view.mesh.fromTop(b.y()), front), glowAt(view.mesh.fromTop(c.y()), front), glowAt(view.mesh.fromTop(d.y()), front), a, b, c, d));
					}
				}
			});
		}
		pose.popPose();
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
		if (ghost.beam != null)
			ghost.beam.submit(context, pose, eye, ghost.beam.length * ghost.beamGrowth, 1 - age, -1, now, 0);
		int opacity = Math.round(255 * (1 - 0.5f * age));
		TextureAtlasSprite sprite = LightSheets.sprite("light_section_animated");
		context.submitNodeCollector().submitCustomGeometry(pose, RenderTypes.translucentMovingBlock(), (p, buffer) -> {
			for (DomeMesh.Patch patch : ghost.patches)
				scan(ghost.mesh, patch, eye, gone, 2, (a, b, c, d) -> surface(p, buffer, sprite, opacity, a, b, c, d));
		});
		context.submitNodeCollector().order(1).submitCustomGeometry(pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), (p, buffer) -> {
			for (DomeMesh.Patch patch : ghost.patches) {
				boolean inside = seenFromInside(patch, eye);
				scan(ghost.mesh, patch, eye, gone, gone + LightSheets.DISSOLVE_EDGE, (a, b, c, d) -> glow(p, buffer, inside, LightSheets.GLOW_ALPHA, LightSheets.GLOW_ALPHA, LightSheets.GLOW_ALPHA, LightSheets.GLOW_ALPHA, a, b, c, d));
			}
		});
		pose.popPose();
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

	private static DomeMesh.Vertex point(DomeMesh.Patch patch, float u, float v) {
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

	private static void surface(PoseStack.Pose pose, VertexConsumer buffer, TextureAtlasSprite sprite, int opacity, DomeMesh.Vertex... corners) {
		for (DomeMesh.Vertex p : corners)
			buffer.addVertex(pose, p.x(), p.y(), p.z()).setColor(SHADE, SHADE, SHADE, opacity).setUv(sprite.getU(p.u()), sprite.getV(p.v())).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightSheets.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
	}

	/** El brillo va un poco por delante de la superficie, hacia quien mira. */
	private static void glow(PoseStack.Pose pose, VertexConsumer buffer, boolean inside, float alphaA, float alphaB, float alphaC, float alphaD, DomeMesh.Vertex a, DomeMesh.Vertex b, DomeMesh.Vertex c, DomeMesh.Vertex d) {
		float scale = inside ? 0.999f : 1.001f;
		LightSheets.glowing(buffer.addVertex(pose, a.x() * scale, a.y() * scale, a.z() * scale), pose, alphaA);
		LightSheets.glowing(buffer.addVertex(pose, b.x() * scale, b.y() * scale, b.z() * scale), pose, alphaB);
		LightSheets.glowing(buffer.addVertex(pose, c.x() * scale, c.y() * scale, c.z() * scale), pose, alphaC);
		LightSheets.glowing(buffer.addVertex(pose, d.x() * scale, d.y() * scale, d.z() * scale), pose, alphaD);
	}
}
