package net.mcreator.fbab.lift;

import org.jetbrains.annotations.Nullable;
import net.minecraft.world.level.chunk.LevelChunk;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.mcreator.fbab.config.ForerunnerConfig;

/**
 * Elevador gravitatorio: atrae hacia su centro a quien toca el haz, lo sube y, al llegar arriba, lo
 * lanza hacia donde mira para dejarlo unos bloques mas alla, o hacia el lado libre mas cercano si ahi
 * hay algo en medio. Un jugador puede salir antes, en
 * cualquier piso, si pulsa saltar.
 *
 * El movimiento lo decide quien manda sobre cada entidad: el cliente de cada jugador sobre el suyo
 * y el servidor sobre las criaturas. Asi no hay tirones ni correcciones por el retraso de la red.
 *
 * Los objetos sueltos suben igual y salen hacia donde los tiraron. Los proyectiles que cruzan el
 * haz solo se desvian un poco hacia arriba, menos los que van directos a la base, que es su punto
 * debil. De unos y otros se encarga el servidor.
 *
 * Colgado de un techo hace lo mismo, pero su haz baja hasta el primer bloque que encuentre y siempre
 * sube hasta la base. Si lo derriban a golpes y sigue teniendo senal, el de suelo frena a quien
 * caiga encima; sin senal, o colgado, no.
 */
public class LiftBlockEntity extends BlockEntity {
	public static final int MIN_HEIGHT = 2, MAX_HEIGHT = 64, DEFAULT_HEIGHT = 10;
	public static final int MIN_FORWARD = 1, MAX_FORWARD = 5, DEFAULT_FORWARD = 2;
	/** Velocidad a la que se sube, en bloques por segundo. */
	public static final int MIN_SPEED = 1, MAX_SPEED = ForerunnerConfig.MAX_LIFT_SPEED, DEFAULT_SPEED = 7;

	/** Radio del haz, y a que distancia del centro atrapa a alguien del ancho de un jugador. */
	public static final double BEAM_RADIUS = 0.72;
	private static final double GRAB_RADIUS = 0.75;
	/** Velocidades, en bloques por tick. */
	private static final double PULL = 0.35, HOP = 0.36;
	/** Lo que se baja, como mucho, mientras se esta en el borde del haz y todavia no en el centro. */
	private static final double SINK = 0.35;
	/** Parte de la diferencia que se gana en cada tick hasta alcanzar la velocidad de subida. */
	private static final double GAIN = 0.3;
	/** Lo que tarda ese salto en volver a la altura de la que salio. */
	private static final int HOP_TICKS = 9;
	private static final int SCAN_INTERVAL = 10;
	/** Al salir antes de llegar arriba: salto minimo si el techo esta cerca, y cuanto se sube o se baja para caber por el piso. */
	private static final double FLAT_HOP = 0.1, FIT_STEP = 0.25, FIT_RANGE = 1.8;
	/** Lo que debe tener libre delante para salir del haz. */
	private static final double WAY_OUT = 1.1;
	/** Si no se cabe por donde se mira: cada cuantos grados se prueba, y hasta cuanto mas abajo debe haber suelo para preferir ese lado. */
	private static final int TURN_STEP = 15;
	private static final double LANDING_DROP = 3;
	/** Cada cuantos ticks, como mucho, se buscan otros lados mientras se sube queriendo salir, y cada cuanta altura. */
	private static final int TURN_TICKS = 3;
	private static final double TURN_FIT_STEP = 0.5;
	/** Salto de un objeto, que cae mas despacio, para volver a la misma altura en el mismo tiempo. */
	private static final double ITEM_HOP = 0.2;
	/** Lo que sube un proyectil que cruza el haz por el centro, por cada bloque que avanza: unos 14 grados. */
	private static final double DEFLECTION = 0.25;
	/** Lo que puede avanzar en un tick el proyectil mas rapido que se tiene en cuenta. */
	private static final double FASTEST = 6;
	/** Ticks que se adelanta el vuelo de un proyectil para saber si va a la base. */
	private static final int AIM_TICKS = 60;
	/** En los haces largos de techo acelera a partir de estos bloques, tanto por bloque, hasta este extra. */
	private static final double SPEED_UP_AFTER = 8, SPEED_UP = 0.029, MOST_EXTRA = 0.9;
	/** Lo que separa la cabeza de la base del techo al salir. */
	private static final double HANGING_GAP = 0.1;
	/** Freno de emergencia: desde que altura, a que velocidad se llega al suelo y cuanto mas por cada bloque que falta. */
	private static final double BRAKE_REACH = 9, LANDING_SPEED = 0.2, SPEED_PER_BLOCK = 0.3;
	/** Caida a partir de la que se nota el freno. Menos no hace dano. */
	private static final double HARD_FALL = 3;
	private static final int CUSHION_EVENT = 1;
	/** Ticks entre los sonidos de objetos, para que tirar muchos no haga ruido. */
	private static final int ITEM_SOUND_TICKS = 6;

