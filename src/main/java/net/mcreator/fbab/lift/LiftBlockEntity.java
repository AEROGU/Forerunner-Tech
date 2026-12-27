package net.mcreator.fbab.lift;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Elevador gravitatorio: atrae hacia su centro a quien toca el haz, lo sube y, al llegar arriba, lo
 * lanza hacia donde mira para dejarlo unos bloques mas alla.
 *
 * El movimiento lo decide quien manda sobre cada entidad: el cliente de cada jugador sobre el suyo
 * y el servidor sobre las criaturas. Asi no hay tirones ni correcciones por el retraso de la red.
 */
public class LiftBlockEntity extends BlockEntity {
	public static final int MIN_HEIGHT = 2, MAX_HEIGHT = 64, DEFAULT_HEIGHT = 10;
	public static final int MIN_FORWARD = 1, MAX_FORWARD = 5, DEFAULT_FORWARD = 2;

	/** Radio del haz, y a que distancia del centro atrapa a alguien del ancho de un jugador. */
	public static final double BEAM_RADIUS = 0.72;
	private static final double GRAB_RADIUS = 0.75;
	/** Velocidades, en bloques por tick. */
	private static final double RISE = 0.55, PULL = 0.35, HOP = 0.36;
	/** Lo que tarda ese salto en volver a la altura de la que salio. */
	private static final int HOP_TICKS = 9;
	private static final int SCAN_INTERVAL = 10;

	private int height = DEFAULT_HEIGHT, forward = DEFAULT_FORWARD;
	/** Bloques libres sobre la base, como mucho hasta donde llega el haz. */
	private double clearance;
	private long nextScan;
	private final Set<LivingEntity> riders = new HashSet<>();
	private final Map<LivingEntity, Flight> flights = new HashMap<>();

	private static final class Flight {
		final double x, z;
		int left = HOP_TICKS;

		Flight(double x, double z) {
			this.x = x;
			this.z = z;
		}
	}

	public LiftBlockEntity(BlockPos pos, BlockState state) {
		super(LiftContent.LIFT_ENTITY, pos, state);
	}

	public int height() {
		return height;
	}

	public int forward() {
		return forward;
	}

	public boolean isActive() {
		return !getBlockState().getValue(LiftBlock.POWERED);
	}

	/** Hasta donde se ve el haz: algo por encima de la salida, o hasta el techo. */
	public double beamLength() {
		return Math.min(height + 1.8, clearance);
	}

	public boolean isRiding(LivingEntity entity) {
		return riders.contains(entity);
	}

	void configure(int newHeight, int newForward) {
		int h = Math.clamp(newHeight, MIN_HEIGHT, MAX_HEIGHT), f = Math.clamp(newForward, MIN_FORWARD, MAX_FORWARD);
		if (h == height && f == forward)
			return;
		height = h;
		forward = f;
		nextScan = 0;
		setChanged();
		if (level != null)
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
	}

