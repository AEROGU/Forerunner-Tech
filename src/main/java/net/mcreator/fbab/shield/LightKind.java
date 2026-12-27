package net.mcreator.fbab.shield;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.config.ForerunnerConfig;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

/** Las luces que se pueden atacar. */
public enum LightKind {
	BRIDGE(ForerunnerConfig.Value.BRIDGE_HEALTH), BARRIER(ForerunnerConfig.Value.BARRIER_HEALTH), SOFT_BARRIER(ForerunnerConfig.Value.SOFT_BARRIER_HEALTH), DOME(ForerunnerConfig.Value.DOME_HEALTH);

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
		};
	}

	/** El emisor encendido y el apagado. En el domo son el mismo bloque. */
	Block emitter(boolean on) {
		return switch (this) {
			case BRIDGE -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER;
			case BARRIER -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER_EMITTER;
			case SOFT_BARRIER -> on ? ForerunnerBridgesAndBarriersModBlocks.LIGHT_FLUID_BARRIER_EMITTER_ON : ForerunnerBridgesAndBarriersModBlocks.LIGHT_FLUID_BARRIER_EMITTER;
			case DOME -> DomeContent.EMITTER;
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
			if (state.is(kind.light()) || (kind == BRIDGE || kind == BARRIER) && state.is(kind.emitter(true)))
				return kind;
		}
		return null;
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