	private int height = DEFAULT_HEIGHT, forward = DEFAULT_FORWARD, speed = DEFAULT_SPEED;
	/** La velocidad que impone el servidor a todos los elevadores, o 0 si cada uno tiene la suya. El cliente solo sabe la que le manda. */
	private int fixedSpeed;
	/** Bloques libres sobre la base, como mucho hasta donde llega el haz. */
	private double clearance;
	private long nextScan;
	/** Colgado: el elevador de suelo en el que acaba el haz, si lo hay. */
	@Nullable
	private BlockPos below;
	/** Tick en el que freno la ultima caida. */
	private long cushioned = Long.MIN_VALUE / 2;
	private final Set<Entity> riders = new HashSet<>();
	/** A que velocidad sube ahora cada uno, en bloques por tick. */
	private final Map<Entity, Double> rising = new HashMap<>();
	private final Map<Entity, Flight> flights = new HashMap<>();
	/** Hacia donde tiraron cada objeto que esta subiendo. */
	private final Map<Entity, Vec3> thrown = new HashMap<>();
	/** Hacia donde salio lo ultimo que subio, para los objetos que caen a plomo. */
	private Vec3 lastWay = new Vec3(0, 0, 1);
	private long nextItemSound;
	/** Jugadores que ya han soltado saltar dentro del haz: entrar saltando no cuenta como querer salir. */
	private final Set<LivingEntity> canLeave = new HashSet<>();
	/** Jugadores que ya han pedido salir y esperan a tener por donde. */
	private final Set<LivingEntity> leaving = new HashSet<>();

	private static final class Flight {
		final double x, z, hop;
		/** Altura de los pies desde la que se lanza. */
		final double from;
		boolean launched;
		int left = HOP_TICKS, wait = 12;