	/** Mira de vez en cuando si algun bloque tapa el haz. */
	public void scan(Level level) {
		if (level.getGameTime() < nextScan && nextScan - level.getGameTime() <= SCAN_INTERVAL)
			return;
		nextScan = level.getGameTime() + SCAN_INTERVAL;
		int most = height + 3;
		clearance = most;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int up = 1; up < most; up++) {
			pos.setWithOffset(worldPosition, 0, up, 0);
			VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
			if (shape.isEmpty())
				continue;
			for (AABB box : shape.toAabbs()) {
				if (box.maxX > 0.25 && box.minX < 0.75 && box.maxZ > 0.25 && box.minZ < 0.75)
					clearance = Math.min(clearance, up + box.minY);
			}
			if (clearance < most)
				return;
		}
	}

	void tick(Level level) {
		scan(level);
		fly(level);
		if (!isActive()) {
			riders.clear();
			return;
		}
		double x = worldPosition.getX() + 0.5, z = worldPosition.getZ() + 0.5;
		AABB beam = new AABB(x - 1.5, worldPosition.getY(), z - 1.5, x + 1.5, worldPosition.getY() + beamLength(), z + 1.5);
		Set<LivingEntity> inside = new HashSet<>();
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, beam, LiftBlockEntity::canRide)) {
			double exit = exitFor(entity), distance = Math.hypot(x - entity.getX(), z - entity.getZ());
			if (exit < worldPosition.getY() + 1 || distance > GRAB_RADIUS + entity.getBbWidth() / 4 || entity.getY() > exit + 0.5 || entity.getY() < worldPosition.getY() - 0.5)
				continue;
			// Caer dentro del haz tampoco hace dano.
			entity.resetFallDistance();
			if (entity instanceof ServerPlayer player)
				player.connection.resetFlyingTicks();
			if (flights.containsKey(entity))
				continue;
			inside.add(entity);
			if (!riders.contains(entity))
				play(level, entity, LiftContent.RIDE);
			if (entity.isLocalInstanceAuthoritative())
				carry(level, entity, x, z, exit, distance);
		}
		if (!level.isClientSide()) {
			// A los jugadores los lanza su cliente: aqui solo se ve que ya salieron por arriba.
			for (LivingEntity entity : riders) {
				if (!inside.contains(entity) && !entity.isLocalInstanceAuthoritative() && entity.getY() > exitFor(entity) - 0.5)
					play(level, entity, LiftContent.LAUNCH);
			}
		}
		riders.clear();
		riders.addAll(inside);
	}

	private static boolean canRide(LivingEntity entity) {
		return entity.isAlive() && !entity.isSpectator() && !entity.isPassenger() && !(entity instanceof Player player && player.getAbilities().flying);
	}

	/** Altura a la que deben llegar los pies: la elegida, o la que permita el techo. */
	private double exitFor(LivingEntity entity) {
		double free = clearance >= height + 3 ? height : Math.min(height, clearance - entity.getBbHeight() - 0.1);
		return worldPosition.getY() + free;
	}

	private void carry(Level level, LivingEntity entity, double x, double z, double exit, double distance) {
		double left = exit + 0.05 - entity.getY();
		if (left <= 0) {
			launch(level, entity);
			return;
		}
		// Primero al centro y luego arriba: cuanto mas lejos del centro, mas despacio sube.
		double centered = Math.clamp(1.2 - distance / 0.7, 0.12, 1);
		double pull = distance < 1e-3 ? 0 : Math.min(PULL, distance * PULL) / distance;
		double up = Math.min(left + 0.01, Mth.lerp(0.3, entity.getDeltaMovement().y, RISE * centered));
		entity.setDeltaMovement((x - entity.getX()) * pull, up, (z - entity.getZ()) * pull);
	}

	private void launch(Level level, LivingEntity entity) {
		LivingEntity pilot = entity.getControllingPassenger() == null ? entity : entity.getControllingPassenger();
		Vec3 look = Vec3.directionFromRotation(0, pilot.getYHeadRot());
		// Algo mas de un bloque: justo a uno volveria a tocar el haz.
		double step = (forward + 0.15) / HOP_TICKS;
		Flight flight = new Flight(look.x * step, look.z * step);
		flights.put(entity, flight);
		entity.setDeltaMovement(flight.x, HOP, flight.z);
		play(level, entity, LiftContent.LAUNCH);
	}

	/** Lleva a los lanzados justo a la distancia elegida, sin que la frene el aire. */
	private void fly(Level level) {
		for (Iterator<Map.Entry<LivingEntity, Flight>> it = flights.entrySet().iterator(); it.hasNext();) {
			Map.Entry<LivingEntity, Flight> entry = it.next();
			LivingEntity entity = entry.getKey();
			Flight flight = entry.getValue();
			flight.left--;
			if (entity.isRemoved() || entity.level() != level || flight.left <= 0 || entity.horizontalCollision) {
				it.remove();
				entity.setDeltaMovement(0, entity.getDeltaMovement().y, 0);
				continue;
			}
			entity.setDeltaMovement(flight.x, entity.getDeltaMovement().y, flight.z);
		}
	}

	/** Lo oyen todos, y quien viaja lo oye desde su propio cliente, sin esperar al servidor. */
	private static void play(Level level, LivingEntity entity, SoundEvent sound) {
		level.playSound(entity instanceof Player player ? player : null, entity.getX(), entity.getY(), entity.getZ(), sound, SoundSource.BLOCKS, 0.8f, 1);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		height = Math.clamp(input.getIntOr("height", DEFAULT_HEIGHT), MIN_HEIGHT, MAX_HEIGHT);
		forward = Math.clamp(input.getIntOr("forward", DEFAULT_FORWARD), MIN_FORWARD, MAX_FORWARD);
		nextScan = 0;
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putInt("height", height);
		output.putInt("forward", forward);
	}

	@Override
	public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
		return saveCustomOnly(registries);
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}
}
