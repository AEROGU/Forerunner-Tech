package net.mcreator.fbab.shield;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.config.ForerunnerConfig;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeEmitterBlock;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;
import net.mcreator.fbab.lift.LiftBlock;
import net.mcreator.fbab.lift.LiftContent;

/** Las luces que se pueden atacar. En el elevador gravitatorio, solo su base. */
public enum LightKind {
	BRIDGE(ForerunnerConfig.Value.BRIDGE_HEALTH), BARRIER(ForerunnerConfig.Value.BARRIER_HEALTH), SOFT_BARRIER(ForerunnerConfig.Value.SOFT_BARRIER_HEALTH), DOME(ForerunnerConfig.Value.DOME_HEALTH), LIFT(ForerunnerConfig.Value.LIFT_HEALTH);

	private final ForerunnerConfig.Value health;

	LightKind(ForerunnerConfig.Value health) {
		this.health = health;
	}

	/** Dano que aguanta, o 0 si no se puede sobrecargar. */
	int health() {
		return ForerunnerConfig.get(health);
	}

	public Block light() {
		return switch (this) {
			case BRIDGE -> ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE;
			case BARRIER -> ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER;
			case SOFT_BARRIER -> ForerunnerBridgesAndBarriersModBlocks.FLUID_BARRIER;
			case DOME -> DomeContent.FIELD;
			case LIFT -> LiftContent.LIFT;
		};
	}

	/** El emisor encendido y el apagado. En el domo y en el elevador son el mismo bloque. */
	Block emitter(boolean on) {
		return switch (this) {
			case BRIDGE -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER;
			case BARRIER -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER_EMITTER;
			case SOFT_BARRIER -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_FLUID_BARRIER_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_FLUID_BARRIER_EMITTER;
			case DOME -> DomeContent.EMITTER;
			case LIFT -> LiftContent.LIFT;
		};
	}

	boolean isEmitter(BlockState state) {
		return state.is(emitter(true)) || state.is(emitter(false));
	}

	/**
	 * La luz que se golpea al dar en ese bloque, o null. El emisor encendido de un puente o de una
	 * barrera dura cuenta, porque su primer tramo de luz es parte del bloque.
	 */
	@Nullable
	public static LightKind struck(BlockState state) {
		for (LightKind kind : values()) {
			if (kind != LIFT && (kind == DOME ? DomeContent.isField(state) : state.is(kind.light())) || (kind == BRIDGE || kind == BARRIER) && state.is(kind.emitter(true)))
				return kind;
		}
		return null;
	}

	/** El tipo de un emisor con la luz encendida, o null. */
	@Nullable
	static LightKind ofLitEmitter(BlockState state) {
		LightKind kind = ofEmitter(state);
		return kind != null && kind.isLit(state) ? kind : null;
	}

	private boolean isLit(BlockState state) {
		return switch (this) {
			case DOME -> state.getValue(DomeEmitterBlock.POWERED);
			case LIFT -> state.getValue(LiftBlock.POWERED);
			default -> state.is(emitter(true));
		};
	}

	/** Si un golpe en ese bloque dana alguna luz: en ella misma o en su emisor. */
	public static boolean isTarget(BlockState state) {
		return struck(state) != null || ofLitEmitter(state) != null;
	}

	/** El tipo del emisor encendido al que se da de lleno en ese punto, y no a la luz que sale de el, o null. */
	@Nullable
	public static LightKind struckEmitter(BlockGetter level, BlockState state, BlockPos pos, Vec3 point) {
		LightKind kind = ofLitEmitter(state);
		return kind != null && body(level, kind, state, pos).inflate(0.01).contains(point) ? kind : null;
	}

	/** La caja de un emisor sin su luz. En los de puente y de barrera dura es la del emisor apagado. */
	static AABB body(BlockGetter level, LightKind kind, BlockState state, BlockPos pos) {
		BlockState bare = kind == BRIDGE || kind == BARRIER ? kind.emitter(false).defaultBlockState().setValue(DirectionalBlock.FACING, state.getValue(DirectionalBlock.FACING)) : state;
		return bare.getShape(level, pos).bounds().move(pos);
	}

	/** El tipo de un emisor, encendido o apagado, o null. */
	@Nullable
	public static LightKind ofEmitter(BlockState state) {
		for (LightKind kind : values()) {
			if (kind.isEmitter(state))
				return kind;
		}
		return null;
	}
}