		Flight(double x, double z, double hop, double from) {
			this.x = x;
			this.z = z;
			this.hop = hop;
			this.from = from;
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

	/** Bloques por segundo a los que sube: los que impone el servidor o, si no, los elegidos en su interfaz. */
	public int speed() {
		return fixedSpeed > 0 ? fixedSpeed : speed;
	}

	/** Si la velocidad la impone el servidor y no se puede elegir. */
	public boolean isSpeedFixed() {
		return fixedSpeed > 0;
	}

	public boolean isActive() {
		return getBlockState().getValue(LiftBlock.POWERED);
	}

	public boolean isHanging() {
		return getBlockState().getValue(LiftBlock.HANGING);
	}

	/** Si, aunque lo hayan derribado, frena a quien caiga encima. */
	public boolean isReserve() {
		return getBlockState().getValue(LiftBlock.RESERVE);
	}

	/** Tick en el que freno la ultima caida, para dibujarlo. */
	public long cushioned() {
		return cushioned;
	}

	/** Largo del haz: algo mas que hasta la salida, o hasta el techo. Colgado, hasta el suelo. */
	public double beamLength() {
		return isHanging() ? Math.max(0, beamTop() - beamBottom()) : Math.min(height + 1.8, clearance);
	}

	public double beamTop() {
		return worldPosition.getY() + (isHanging() ? 0.75 : beamLength());
	}

	public double beamBottom() {
		if (!isHanging())
			return worldPosition.getY();
		double bottom = beamTop() - clearance;
		// Si abajo hay uno de suelo encendido, manda el: este solo llega hasta donde acaba su haz.
		return below != null && level != null && level.getBlockEntity(below) instanceof LiftBlockEntity lift && !lift.isHanging() && lift.isActive() ? Math.clamp(lift.beamTop(), bottom, beamTop()) : bottom;
	}

	public boolean isRiding(LivingEntity entity) {
		return riders.contains(entity);
	}

	void configure(int newHeight, int newForward, int newSpeed) {
		int h = Math.clamp(newHeight, MIN_HEIGHT, MAX_HEIGHT), f = Math.clamp(newForward, MIN_FORWARD, MAX_FORWARD);
		// Con la velocidad impuesta da igual lo que pida el cliente: se conserva la que tenia.
		int s = ForerunnerConfig.liftSpeed() > 0 ? speed : Math.clamp(newSpeed, MIN_SPEED, MAX_SPEED);
		if (h == height && f == forward && s == speed)
			return;
		height = h;
		forward = f;
		speed = s;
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
		if (isHanging()) {
			scanDown(level);
			return;
		}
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

	private void scanDown(Level level) {
		LevelChunk chunk = level.getChunkAt(worldPosition);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		double bottom = level.getMinBuildHeight();
		below = null;
		for (int y = worldPosition.getY() - 1; y >= level.getMinBuildHeight(); y--) {
			// Las secciones vacias se saltan enteras.
			if (chunk.getSection(level.getSectionIndex(y)).hasOnlyAir()) {
				y &= ~15;
				continue;
			}
			BlockState state = chunk.getBlockState(pos.set(worldPosition.getX(), y, worldPosition.getZ()));
			double top = 0;
			for (AABB box : state.getCollisionShape(level, pos).toAabbs()) {
				if (box.maxX > 0.25 && box.minX < 0.75 && box.maxZ > 0.25 && box.minZ < 0.75)
					top = Math.max(top, box.maxY);
			}
			if (top > 0) {
				bottom = y + top;
				if (state.getBlock() instanceof LiftBlock)
					below = pos.immutable();
				break;
			}
		}
		clearance = worldPosition.getY() + 0.75 - bottom;
	}

	void tick(Level level) {
		if (!level.isClientSide() && fixedSpeed != ForerunnerConfig.liftSpeed()) {
			fixedSpeed = ForerunnerConfig.liftSpeed();
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
		}
		scan(level);
		fly(level);
		if (isReserve())
			brake(level);
		if (!isActive()) {
			riders.clear();
			rising.clear();
			thrown.clear();
			canLeave.clear();
			leaving.clear();
			return;
		}
		double x = worldPosition.getX() + 0.5, z = worldPosition.getZ() + 0.5, bottom = beamBottom();
		boolean hanging = isHanging();
		AABB beam = new AABB(x - 1.5, bottom, z - 1.5, x + 1.5, beamTop(), z + 1.5);
		if (!level.isClientSide())
			deflect(level, x, z);
		Set<Entity> inside = new HashSet<>();
		for (Entity entity : level.getEntitiesOfClass(Entity.class, beam, LiftBlockEntity::canRide)) {
			double exit = exitFor(entity), distance = Math.hypot(x - entity.getX(), z - entity.getZ());
			if (exit < bottom + (hanging ? 0.3 : 1) || distance > GRAB_RADIUS + entity.getBbWidth() / 4 || entity.getY() > exit + 0.5 || entity.getY() < bottom - 0.5)
				continue;
			// Caer dentro del haz tampoco hace dano.
			entity.resetFallDistance();
			if (entity instanceof ServerPlayer player)
				player.connection.aboveGroundTickCount = 0;
			if (flights.containsKey(entity))
				continue;
			inside.add(entity);
			if (!riders.contains(entity)) {
				play(level, entity, LiftContent.RIDE);
				canLeave.remove(entity);
				leaving.remove(entity);
				if (entity instanceof ItemEntity item)
					thrown.put(item, wayOf(item));
			}
			if (isOurs(entity))
				carry(level, entity, x, z, exit, distance);
		}
		if (!level.isClientSide()) {
			// A los jugadores los lanza su cliente: aqui solo se ve que ya no estan en el haz.
			for (Entity entity : riders) {
				if (!inside.contains(entity) && !isOurs(entity) && canRide(entity) && entity.level() == level)
					play(level, entity, LiftContent.LAUNCH);
			}
		}
		riders.clear();
		riders.addAll(inside);
		rising.keySet().retainAll(inside);
		canLeave.retainAll(inside);
		leaving.retainAll(inside);
		thrown.keySet().retainAll(inside);
	}

	/**
	 * Tuerce hacia arriba los proyectiles que van a cruzar el haz en su proximo paso, en proporcion
	 * a lo que recorren dentro. Se mira el paso entero porque los rapidos lo cruzan de un salto, y
	 * no se les da velocidad: hacen el mismo dano.
	 */
	private void deflect(Level level, double x, double z) {
		double bottom = beamBottom(), top = beamTop();
		for (Projectile projectile : level.getEntitiesOfClass(Projectile.class, new AABB(x, bottom, z, x, top, z).inflate(FASTEST), other -> other.isAlive() && !other.noPhysics)) {
			Vec3 step = projectile.getDeltaMovement();
			double speed = step.length(), inside = crossing(projectile.position(), step, x, z, bottom, top) * speed;
			if (inside < 1e-3 || isAimedAtBase(projectile, step))
				continue;
			Vec3 bent = step.add(0, speed * DEFLECTION * Math.min(1, inside / (2 * BEAM_RADIUS)), 0);
			projectile.setDeltaMovement(bent.length() > speed ? bent.normalize().scale(speed) : bent);
			projectile.hasImpulse = true;
		}
	}

	/** Si, sin desviarlo, acabaria dando en la base. */
	private boolean isAimedAtBase(Projectile projectile, Vec3 step) {
		AABB base = getBlockState().getShape(level, worldPosition).bounds().move(worldPosition);
		Vec3 at = projectile.position();
		double gravity = projectile.getGravity();
		for (int i = 0; i < AIM_TICKS && (at.y >= base.minY || step.y > 0); i++) {
			Vec3 next = at.add(step);
			if (base.contains(at) || base.clip(at, next).isPresent())
				return true;
			at = next;
			step = step.add(0, -gravity, 0);
		}
		return false;
	}

	/** Que parte de ese paso, de 0 a 1, cae dentro del haz. */
	private static double crossing(Vec3 from, Vec3 step, double x, double z, double bottom, double top) {
		double enter = 0, leave = 1, dx = from.x - x, dz = from.z - z;
		double a = step.x * step.x + step.z * step.z, b = dx * step.x + dz * step.z, c = dx * dx + dz * dz - BEAM_RADIUS * BEAM_RADIUS;
		if (a < 1e-9) {
			if (c > 0)
				return 0;
		} else {
			double root = b * b - a * c;
			if (root <= 0)
				return 0;
			enter = Math.max(enter, (-b - Math.sqrt(root)) / a);
			leave = Math.min(leave, (-b + Math.sqrt(root)) / a);
		}
		if (Math.abs(step.y) < 1e-9) {
			if (from.y < bottom || from.y > top)
				return 0;
		} else {
			double low = (bottom - from.y) / step.y, high = (top - from.y) / step.y;
			enter = Math.max(enter, Math.min(low, high));
			leave = Math.min(leave, Math.max(low, high));
		}
		return Math.max(0, leave - enter);
	}

	/** Hacia donde saldra un objeto: hacia donde lo tiraron o, si cae a plomo, hacia donde mira quien lo solto. */
	private Vec3 wayOf(ItemEntity item) {
		Vec3 way = item.getDeltaMovement().multiply(1, 0, 1);
		if (way.length() > 0.03)
			return way.normalize();
		return item.getOwner() instanceof LivingEntity owner && owner.distanceToSqr(item) < 64 ? Vec3.directionFromRotation(0, owner.getYHeadRot()) : lastWay;
	}

	/** Si se mueve desde este lado: cada jugador, y lo que monta, desde su propio cliente; lo demas, desde el servidor. */
	private static boolean isOurs(Entity entity) {
		Player player = entity instanceof Player self ? self : entity.getControllingPassenger() instanceof Player rider ? rider : null;
		return player != null ? player.isLocalPlayer() : !entity.level().isClientSide();
	}

	private static boolean canRide(Entity entity) {
		if (entity instanceof ItemEntity)
			return entity.isAlive() && !entity.level().isClientSide();
		return entity instanceof LivingEntity && entity.isAlive() && !entity.isSpectator() && !entity.isPassenger() && !(entity instanceof Player player && player.getAbilities().flying);
	}

	/** Altura a la que deben llegar los pies: la elegida, o la que permita el techo. */
	private double exitFor(Entity entity) {
		if (isHanging())
			return beamTop() - entity.getBbHeight() - HANGING_GAP;
		double free = clearance >= height + 3 ? height : Math.min(height, clearance - entity.getBbHeight() - 0.1);
		return worldPosition.getY() + free;
	}

	private void carry(Level level, Entity entity, double x, double z, double exit, double distance) {
		double left = exit + 0.05 - entity.getY();
		if (left <= 0) {
			launch(level, entity, isHanging() ? FLAT_HOP : entity instanceof ItemEntity ? ITEM_HOP : HOP, 0, wayFor(level, entity));
			return;
		}
		// Si ahora mismo no cabe por ningun lado, sigue subiendo y sale en cuanto pueda.
		if (wantsToLeave(entity) && leave(level, entity))
			return;
		// Primero al centro y luego arriba: cuanto mas lejos del centro, mas despacio sube.
		double centered = Math.clamp(1.2 - distance / 0.7, 0.12, 1);
		double pull = distance < 1e-3 ? 0 : Math.min(PULL, distance * PULL) / distance;
		double part = 1.5 * centered - 0.5, wanted = part < 0 ? part * SINK : part * riseSpeed(entity, left);
		// Se recuerda la velocidad en vez de leersela: la gravedad ya se la ha cambiado.
		double reached = Mth.lerp(GAIN, rising.getOrDefault(entity, entity.getDeltaMovement().y), wanted), up = Math.min(left + 0.01, reached);
		rising.put(entity, reached);
		move(entity, (x - entity.getX()) * pull, up, (z - entity.getZ()) * pull);
	}

	/** En bloques por tick. Los de techo aceleran en los haces largos, pero nunca por encima de lo que impone el servidor ni del maximo. */
	private double riseSpeed(Entity entity, double left) {
		double rise = speed() / 20.0;
		if (!isHanging() || isSpeedFixed())
			return rise;
		return Math.min(MAX_SPEED / 20.0, rise + Math.clamp((Math.min(entity.getY() - beamBottom(), left) - SPEED_UP_AFTER) * SPEED_UP, 0, MOST_EXTRA));
	}

	/** Derribado pero con senal: frena a quien cae encima o a un bloque, para que no se haga dano. */
	private void brake(Level level) {
		double floor = worldPosition.getY();
		for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, new AABB(worldPosition).inflate(1, 0, 1).expandTowards(0, BRAKE_REACH, 0), other -> canRide(other) && !other.isFallFlying())) {
			AABB box = entity.getBoundingBox();
			// Los que caen sobre un piso que hay en medio no llegan hasta aqui.
			if (!isAround(entity) || entity.getY() > floor + 0.5 && !level.noCollision(entity, new AABB(box.minX, floor + 0.3, box.minZ, box.maxX, box.minY, box.maxZ).deflate(1e-3)))
				continue;
			if (!level.isClientSide() && entity.fallDistance > HARD_FALL)
				cushion(level);
			entity.resetFallDistance();
			Vec3 motion = entity.getDeltaMovement();
			double most = LANDING_SPEED + SPEED_PER_BLOCK * Math.max(0, entity.getY() - floor);
			if (isOurs(entity) && -motion.y > most)
				entity.setDeltaMovement(motion.x, -most, motion.z);
		}
	}

