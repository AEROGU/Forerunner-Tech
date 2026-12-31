package net.mcreator.fbab.shield;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import net.mcreator.fbab.config.ForerunnerConfig;

/**
 * El dano de una explosion a las luces que tiene cerca. Cada luz lo recibe una sola vez, en su
 * punto mas cercano que no tape un bloque solido, por muchos bloques suyos que alcance.
 *
 * Crece con el cuadrado de la potencia: pegados a la luz, un creeper (3) hace 22, la TNT (4) 40 y
 * un cristal del End (6) 90. Pegados al emisor cuentan como un golpe directo.
 */
public record LightBlast(BlockHitResult hit, float damage, boolean direct) {
	private static final float PER_POWER = 2.5f;
	/** Alcanza el doble de su potencia, como a los seres vivos, pero sin pasarse con las de otros mods. */
	private static final float MAX_REACH = 32;
	/** Puntos que se comprueban como mucho por explosion. */
	private static final int MAX_CHECKS = 256;
	/** Hasta que distancia de un emisor cuenta como pegada a el. */
	private static final double CONTACT = 1.5;

	private record Target(BlockPos pos, BlockState state, LightKind kind, Vec3 point, double distance, boolean direct) {
		/** Lo que le importa a su luz, para quedarse con el peor sitio en que la alcanza. */
		float weight(float reach) {
			return near(reach) * (direct ? LightShields.weakness(kind) : 1);
		}

		float near(float reach) {
			return (float) (1 - Math.max(0, distance - 1) / reach);
		}
	}

	/** Las luces que alcanzaria. Se mira antes de que la explosion rompa los bloques que las protegen. */
	public static List<LightBlast> find(ServerLevel level, Vec3 center, float power) {
		float scale = ForerunnerConfig.get(ForerunnerConfig.Value.EXPLOSION_DAMAGE) / 100f, reach = Math.min(MAX_REACH, power * 2);
		if (!(scale > 0) || !(reach > 0))
			return List.of();
		List<Target> targets = targets(level, center, reach);
		if (targets.isEmpty())
			return List.of();
		targets.sort(Comparator.<Target>comparingDouble(target -> -target.weight(reach)).thenComparingDouble(Target::distance));
		List<LightBlast> blasts = new ArrayList<>();
		Set<BlockPos> done = new HashSet<>();
		int checks = 0;
		for (Target target : targets) {
			BlockPos emitter = target.direct ? target.pos : LightShields.emitterOf(level, target.kind, target.state, target.pos, target.point);
			if (emitter == null || done.contains(emitter))
				continue;
			if (checks++ >= MAX_CHECKS)
				break;
			if (!isOpen(level, center, target))
				continue;
			done.addAll(LightShields.groupOf(level, target.kind, emitter));
			blasts.add(new LightBlast(new BlockHitResult(target.point, side(level, center, target), target.pos, false), PER_POWER * power * power * target.near(reach) * scale, target.direct));
		}
		return blasts;
	}

	private static List<Target> targets(ServerLevel level, Vec3 center, float reach) {
		List<Target> targets = new ArrayList<>();
		AABB area = AABB.ofSize(center, reach * 2, reach * 2, reach * 2);
		BlockPos from = BlockPos.containing(area.minX, area.minY, area.minZ), to = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int cx = from.getX() >> 4; cx <= to.getX() >> 4; cx++) {
			for (int cz = from.getZ() >> 4; cz <= to.getZ() >> 4; cz++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
				if (chunk == null)
					continue;
				for (int cy = Math.max(from.getY() >> 4, level.getMinSection()); cy <= Math.min(to.getY() >> 4, (level.getMaxSection() - 1)); cy++) {
					LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(cy));
					// Casi ninguna seccion tiene luces: se descarta entera sin recorrerla.
					if (section.hasOnlyAir() || !section.maybeHas(LightKind::isTarget))
						continue;
					int x0 = Math.max(from.getX(), cx << 4), x1 = Math.min(to.getX(), (cx << 4) + 15), y0 = Math.max(from.getY(), cy << 4), y1 = Math.min(to.getY(), (cy << 4) + 15), z0 = Math.max(from.getZ(), cz << 4), z1 = Math.min(to.getZ(), (cz << 4) + 15);
					for (int y = y0; y <= y1; y++) {
						for (int z = z0; z <= z1; z++) {
							for (int x = x0; x <= x1; x++) {
								BlockState state = section.getBlockState(SectionPos.sectionRelative(x), SectionPos.sectionRelative(y), SectionPos.sectionRelative(z));
								if (!LightKind.isTarget(state))
									continue;
								pos.set(x, y, z);
								LightKind emitter = LightKind.ofEmitter(state), light = LightKind.struck(state);
								if (emitter != null)
									add(targets, center, CONTACT, pos, state, emitter, LightKind.body(level, emitter, state, pos), true);
								if (light != null)
									add(targets, center, reach, pos, state, light, state.getShape(level, pos).bounds().move(pos), false);
							}
						}
					}
				}
			}
		}
		return targets;
	}

	private static void add(List<Target> targets, Vec3 center, double reach, BlockPos pos, BlockState state, LightKind kind, AABB box, boolean direct) {
		Vec3 point = new Vec3(Math.clamp(center.x, box.minX, box.maxX), Math.clamp(center.y, box.minY, box.maxY), Math.clamp(center.z, box.minZ, box.maxZ));
		double distance = point.distanceTo(center);
		if (distance <= reach)
			targets.add(new Target(pos.immutable(), state, kind, point, distance, direct));
	}

	private static boolean isOpen(ServerLevel level, Vec3 center, Target target) {
		BlockHitResult hit = level.clip(new ClipContext(center, target.point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
		return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(target.pos);
	}

	/** La cara por la que le llega, para dibujar la onda: la que mas mira a la explosion y no toca mas luz. */
	private static Direction side(ServerLevel level, Vec3 center, Target target) {
		Vec3 way = center.subtract(Vec3.atCenterOf(target.pos));
		Direction best = Direction.UP;
		double most = Double.NEGATIVE_INFINITY;
		for (Direction side : Direction.values()) {
			double facing = way.dot(Vec3.atLowerCornerOf(side.getNormal()));
			if (facing > most && !level.getBlockState(target.pos.relative(side)).is(target.kind.light())) {
				most = facing;
				best = side;
			}
		}
		return best;
	}

	/** Se aplica despues de la explosion, para que la luz proteja de ella lo que tiene detras. */
	public void apply(ServerLevel level) {
		LightShields.get(level).hit(level, hit, damage, direct);
	}
}
