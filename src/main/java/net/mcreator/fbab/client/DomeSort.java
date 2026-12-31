package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.mixin.LevelRendererAccessor;
import net.mcreator.fbab.mixin.ViewAreaAccessor;

/**
 * Mantiene ordenadas las caras translucidas de los chunks por los que pasa una cupula. Al moverse, el juego solo
 * reordena las quince secciones mas cercanas: en las demas, la parte de delante de la cupula podia quedarse
 * dibujada antes que el agua de detras y taparla. Con Sodium no hace nada, porque las ordena el.
 */
final class DomeSort {
	private static final int PER_FRAME = 8;
	/** A mas distancia, hay que moverse mas para que cambie el orden. */
	private static final double DISTANCE_PER_BLOCK = 16;

	private record Sorted(SectionRenderDispatcher.CompiledSection mesh, Vec3 camera) {
	}

	private static final Map<SectionRenderDispatcher.RenderSection, Sorted> SORTED = new IdentityHashMap<>();
	private static final Map<Dome, List<BlockPos>> SECTIONS = new HashMap<>();
	@Nullable
	private static ViewArea lastArea;

	private DomeSort() {
	}

	static void clear() {
		SORTED.clear();
		SECTIONS.clear();
		lastArea = null;
	}

	/** Se llama en cada cuadro, antes de dibujar lo translucido. */
	static void update(List<Dome> domes, Vec3 camera) {
		LevelRenderer renderer = Minecraft.getInstance().levelRenderer;
		ViewArea area = ((LevelRendererAccessor) renderer).fbab$viewArea();
		SectionRenderDispatcher dispatcher = renderer.getSectionRenderDispatcher();
		if (domes.isEmpty() || area == null || dispatcher == null) {
			if (lastArea != null)
				clear();
			return;
		}
		if (area != lastArea) {
			SORTED.clear();
			lastArea = area;
		}
		SECTIONS.keySet().retainAll(domes);
		int left = PER_FRAME;
		for (Dome dome : domes) {
			for (BlockPos origin : SECTIONS.computeIfAbsent(dome, DomeSort::sections)) {
				SectionRenderDispatcher.RenderSection section = ((ViewAreaAccessor) area).fbab$sectionAt(origin);
				// Lejos de la camara, ese hueco lo ocupa otra seccion.
				if (section == null || !section.getOrigin().equals(origin))
					continue;
				SectionRenderDispatcher.CompiledSection mesh = section.getCompiled();
				Sorted sorted = SORTED.get(section);
				if (sorted != null && sorted.mesh == mesh) {
					double step = Math.max(1, camera.distanceTo(Vec3.atLowerCornerWithOffset(origin, 8, 8, 8)) / DISTANCE_PER_BLOCK);
					if (camera.distanceToSqr(sorted.camera) < step * step)
						continue;
				}
				SORTED.put(section, new Sorted(mesh, camera));
				if (section.resortTransparency(RenderType.translucent(), dispatcher) && --left == 0)
					return;
			}
		}
	}

	/** Las secciones por las que pasa la cupula, por la esquina de cada una. */
	private static List<BlockPos> sections(Dome dome) {
		List<BlockPos> found = new ArrayList<>();
		BlockPos center = dome.center();
		int reach = dome.radius() + 1;
		SectionPos.betweenClosedStream(SectionPos.blockToSectionCoord(center.getX() - reach), SectionPos.blockToSectionCoord(center.getY() - reach), SectionPos.blockToSectionCoord(center.getZ() - reach),
				SectionPos.blockToSectionCoord(center.getX() + reach), SectionPos.blockToSectionCoord(center.getY() + reach), SectionPos.blockToSectionCoord(center.getZ() + reach)).forEach(section -> {
					double near = 0, far = 0;
					for (int[] axis : new int[][] {{section.minBlockX(), center.getX()}, {section.minBlockY(), center.getY()}, {section.minBlockZ(), center.getZ()}}) {
						int low = axis[0] - axis[1], high = low + 15;
						near += low > 0 ? low * low : high < 0 ? high * high : 0;
						far += Math.max(low * low, high * high);
					}
					if (near <= reach * reach && far >= (dome.radius() - 2) * (dome.radius() - 2))
						found.add(section.origin());
				});
		return found;
	}
}
