package net.mcreator.fbab.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.util.LightCoordsUtil;

/** Vapor del agua que evapora un domo. Lo ilumina el destello: si no, bajo el agua saldria casi negro. */
@Environment(EnvType.CLIENT)
final class SteamParticle extends SingleQuadParticle {
	private static final float OPACITY = 0.55f;

	private final SpriteSet sprites;

	SteamParticle(ClientLevel level, double x, double y, double z, double rise, SpriteSet sprites) {
		super(level, x, y, z, sprites.first());
		this.sprites = sprites;
		friction = 0.96f;
		hasPhysics = false;
		xd = (random.nextFloat() - 0.5) * 0.04;
		yd = rise;
		zd = (random.nextFloat() - 0.5) * 0.04;
		quadSize *= 1.6f + random.nextFloat();
		lifetime = 14 + random.nextInt(18);
		setAlpha(OPACITY);
		setSpriteFromAge(sprites);
	}

	@Override
	public void tick() {
		super.tick();
		setSpriteFromAge(sprites);
		setAlpha(OPACITY * (1 - age / (float) lifetime));
	}

	@Override
	protected int getLightCoords(float partial) {
		return LightCoordsUtil.FULL_BRIGHT;
	}

	@Override
	protected Layer getLayer() {
		return Layer.TRANSLUCENT;
	}
}