	private boolean isAround(Entity entity) {
		BlockPos at = entity.blockPosition();
		return Math.abs(at.getX() - worldPosition.getX()) <= 1 && Math.abs(at.getZ() - worldPosition.getZ()) <= 1;
	}

	private void cushion(Level level) {
		if (level.getGameTime() - cushioned < 4)
			return;
		cushioned = level.getGameTime();
		level.blockEvent(worldPosition, getBlockState().getBlock(), CUSHION_EVENT, 0);
		level.playSound(null, worldPosition, LiftContent.CUSHION, SoundSource.BLOCKS, 1.4f, 1);
	}

	@Override
	public boolean triggerEvent(int id, int data) {
		if (id != CUSHION_EVENT)
			return super.triggerEvent(id, data);
		if (level != null)
			cushioned = level.getGameTime();
		return true;
	}

	/** Si se libra del dano de esa caida. Por si con retraso en la red llega al suelo antes de que se le vea frenar. */
	static boolean catches(LivingEntity entity) {
		Level level = entity.level();
		BlockPos at = entity.getRootVehicle().blockPosition();
		for (BlockPos pos : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 0, 1))) {
			if (level.getBlockState(pos).getBlock() instanceof LiftBlock && level.getBlockEntity(pos) instanceof LiftBlockEntity lift && lift.isReserve()) {
				lift.cushion(level);
				return true;
			}
		}
		return false;
	}

	/** A los objetos la gravedad les resta antes de moverse, y sus clientes solo se enteran si se les avisa. */
	private static void move(Entity entity, double x, double y, double z) {
		boolean item = entity instanceof ItemEntity;
		entity.setDeltaMovement(x, item ? y + entity.getGravity() : y, z);
		if (item)
			entity.hasImpulse = true;
	}

	private boolean wantsToLeave(Entity entity) {
		if (!(entity instanceof Player player))
			return false;
		if (!player.jumping)
			canLeave.add(player);
		else if (canLeave.contains(player))
			leaving.add(player);
		return leaving.contains(player);
	}

	/** Busca la salida mas cercana, un poco por encima o por debajo si a esta altura hay un piso en medio. */
	private boolean leave(Level level, Entity entity) {
		Vec3 step = step(entity);
		// Primero hacia donde mira, donde haya suelo, moviendolo un poco si hace falta.
		for (double up : fits(entity, FIT_STEP)) {
			for (double hop : new double[]{HOP, FLAT_HOP}) {
				if (isWayOut(level, entity, up, hop, step) && isLanding(level, entity, up, step)) {
					launch(level, entity, hop, up, step);
					return true;
				}
			}
		}
		// Sin suelo cerca pero con el paso libre, sale al aire: es hacia donde mira.
		for (double hop : new double[]{HOP, FLAT_HOP}) {
			if (isWayOut(level, entity, 0, hop, step)) {
				launch(level, entity, hop, 0, step);
				return true;
			}
		}
		// Algo lo tapa. Por otro lado, solo si hay suelo: si no, mejor esperar al siguiente piso que sacarlo por debajo de este.
		// Cuanto mas rapido sube, mas a menudo se mira, para no pasar de largo un piso.
		int wait = Math.clamp((long) (FIT_RANGE / Math.max(0.1, rising.getOrDefault(entity, 0.0))), 1, TURN_TICKS);
		if (level.getGameTime() % wait != 0)
			return false;
		List<Vec3> ways = turned(step);
		for (double up : fits(entity, TURN_FIT_STEP)) {
			if (!level.noCollision(entity, entity.getBoundingBox().deflate(1e-3).move(0, up, 0)))
				continue;
			for (Vec3 way : ways) {
				if (isWayOut(level, entity, up, FLAT_HOP, way) && isLanding(level, entity, up, way)) {
					launch(level, entity, FLAT_HOP, up, way);
					return true;
				}
			}
		}
		return false;
	}

	/** Lo que se prueba a subirlo o bajarlo para salir, de menos a mas: tal cual, o con los pies justo a la altura de un piso o de una losa. */
	private static List<Double> fits(Entity entity, double step) {
		List<Double> fits = new ArrayList<>(List.of(0.0));
		for (double feet = Math.ceil((entity.getY() - FIT_RANGE) / step) * step; feet <= entity.getY() + FIT_RANGE; feet += step)
			fits.add(feet - entity.getY());
		fits.sort(Comparator.comparingDouble(Math::abs));
		return fits;
	}

	/** Hacia donde sale al llegar arriba: hacia donde mira o, si algo lo tapa, el lado libre mas cercano, mejor si tiene suelo. */
	private Vec3 wayFor(Level level, Entity entity) {
		Vec3 ahead = step(entity), free = null;
		if (entity instanceof ItemEntity || isOpen(level, entity, ahead))
			return ahead;
		for (Vec3 way : turned(ahead)) {
			if (!isOpen(level, entity, way))
				continue;
			if (isLanding(level, entity, 0, way))
				return way;
			if (free == null)
				free = way;
		}
		return free == null ? ahead : free;
	}

	private static boolean isOpen(Level level, Entity entity, Vec3 way) {
		// Con el techo pegado a la cabeza no hay salto que valga, pero se puede salir igual.
		return isWayOut(level, entity, 0, HOP, way) || isWayOut(level, entity, 0, FLAT_HOP, way) || isWayOut(level, entity, 0, 0, way);
	}

	/** Si en esa direccion hay donde caer sin hacerse dano. */
	private static boolean isLanding(Level level, Entity entity, double up, Vec3 way) {
		AABB box = entity.getBoundingBox().deflate(1e-3).move(0, up, 0);
		for (int i = 0; i < HOP_TICKS && level.noCollision(entity, box.move(way)); i++)
			box = box.move(way);
		return !level.noCollision(entity, box.expandTowards(0, -LANDING_DROP, 0));
	}

	/** Las demas direcciones, de la mas cercana a la mas alejada. Van tambien los cuatro lados justos, por si solo hay una puerta. */
	private static List<Vec3> turned(Vec3 ahead) {
		List<Vec3> ways = new ArrayList<>();
		for (int turn = TURN_STEP; turn <= 180; turn += TURN_STEP) {
			ways.add(ahead.yRot((float) Math.toRadians(turn)));
			if (turn < 180)
				ways.add(ahead.yRot((float) Math.toRadians(-turn)));
		}
		double length = ahead.length();
		for (Direction side : Direction.Plane.HORIZONTAL)
			ways.add(new Vec3(side.getStepX() * length, 0, side.getStepZ() * length));
		ways.sort(Comparator.comparingDouble(way -> -way.dot(ahead)));
		return ways;
	}

	/** Recorre el salto como lo haria el juego: primero en vertical y luego hacia delante. */
	private static boolean isWayOut(Level level, Entity entity, double up, double hop, Vec3 step) {
		AABB box = entity.getBoundingBox().deflate(1e-3).move(0, up, 0);
		double speed = hop, length = step.horizontalDistance();
		if (!level.noCollision(entity, box))
			return false;
		for (double gone = 0; gone < WAY_OUT; gone += length) {
			AABB next = box.move(0, speed, 0);
			if (level.noCollision(entity, next)) {
				box = next;
			} else if (speed > 0) {
				return false;
			} else {
				speed = 0;
			}
			box = box.move(step.x, 0, step.z);
			if (!level.noCollision(entity, box))
				return false;
			speed = (speed - 0.08) * 0.98;
		}
		return true;
	}

	/** Lo que avanza por tick quien sale lanzado, hacia donde mira. */
	private Vec3 step(Entity entity) {
		// Algo mas de un bloque: justo a uno volveria a tocar el haz.
		double length = (forward + 0.15) / HOP_TICKS;
		if (entity instanceof ItemEntity)
			return freeWay(entity, thrown.getOrDefault(entity, lastWay).scale(length));
		Entity pilot = entity.getControllingPassenger() == null ? entity : entity.getControllingPassenger();
		return Vec3.directionFromRotation(0, pilot.getYHeadRot()).scale(length);
	}

	/** Un objeto no puede girarse: si por ahi hay una pared, sale por el lado que este libre. */
	private Vec3 freeWay(Entity entity, Vec3 step) {
		for (float turn : new float[]{0, 90, -90, 180}) {
			Vec3 way = step.yRot((float) Math.toRadians(turn));
			if (isWayOut(entity.level(), entity, 0, isHanging() ? 0 : ITEM_HOP, way))
				return way;
		}
		return step;
	}

	private void launch(Level level, Entity entity, double hop, double up, Vec3 step) {
		lastWay = step.normalize();
		Flight flight = new Flight(step.x, step.z, hop, entity.getY() + up);
		flights.put(entity, flight);
		push(entity, flight);
		play(level, entity, LiftContent.LAUNCH);
	}

	/** El siguiente paso de un lanzado: primero a la altura de la salida, y de ahi hacia delante. */
	private static void push(Entity entity, Flight flight) {
		double up = flight.from - entity.getY();
		if (flight.launched) {
			entity.setDeltaMovement(flight.x, entity.getDeltaMovement().y, flight.z);
		} else if (Math.abs(up) > 0.02) {
			move(entity, 0, Math.clamp(up, -0.45, 0.45), 0);
		} else {
			flight.launched = true;
			entity.setDeltaMovement(flight.x, flight.hop, flight.z);
		}
		if (entity instanceof ItemEntity)
			entity.hasImpulse = true;
	}

	/** Lleva a los lanzados justo a la distancia elegida, sin que la frene el aire. */
	private void fly(Level level) {
		for (Iterator<Map.Entry<Entity, Flight>> it = flights.entrySet().iterator(); it.hasNext();) {
			Map.Entry<Entity, Flight> entry = it.next();
			Entity entity = entry.getKey();
			Flight flight = entry.getValue();
			boolean over = flight.launched ? --flight.left <= 0 || entity.horizontalCollision : --flight.wait <= 0;
			if (over || entity.isRemoved() || entity.level() != level) {
				it.remove();
				entity.setDeltaMovement(0, entity.getDeltaMovement().y, 0);
				if (entity instanceof ItemEntity)
					entity.hasImpulse = true;
				continue;
			}
			push(entity, flight);
		}
	}

	/** Lo oyen todos, y quien viaja lo oye desde su propio cliente, sin esperar al servidor. */
	private void play(Level level, Entity entity, SoundEvent sound) {
		boolean item = entity instanceof ItemEntity;
		if (item) {
			if (level.getGameTime() < nextItemSound && nextItemSound - level.getGameTime() <= ITEM_SOUND_TICKS)
				return;
			nextItemSound = level.getGameTime() + ITEM_SOUND_TICKS;
		}
		level.playSound(entity instanceof Player player ? player : null, entity.getX(), entity.getY(), entity.getZ(), sound, SoundSource.BLOCKS, item ? 0.3f : 0.8f, item ? 1.25f : 1);
	}

	@Override
	public void onLoad() {
		super.onLoad();
		if (level.isClientSide())
			net.mcreator.fbab.compat.ClientEvents.loaded(this);
	}

	@Override
	protected void loadAdditional(CompoundTag input, HolderLookup.Provider registries) {
		super.loadAdditional(input, registries);
		height = Math.clamp((input.contains("height") ? input.getInt("height") : DEFAULT_HEIGHT), MIN_HEIGHT, MAX_HEIGHT);
		forward = Math.clamp((input.contains("forward") ? input.getInt("forward") : DEFAULT_FORWARD), MIN_FORWARD, MAX_FORWARD);
		speed = Math.clamp((input.contains("speed") ? input.getInt("speed") : DEFAULT_SPEED), MIN_SPEED, MAX_SPEED);
		fixedSpeed = (input.contains("fixed_speed") ? input.getInt("fixed_speed") : 0);
		nextScan = 0;
	}

	@Override
	protected void saveAdditional(CompoundTag output, HolderLookup.Provider registries) {
		super.saveAdditional(output, registries);
		output.putInt("height", height);
		output.putInt("forward", forward);
		output.putInt("speed", speed);
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		CompoundTag tag = saveCustomOnly(registries);
		// No se guarda en el mundo: es de la configuracion del servidor.
		tag.putInt("fixed_speed", ForerunnerConfig.liftSpeed());
		return tag;
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}
}
