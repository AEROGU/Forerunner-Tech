package net.mcreator.fbab.client;


import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;

/** Vapor del agua que evapora un domo. Lo ilumina el destello: si no, bajo el agua saldria casi negro. */
public final class SteamParticle extends TextureSheetParticle {
	private static final float OPACITY = 0.55f;

	private final SpriteSet sprites;

	public SteamParticle(ClientLevel level, double x, double y, double z, double rise, SpriteSet sprites) {
		super(level, x, y, z);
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
	protected int getLightColor(float partial) {
		return LightSheets.FULL_BRIGHT;
	}

	@Override
	public ParticleRenderType getRenderType() {
		return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
	}
}
