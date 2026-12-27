package net.mcreator.fbab.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

import net.mcreator.fbab.lift.LiftBlockEntity;
import net.mcreator.fbab.lift.LiftContent;

/** Zumbido de un elevador encendido. Sale del punto del haz mas cercano y se agudiza mientras te sube. */
@Environment(EnvType.CLIENT)
final class LiftHum extends AbstractTickableSoundInstance {
	static final double RANGE = 14;
	private static final float VOLUME = 0.3f, RIDING_VOLUME = 0.6f, RIDING_PITCH = 1.4f;

	private final LiftBlockEntity lift;

	LiftHum(LiftBlockEntity lift) {
		super(LiftContent.HUM, SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
		this.lift = lift;
		looping = true;
		delay = 0;
		volume = 0.01f;
		x = lift.getBlockPos().getX() + 0.5;
		z = lift.getBlockPos().getZ() + 0.5;
		follow(Minecraft.getInstance().player);
	}

	private void follow(LocalPlayer player) {
		double bottom = lift.getBlockPos().getY() + 0.5;
		y = player == null ? bottom : Math.clamp(player.getEyeY(), bottom, bottom + lift.beamLength());
	}

	static double distance(LiftBlockEntity lift, LocalPlayer player) {
		double bottom = lift.getBlockPos().getY(), nearest = Math.clamp(player.getEyeY(), bottom, bottom + Math.max(0, lift.beamLength()));
		return Math.sqrt(player.distanceToSqr(lift.getBlockPos().getX() + 0.5, nearest - player.getEyeHeight(), lift.getBlockPos().getZ() + 0.5));
	}

	@Override
	public boolean canStartSilent() {
		return true;
	}

	@Override
	public void tick() {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null || lift.isRemoved() || lift.getLevel() != player.level() || distance(lift, player) > RANGE + 4) {
			stop();
			return;
		}
		follow(player);
		boolean riding = lift.isRiding(player);
		volume = Mth.lerp(0.15f, volume, !lift.isActive() ? 0 : riding ? RIDING_VOLUME : VOLUME);
		pitch = Mth.lerp(0.12f, pitch, riding ? RIDING_PITCH : 1);
		if (!lift.isActive() && volume < 0.01f)
			stop();
	}
}
