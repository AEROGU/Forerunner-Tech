package net.mcreator.fbab.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * Sonido continuo de un grupo de emisores: la alarma cuando su luz esta a punto de caer o la
 * estatica mientras se recargan. Sale del emisor mas cercano a quien escucha y se apaga solo
 * en cuanto LightSparks deja de pedirlo.
 */
@Environment(EnvType.CLIENT)
final class EmitterSound extends AbstractTickableSoundInstance {
	/** Bloques a los que se oye; el mismo valor que attenuation_distance en sounds.json. */
	static final double RANGE = 24;
	/** Lo que cambia el volumen en cada tick. */
	private static final float RISE = 0.25f, FALL = 0.34f;

	final SoundEvent event;
	/** Un emisor del grupo, para reconocerlo en el tick siguiente. */
	BlockPos emitter;
	private final float loudness;
	private boolean wanted = true;

	EmitterSound(SoundEvent event, BlockPos emitter, float loudness) {
		super(event, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
		this.event = event;
		this.loudness = loudness;
		looping = true;
		delay = 0;
		volume = 0.01f;
		moveTo(emitter);
	}

	/** Hay que llamarlo en cada tick para que siga sonando. */
	void moveTo(BlockPos emitter) {
		this.emitter = emitter;
		x = emitter.getX() + 0.5;
		y = emitter.getY() + 0.5;
		z = emitter.getZ() + 0.5;
		wanted = true;
	}

	@Override
	public boolean canStartSilent() {
		return true;
	}

	@Override
	public void tick() {
		volume = Math.clamp(volume + (wanted ? RISE : -FALL) * loudness, 0, loudness);
		if (!wanted && volume <= 0)
			stop();
		wanted = false;
	}
}
