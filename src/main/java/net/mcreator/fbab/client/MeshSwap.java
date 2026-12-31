package net.mcreator.fbab.client;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;

import net.mcreator.fbab.mixin.LevelRendererAccessor;
import net.mcreator.fbab.mixin.ViewAreaAccessor;

/**
 * Relevo entre la malla de un chunk y una luz que se dibuja aparte. La malla se rehace en otro hilo y tarda en
 * verse: hasta entonces se sigue viendo la anterior.
 *
 * @param mesh la malla que se veia mientras se rehacia, o 0 si no se sabe
 */
record MeshSwap(@Nullable BlockPos section, int mesh, long nanos) {
	/** Aun no ha empezado a rehacerse. */
	static final MeshSwap PENDING = new MeshSwap(null, 0, 0);
	static final MeshSwap DONE = new MeshSwap(null, 0, 0);
	/** Lo que se espera si no se puede saber que malla se ve, como con otros motores graficos. */
	private static final long UNKNOWN_NANOS = 50_000_000L, LIMIT_NANOS = 500_000_000L;

	/** Se llama mientras se rehace la malla en la que esta ese bloque. */
	static MeshSwap at(BlockPos pos) {
		BlockPos section = pos.immutable();
		return new MeshSwap(section, visibleMesh(section), System.nanoTime());
	}

	boolean isDone() {
		if (section == null)
			return this == DONE;
		long age = System.nanoTime() - nanos;
		return mesh == 0 ? age >= UNKNOWN_NANOS : visibleMesh(section) != mesh || age >= LIMIT_NANOS;
	}

	private static int visibleMesh(BlockPos pos) {
		ViewArea area = ((LevelRendererAccessor) Minecraft.getInstance().levelRenderer).fbab$viewArea();
		SectionRenderDispatcher.RenderSection section = area == null ? null : ((ViewAreaAccessor) area).fbab$sectionAt(pos);
		return section == null ? 0 : System.identityHashCode(section.getCompiled());
	}
}
