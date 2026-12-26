package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

/**
 * Forma de cada tipo de luz que LightSheets sabe animar.
 *
 * Las caras copian las del modelo del bloque orientado al norte: la luz avanza hacia -Z.
 */
enum LightShape {
	BRIDGE(slab(), 14 / 16f, 1), //
	/** El mismo modelo que el puente, de canto. */
	BARRIER(slab(), 14 / 16f, 1), //
	/** Un bloque entero que se puede atravesar, asi que tambien tiene caras por dentro. */
	SOFT_BARRIER(box(), 0, 0.6f);

	static final List<LightShape> VALUES = List.of(values());

	final List<Plane> planes;
	/** Tramo de luz que forma parte del modelo del emisor encendido. */
	final float emitterLight;
	/** Opacidad del borde brillante del frente. */
	final float tipAlpha;

	LightShape(List<Plane> planes, float emitterLight, float tipAlpha) {
		this.planes = planes;
		this.emitterLight = emitterLight;
		this.tipAlpha = tipAlpha;
	}

	@Nullable
	static LightShape of(BlockState state) {
		if (state.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE))
			return BRIDGE;
		if (state.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER))
			return BARRIER;
		return state.is(ForerunnerBridgesAndBarriersModBlocks.FLUID_BARRIER) ? SOFT_BARRIER : null;
	}

	Block light() {
		return switch (this) {
			case BRIDGE -> ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE;
			case BARRIER -> ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER;
			case SOFT_BARRIER -> ForerunnerBridgesAndBarriersModBlocks.FLUID_BARRIER;
		};
	}

	Block emitter(boolean on) {
		return switch (this) {
			case BRIDGE -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER;
			case BARRIER -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER_EMITTER;
			case SOFT_BARRIER -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_FLUID_BARRIER_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_FLUID_BARRIER_EMITTER;
		};
	}

	/** La misma rotacion que aplica el blockstate a un modelo que apunta al norte. */
	Quaternionf rotation(Direction facing) {
		Quaternionf rotation = switch (facing) {
			case UP -> new Quaternionf().rotationX(Mth.HALF_PI);
			case DOWN -> new Quaternionf().rotationX(-Mth.HALF_PI);
			case EAST -> new Quaternionf().rotationY(-Mth.HALF_PI);
			case SOUTH -> new Quaternionf().rotationY(Mth.PI);
			case WEST -> new Quaternionf().rotationY(Mth.HALF_PI);
			default -> new Quaternionf();
		};
		return this == BARRIER ? rotation.rotateZ(Mth.HALF_PI) : rotation;
	}

	private static List<Plane> slab() {
		float bottom = 8 / 16f, top = 9 / 16f;
		return List.of(new Plane(Direction.UP, Direction.UP, null, top, 0, 1, -1), new Plane(Direction.DOWN, Direction.DOWN, null, bottom, 0, 1, -1), //
				new Plane(Direction.WEST, Direction.WEST, Direction.WEST, 0, bottom, top, 0), new Plane(Direction.EAST, Direction.EAST, Direction.EAST, 1, bottom, top, 15));
	}

	private static List<Plane> box() {
		float inset = 0.1f / 16;
		List<Plane> planes = new ArrayList<>();
		for (Direction side : new Direction[]{Direction.UP, Direction.DOWN, Direction.WEST, Direction.EAST}) {
			boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			planes.add(new Plane(side, side, side, positive ? 1 : 0, 0, 1, -1));
			planes.add(new Plane(side, side.getOpposite(), side, positive ? 1 - inset : inset, 0, 1, -1));
		}
		return List.copyOf(planes);
	}

	/**
	 * Una cara paralela al avance de la luz.
	 *
	 * @param side  lado del modelo en que esta; decide su textura
	 * @param face  hacia donde mira: al contrario que side si es una cara interior
	 * @param cull  lado cuyo vecino la tapa, o null si no la tapa ninguno
	 * @param at    altura (caras de arriba y abajo) o x (laterales)
	 * @param from  de donde a donde va a lo ancho: en x (arriba y abajo) o en y (laterales)
	 * @param pixel en los cantos, el pixel de la cara grande con el que desaparecen; si no, -1
	 */
	record Plane(Direction side, Direction face, @Nullable Direction cull, float at, float from, float to, int pixel) {
		boolean horizontal() {
			return side.getAxis() == Direction.Axis.Y;
		}

		boolean inner() {
			return side != face;
		}

		boolean edge() {
			return pixel >= 0;
		}
	}
}
