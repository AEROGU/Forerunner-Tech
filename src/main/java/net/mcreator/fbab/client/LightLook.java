package net.mcreator.fbab.client;

import net.mcreator.fbab.compat.Sections;
import net.mcreator.fbab.compat.QuadEmitter;
import net.minecraft.client.renderer.block.model.BakedQuad;
import java.util.List;
import net.mcreator.fbab.compat.ClientEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.building.BuildingContent;
import net.mcreator.fbab.conduit.ConduitContent;
import net.mcreator.fbab.config.ForerunnerConfig;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

/**
 * Lo transparentes que se ven los puentes, las barreras y los domos. Lo elige cada jugador para si.
 *
 * Las texturas ya son translucidas y un color solo puede aclararlas. Para verlas mas opacas se usan otras iguales
 * ("_solid") con toda la opacidad multiplicada por SOLID_GAIN.
 */
final class LightLook {
	private static final float SOLID_GAIN = 255 / 178f;
	/** Transparencia de las texturas normales, en porcentaje. */
	private static final int TEXTURE_TRANSPARENCY = 62;
	private static final String[] SPRITES = {"light_section_animated", "light_section_down_animated", "light_section_left_animated", "light_section_right_animated", "lightsectionbasecolor"};

	private static volatile boolean solid;
	private static volatile float alpha = 1;

	private LightLook() {
	}

	static void register() {
		read();
		// La luz que hay dentro de los emisores encendidos forma parte de sus modelos.
		ClientEvents.modifyModels(LightLook::isLitEmitter, LitEmitterModel::new);
		ClientEvents.modifyModels(LightLook::isLitBuilding, ShadedLightModel::new);
	}

	private static boolean isLitBuilding(BlockState state) {
		return state.getLightEmission() > 0 && (state.is(ConduitContent.CONDUIT) || state.is(BuildingContent.LAMP) || state.is(BuildingContent.PANEL));
	}

	private static boolean isLitEmitter(BlockState state) {
		return state.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER_ON) || state.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER_EMITTER_ON);
	}

	private static void read() {
		float gain = (100 - ForerunnerConfig.get(ForerunnerConfig.Value.LIGHT_TRANSPARENCY)) / (100f - TEXTURE_TRANSPARENCY);
		solid = gain > 1;
		alpha = solid ? Math.min(1, gain / SOLID_GAIN) : gain;
	}

	/** Aplica lo que diga ahora la configuracion a las luces que ya se ven. */
	static void update() {
		boolean before = solid;
		float old = alpha;
		read();
		Minecraft minecraft = Minecraft.getInstance();
		if (before == solid && old == alpha || minecraft.level == null || minecraft.player == null)
			return;
		SectionPos center = SectionPos.of(minecraft.player.blockPosition());
		int reach = minecraft.options.getEffectiveRenderDistance() + 1;
		Sections.setRangeDirty(center.x() - reach, minecraft.level.getMinSection(), center.z() - reach, center.x() + reach, (minecraft.level.getMaxSection() - 1), center.z() + reach);
	}

	/** Por cuanto se multiplica la opacidad de lo que se dibuja con sprite(). */
	static float alpha() {
		return alpha;
	}

	static TextureAtlasSprite sprite(String name) {
		return LightSheets.sprite(solid ? name + "_solid" : name);
	}

	/** Ajusta las caras de un modelo que son de luz. */
	static List<BakedQuad> edit(List<BakedQuad> quads) {
		return !solid && alpha == 1 || quads.isEmpty() ? quads : QuadEmitter.edit(quads, LightLook::apply);
	}

	private static void apply(QuadEmitter quad) {
		float u = (quad.u(0) + quad.u(1) + quad.u(2) + quad.u(3)) / 4, v = (quad.v(0) + quad.v(1) + quad.v(2) + quad.v(3)) / 4;
		for (String name : SPRITES) {
			TextureAtlasSprite from = LightSheets.sprite(name);
			if (u < from.getU0() || u > from.getU1() || v < from.getV0() || v > from.getV1())
				continue;
			TextureAtlasSprite to = sprite(name);
			for (int i = 0; i < 4; i++) {
				int color = quad.color(i);
				quad.color(i, Math.round((color >>> 24) * alpha) << 24 | color & 0xFFFFFF);
				if (to != from)
					quad.uv(i, to.getU((quad.u(i) - from.getU0()) / (from.getU1() - from.getU0())), to.getV((quad.v(i) - from.getV0()) / (from.getV1() - from.getV0())));
			}
			quad.sprite(to);
			break;
		}
	}
}
