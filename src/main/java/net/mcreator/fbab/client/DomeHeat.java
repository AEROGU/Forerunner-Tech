package net.mcreator.fbab.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.particle.ParticleResources;
import net.mcreator.fbab.compat.ClientEvents;
import net.mcreator.fbab.compat.Net;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;


import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeEmitterBlock;
import net.mcreator.fbab.dome.DomeEmitterBlockEntity;
import net.mcreator.fbab.dome.DomeHeatPayload;

/**
 * Los domos que evaporan su agua. Mientras se calientan tiemblan y echan los mismos rayos que cuando
 * estan a punto de caer; despues, un destello sale del emisor y se lleva el agua.
 */
final class DomeHeat {
	/** El servidor lo repite cada 20 ticks mientras se calienta. */
	private static final int FORGET_TICKS = 50;
	/** Ticks que tarda en apagarse el resplandor de la cupula cuando le llega el destello. */
	static final int AFTERGLOW_TICKS = 14;
	/** Nubes de vapor de cada destello, mas o menos. */
	private static final float STEAM = 700;
	private static final RandomSource RANDOM = RandomSource.create();

	private static final Map<BlockPos, Heat> HEATS = new HashMap<>();
	/** Cuando empezo el destello de cada domo. */
	private static final Map<BlockPos, Burst> BURSTS = new HashMap<>();
	private static long ticks;

	private record Heat(long start, long seen) {
		float amount() {
			return Math.clamp((ticks - start) / (float) Dome.HEAT_TICKS, 0, 1);
		}
	}

	private record Burst(long start, int radius) {
	}

	private DomeHeat() {
	}

	static void register() {
		Registry.register(BuiltInClientRegistries.PARTICLE_PROVIDER, BuiltInRegistries.PARTICLE_TYPE.getKey(DomeContent.STEAM), ParticleResources.instantiateSpriteParticleRegistration(DomeContent.STEAM, sprites -> (type, level, x, y, z, dx, dy, dz, random) -> new SteamParticle(level, x, y, z, dy, sprites)));
		Net.onClient(DomeHeatPayload.TYPE, payload -> {
			for (BlockPos pos : payload.emitters()) {
				if (payload.age() < Dome.HEAT_TICKS) {
					HEATS.put(pos, new Heat(ticks - payload.age(), ticks));
				} else {
					HEATS.remove(pos);
					if (Minecraft.getInstance().level.getBlockEntity(pos) instanceof DomeEmitterBlockEntity emitter)
						BURSTS.put(pos, new Burst(ticks, emitter.radius()));
				}
			}
		});
		ClientEvents.onLevelChange(level -> {
			HEATS.clear();
			BURSTS.clear();
		});
	}

	/** Lo llama LightSparks en cada tick, con las luces que ya tiemblan por el dano. */
	static void tick(ClientLevel level, Map<BlockPos, LightSparks.Unrest> unsteady) {
		ticks++;
		BURSTS.values().removeIf(burst -> ticks - burst.start > burstTicks(burst.radius) + AFTERGLOW_TICKS);
		for (Iterator<Map.Entry<BlockPos, Heat>> it = HEATS.entrySet().iterator(); it.hasNext();) {
			Map.Entry<BlockPos, Heat> entry = it.next();
			BlockPos pos = entry.getKey();
			Heat heat = entry.getValue();
			BlockState state = level.getBlockState(pos);
			if (ticks - heat.seen > FORGET_TICKS || !state.is(DomeContent.EMITTER) || !state.getValue(DomeEmitterBlock.POWERED)) {
				it.remove();
				continue;
			}
			float amount = heat.amount();
			unsteady.putIfAbsent(pos, new LightSparks.Unrest(amount, pos.hashCode()));
			LightSparks.strike(level, pos, 0.15f + 0.9f * amount, 0.1f + 0.6f * amount);
			if (RANDOM.nextFloat() < 0.3f + 0.7f * amount)
				level.addParticle(amount > 0.5f && RANDOM.nextBoolean() ? ParticleTypes.FLAME : ParticleTypes.SMOKE, pos.getX() + 0.5 + 0.35 * RANDOM.nextGaussian(), pos.getY() + 0.5 + 0.3 * RANDOM.nextFloat(), pos.getZ() + 0.5 + 0.35 * RANDOM.nextGaussian(), 0, 0.03 + 0.05 * amount, 0);
		}
	}

	/**
	 * Ticks que tarda el destello en llegar a la cupula. Va un poco por detras de donde el servidor quita el
	 * agua, para taparla hasta que se rehacen los chunks.
	 */
	static int burstTicks(int radius) {
		return Dome.burstTicks(radius) + 3;
	}

	/** Ticks desde que empezo el destello de ese domo, o -1. */
	static double burstAge(BlockPos center, float partial) {
		Burst burst = BURSTS.get(center);
		return burst == null ? -1 : ticks - burst.start + partial;
	}

	static void onBlockChanged(ClientLevel level, BlockPos pos, BlockState oldState, BlockState newState) {
		if (BURSTS.isEmpty() || oldState.getFluidState().isEmpty() || !newState.getFluidState().isEmpty())
			return;
		for (Map.Entry<BlockPos, Burst> entry : BURSTS.entrySet()) {
			int radius = entry.getValue().radius;
			if (entry.getKey().distSqr(pos) > radius * radius || RANDOM.nextFloat() > Math.min(0.4f, STEAM / (2f * radius * radius * radius)))
				continue;
			level.addParticle(DomeContent.STEAM, pos.getX() + RANDOM.nextFloat(), pos.getY() + RANDOM.nextFloat(), pos.getZ() + RANDOM.nextFloat(), 0, 0.04 + 0.08 * RANDOM.nextFloat(), 0);
			return;
		}
	}
}
