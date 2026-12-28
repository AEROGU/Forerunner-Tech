package net.mcreator.fbab.shield;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ShulkerBullet;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.AbstractWindCharge;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.config.ForerunnerConfig;
import net.mcreator.fbab.dome.Dome;
import net.mcreator.fbab.dome.DomeEmitterBlock;
import net.mcreator.fbab.dome.DomeFields;
import net.mcreator.fbab.emitter.EmitterGroup;
import net.mcreator.fbab.lift.LiftBlock;

/**
 * Dano de las luces de una dimension.
 *
 * El dano es de todos los emisores unidos, que se encienden y se apagan como uno solo, y suma el
 * de cualquier arma y cualquier atacante. Si pasa un tiempo sin golpes se olvida. Al llegar al
 * limite se sobrecargan: se quedan apagados, aunque tengan senal, hasta que se recuperan. Solo se
 * guardan con el mundo los sobrecargados, para que salir y entrar no los encienda antes.
 */
public final class LightShields extends SavedData {
	private static final Codec<Shield> SHIELD_CODEC = RecordCodecBuilder.create(instance -> instance.group(BlockPos.CODEC.listOf().fieldOf("emitters").forGetter(shield -> List.copyOf(shield.emitters)), Codec.LONG.fieldOf("until").forGetter(shield -> shield.until))
			.apply(instance, (emitters, until) -> {
				Shield shield = new Shield(emitters);
				shield.until = until;
				return shield;
			}));
	private static final SavedDataType<LightShields> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "light_shields"), LightShields::new,
			SHIELD_CODEC.listOf().xmap(LightShields::new, shields -> shields.all().stream().filter(Shield::isOverloaded).toList()), DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
	/** Hasta donde se envian los golpes, y dano con el que la onda es la mas fuerte. */
	private static final double HIT_RANGE = 96, STRESS_RANGE = 128;
	private static final float STRONG_HIT = 40;
	private static final int REPEAT_TICKS = 20;

	private final Map<BlockPos, Shield> byEmitter = new HashMap<>();

	private static final class Shield {
		final Set<BlockPos> emitters;
		float damage;
		long lastHit;
		/** Momento en que se recupera de la sobrecarga, o -1 si no esta sobrecargado. */
		long until = -1;

		Shield(Collection<BlockPos> emitters) {
			this.emitters = new LinkedHashSet<>(emitters);
		}

		boolean isOverloaded() {
			return until >= 0;
		}
	}

	private LightShields() {
	}

	private LightShields(List<Shield> saved) {
		saved.forEach(this::add);
	}

	public static LightShields get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	/** Si ese emisor se esta recuperando de una sobrecarga, y por tanto no se puede encender. */
	public boolean isOverloaded(BlockPos emitter) {
		Shield shield = byEmitter.get(emitter);
		return shield != null && shield.isOverloaded();
	}

	/** Lo llama ProjectileMixin cuando un proyectil da en un bloque. */
	public static void onProjectileHit(Projectile projectile, BlockHitResult hit) {
		if (projectile.level() instanceof ServerLevel level && LightKind.isTarget(level.getBlockState(hit.getBlockPos()))) {
			String id = BuiltInRegistries.ENTITY_TYPE.getKey(projectile.getType()).toString();
			get(level).hit(level, hit, ForerunnerConfig.projectileDamage(id, damageOf(projectile)));
		}
	}

	/** El dano que haria a un ser vivo, sin encantamientos ni golpes criticos. */
	private static float damageOf(Projectile projectile) {
		return switch (projectile) {
			case ThrownTrident trident -> 8;
			case AbstractArrow arrow -> (float) (arrow.baseDamage * arrow.getDeltaMovement().length());
			case WitherSkull skull -> 8;
			case LargeFireball fireball -> 6;
			case DragonFireball fireball -> 6;
			case SmallFireball fireball -> 5;
			case ShulkerBullet bullet -> 4;
			case FireworkRocketEntity rocket -> 0;
			case LlamaSpit spit -> 1;
			case AbstractWindCharge charge -> 1;
			default -> 0;
		};
	}

	/** Lo que se multiplica el dano que recibe un emisor de lleno: mucho menos que su luz le basta para quedar a punto de caer. */
	static float weakness(LightKind kind) {
		// Del elevador solo se puede golpear la base, que ya tiene su propia resistencia.
		if (kind == LightKind.LIFT)
			return 1;
		int emitter = ForerunnerConfig.get(ForerunnerConfig.Value.EMITTER_HEALTH);
		return emitter == 0 ? 1 : Math.max(1, kind.health() / (float) emitter);
	}

	/**
	 * Un golpe en una luz o en su emisor. Aunque no haga dano, se ve.
	 *
	 * Uno solo en el emisor, por fuerte que sea, deja la luz a punto de caer pero no la derriba. En
	 * ese estado cae con cualquier otro golpe que haga dano, en el emisor o en la luz.
	 */
	void hit(ServerLevel level, BlockHitResult hit, float damage) {
		BlockPos pos = hit.getBlockPos();
		hit(level, hit, damage, LightKind.struckEmitter(level, level.getBlockState(pos), pos, hit.getLocation()) != null);
	}

	/** @param direct si le da de lleno al emisor, y no a su luz */
	void hit(ServerLevel level, BlockHitResult hit, float damage, boolean direct) {
		BlockPos pos = hit.getBlockPos();
		BlockState state = level.getBlockState(pos);
		LightKind kind = direct ? LightKind.ofLitEmitter(state) : LightKind.struck(state);
		if (kind == null)
			return;
		send(level, hit.getLocation(), HIT_RANGE, new LightHitPayload(pos, hit.getDirection(), hit.getLocation(), Math.clamp(damage / STRONG_HIT, 0, 1)));
		int health = kind.health();
		BlockPos emitter = damage > 0 && health > 0 ? direct ? pos : emitterOf(level, kind, state, pos, hit.getLocation()) : null;
		if (emitter == null || isOverloaded(emitter))
			return;
		Shield shield = shield(level, kind, emitter);
		long now = level.getGameTime();
		if (now - shield.lastHit >= ForerunnerConfig.get(ForerunnerConfig.Value.HEAL_SECONDS) * 20L)
			shield.damage = 0;
		boolean holds = direct && shield.damage < health * LightStressPayload.WARNING;
		shield.damage += direct ? damage * weakness(kind) : damage;
		if (holds)
			shield.damage = Math.min(shield.damage, Math.nextDown((float) health));
		shield.lastHit = now;
		if (shield.damage >= health) {
			shield.until = now + ForerunnerConfig.get(ForerunnerConfig.Value.RECHARGE_SECONDS) * 20L;
			setDirty();
			update(level, shield);
		}
		sendStress(level, shield);
	}

	/** El emisor del que sale una luz, o null si no se encuentra. */
	@Nullable
	static BlockPos emitterOf(ServerLevel level, LightKind kind, BlockState state, BlockPos pos, Vec3 point) {
		if (kind == LightKind.DOME) {
			BlockPos sealer = DomeFields.get(level).sealerOf(pos);
			if (sealer != null)
				return sealer;
			BlockPos nearest = null;
			double best = Double.MAX_VALUE;
			for (Dome dome : DomeFields.get(level).domes()) {
				// Donde se juntan dos domos, el golpe es del que tiene mas cerca su superficie.
				double distance = Math.abs(Math.sqrt(dome.center().distToCenterSqr(point)) - dome.radius());
				if (distance < best && distance < 2) {
					best = distance;
					nearest = dome.center();
				}
			}
			return nearest;
		}
		Direction facing = state.getValue(DirectionalBlock.FACING);
		BlockPos.MutableBlockPos at = pos.mutable();
		for (int i = 0; i <= ForerunnerConfig.MAX_SUPPORTED_LIGHT_LENGTH; i++) {
			if (state.is(kind.emitter(true)))
				return at.immutable();
			if (!level.isLoaded(at.move(facing.getOpposite())))
				return null;
			state = level.getBlockState(at);
			if (!state.is(kind.light()) && !state.is(kind.emitter(true)) || state.getValue(DirectionalBlock.FACING) != facing)
				return null;
		}
		return null;
	}

	/** Los emisores que comparten el dano con ese, incluido el mismo. */
	static List<BlockPos> groupOf(ServerLevel level, LightKind kind, BlockPos emitter) {
		return kind == LightKind.DOME || kind == LightKind.LIFT ? List.of(emitter) : EmitterGroup.group(level, emitter, kind.emitter(true), kind.emitter(false));
	}

	/** El dano del grupo de ese emisor. Si han cambiado los emisores que se tocan, junta el que llevaba cada parte. */
	private Shield shield(ServerLevel level, LightKind kind, BlockPos emitter) {
		List<BlockPos> emitters = groupOf(level, kind, emitter);
		Shield known = byEmitter.get(emitter);
		if (known != null && known.emitters.size() == emitters.size() && known.emitters.containsAll(emitters))
			return known;
		Shield shield = new Shield(emitters);
		Set<Shield> parts = new HashSet<>();
		for (BlockPos pos : emitters) {
			Shield part = byEmitter.get(pos);
			if (part != null && parts.add(part)) {
				shield.damage = Math.max(shield.damage, part.damage);
				shield.lastHit = Math.max(shield.lastHit, part.lastHit);
			}
		}
		add(shield);
		return shield;
	}

	private void add(Shield shield) {
		for (BlockPos pos : shield.emitters) {
			Shield old = byEmitter.put(pos, shield);
			if (old != null && old != shield)
				old.emitters.remove(pos);
		}
	}

	private Set<Shield> all() {
		return new HashSet<>(byEmitter.values());
	}

	private void forget(Shield shield) {
		for (BlockPos pos : shield.emitters)
			byEmitter.remove(pos, shield);
	}

	void tick(ServerLevel level) {
		if (byEmitter.isEmpty())
			return;
		long now = level.getGameTime();
		for (Shield shield : all()) {
			boolean repeat = Math.floorMod(now - shield.lastHit, REPEAT_TICKS) == 0;
			if (repeat)
				prune(level, shield);
			if (shield.emitters.isEmpty())
				continue;
			if (shield.isOverloaded()) {
				// Con el emisor sin cargar se espera: se encendera cuando alguien vuelva.
				if (now >= shield.until && shield.emitters.stream().allMatch(level::isLoaded)) {
					forget(shield);
					setDirty();
					update(level, shield);
					shield.until = -1;
					shield.damage = 0;
					sendStress(level, shield);
				} else if (repeat) {
					sendStress(level, shield);
				}
			} else if (now - shield.lastHit >= ForerunnerConfig.get(ForerunnerConfig.Value.HEAL_SECONDS) * 20L) {
				forget(shield);
				shield.damage = 0;
				sendStress(level, shield);
			} else if (repeat) {
				sendStress(level, shield);
			}
		}
	}

	/** Olvida los emisores que ya no estan: si se rompen y se vuelven a poner, son nuevos. */
	private void prune(ServerLevel level, Shield shield) {
		List<BlockPos> gone = new ArrayList<>();
		for (BlockPos pos : shield.emitters) {
			if (level.isLoaded(pos) && LightKind.ofEmitter(level.getBlockState(pos)) == null)
				gone.add(pos);
		}
		if (gone.isEmpty())
			return;
		for (BlockPos pos : gone) {
			shield.emitters.remove(pos);
			byEmitter.remove(pos, shield);
		}
		if (shield.isOverloaded())
			setDirty();
	}

	/** Enciende o apaga los emisores segun les toque ahora, con su sonido y su animacion de siempre. */
	private static void update(ServerLevel level, Shield shield) {
		Set<BlockPos> done = new HashSet<>();
		for (BlockPos pos : List.copyOf(shield.emitters)) {
			if (done.contains(pos))
				continue;
			BlockState state = level.getBlockState(pos);
			LightKind kind = LightKind.ofEmitter(state);
			if (kind == LightKind.DOME) {
				DomeEmitterBlock.checkSignal(state, level, pos);
			} else if (kind == LightKind.LIFT) {
				LiftBlock.checkSignal(state, level, pos);
			} else if (kind != null) {
				EmitterGroup.refresh(level, pos, kind.emitter(true), kind.emitter(false));
				done.addAll(EmitterGroup.group(level, pos, kind.emitter(true), kind.emitter(false)));
			}
		}
	}

	private static void sendStress(ServerLevel level, Shield shield) {
		if (shield.emitters.isEmpty())
			return;
		BlockPos first = shield.emitters.iterator().next();
		LightKind kind = LightKind.ofEmitter(level.getBlockState(first));
		int health = kind == null ? 0 : kind.health();
		float stress = shield.isOverloaded() ? LightStressPayload.OVERLOADED : health == 0 ? 0 : Math.min(1, shield.damage / health);
		send(level, Vec3.atCenterOf(first), STRESS_RANGE, new LightStressPayload(List.copyOf(shield.emitters), stress));
	}

	private static void send(ServerLevel level, Vec3 point, double range, CustomPacketPayload payload) {
		for (ServerPlayer player : PlayerLookup.around(level, point, range))
			ServerPlayNetworking.send(player, payload);
	}
}
