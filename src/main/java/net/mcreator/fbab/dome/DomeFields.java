package net.mcreator.fbab.dome;

import org.jetbrains.annotations.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.block.LightWireBlock;
import net.mcreator.fbab.compat.CodecData;

/**
 * Domos encendidos de una dimension, y la colocacion de sus bloques de campo.
 *
 * Las colas guardan solo posiciones por revisar. Que va en cada una se decide al llegarle el
 * turno, segun los domos encendidos en ese momento, asi que encender o apagar varios a la vez
 * no deja restos. Se guardan con el mundo porque un domo puede tocar a otro cuyo emisor no
 * esta cargado.
 */
public final class DomeFields extends SavedData {
	private static final CodecData<List<Saved>, DomeFields> TYPE = new CodecData<>(ForerunnerBridgesAndBarriersMod.MODID + "_domes", Saved.CODEC.listOf(), DomeFields::new, DomeFields::new);

	/** Bloques que se quitan, como mucho, en un tick. */
	private static final int CHANGES_PER_TICK = 3000;
	/** Posiciones que revisa cada emisor por tick, por si ha cambiado el terreno. */
	private static final int REPAIRS_PER_TICK = 300;
	/** Ticks que se espera, como poco, para volver a calcular hasta donde llega un campo. */
	private static final int RECOMPUTE_TICKS = 10;

	/** Un emisor encendido, con su cupula o cerrando el tunel en el que esta. */
	private record Saved(BlockPos center, int radius, boolean tunnel) {
		static final Codec<Saved> CODEC = RecordCodecBuilder.create(instance -> instance.group(BlockPos.CODEC.fieldOf("center").forGetter(Saved::center), Codec.intRange(Dome.MIN_RADIUS, Dome.MAX_RADIUS).fieldOf("radius").forGetter(Saved::radius),
				Codec.BOOL.optionalFieldOf("tunnel", false).forGetter(Saved::tunnel)).apply(instance, Saved::new));
	}

	private final Map<BlockPos, Dome> domes = new HashMap<>();
	/** Radio de los emisores encendidos que cierran un tunel, esten cargados o no. */
	private final Map<BlockPos, Integer> sealed = new HashMap<>();
	/** Donde esta cada emisor encendido y cargado, sea un tunel o no. */
	private final Map<BlockPos, DomeTunnel> tunnels = new HashMap<>();
	/** Tuneles que se estan cerrando, y desde cuando. */
	private final Map<BlockPos, Long> closing = new HashMap<>();
	/** Posiciones de los cierres que ya les toca estar. */
	private LongSet caps = new LongOpenHashSet();
	private final LongArrayFIFOQueue pending = new LongArrayFIFOQueue();
	/**
	 * Lo que deja de ser campo espera un tick. Los clientes reciben cada chunk por separado: si se quitara a la vez
	 * que cambia el emisor, algunos verian los huecos antes de saber que se ha apagado.
	 */
	private final LongArrayFIFOQueue leaving = new LongArrayFIFOQueue();
	/** Hasta donde llega el campo de cada domo; los que forman uno solo comparten el mismo. Falta hasta que se carga su emisor. */
	private final Map<BlockPos, DomeReach> reaches = new HashMap<>();
	private final Deque<Rise> rises = new ArrayDeque<>();

	/** Un domo que se esta cerrando. Al acabar se quitan los trozos de otros domos que quedan dentro de el. */
	private static final class Rise {
		final Dome dome;
		final long[] cells, inner;
		int next;
		int age;

		Rise(Dome dome, long[] cells, long[] inner) {
			this.dome = dome;
			this.cells = cells;
			this.inner = inner;
		}
	}

	private DomeFields() {
	}

	private DomeFields(List<Saved> saved) {
		for (Saved emitter : saved) {
			if (emitter.tunnel) {
				sealed.put(emitter.center, emitter.radius);
			} else {
				domes.put(emitter.center, new Dome(emitter.center, emitter.radius));
			}
		}
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		return TYPE.save(tag, save());
	}

	private List<Saved> save() {
		List<Saved> saved = new ArrayList<>();
		domes.values().forEach(dome -> saved.add(new Saved(dome.center(), dome.radius(), false)));
		sealed.forEach((center, radius) -> saved.add(new Saved(center, radius, true)));
		return saved;
	}

	public static DomeFields get(ServerLevel level) {
		return TYPE.get(level);
	}

	public Collection<Dome> domes() {
		return domes.values();
	}

	/** Hasta donde llega el campo de ese domo, o null si esta apagado o aun no se ha cerrado. */
	@Nullable
	DomeReach closed(BlockPos center) {
		for (Rise rise : rises) {
			if (rise.dome.center().equals(center))
				return null;
		}
		return domes.containsKey(center) ? reaches.get(center) : null;
	}

	/** Los tuneles que forman uno solo con el de ese emisor, o vacio si no esta en uno o aun no se ha cerrado. */
	List<DomeTunnel> closedTunnels(BlockPos center) {
		List<DomeTunnel> union = new ArrayList<>();
		if (!sealed.containsKey(center) || closing.containsKey(center) || !tunnels.containsKey(center))
			return union;
		union.add(tunnels.get(center));
		for (int i = 0; i < union.size(); i++) {
			for (DomeTunnel other : tunnels.values()) {
				if (other.isValid() && !closing.containsKey(other.center()) && !union.contains(other) && other.overlaps(union.get(i)))
					union.add(other);
			}
		}
		return union;
	}

	/** El emisor que cierra un tunel con esa posicion de campo, o null. */
	@Nullable
	public BlockPos sealerOf(BlockPos pos) {
		BlockPos nearest = null;
		int least = Integer.MAX_VALUE;
		for (DomeTunnel tunnel : caps.contains(pos.asLong()) ? tunnels.values() : List.<DomeTunnel>of()) {
			int distance = tunnel.isValid() ? tunnel.inside().get(pos.asLong()) : -1;
			if (distance >= 0 && distance < least) {
				least = distance;
				nearest = tunnel.center();
			}
		}
		return nearest;
	}

	/** Mira si el emisor esta en un tunel y, si lo esta, lo cierra. */
	private boolean updateTunnel(ServerLevel level, BlockPos center, int radius, int time) {
		DomeTunnel old = tunnels.get(center);
		if (radius == 0) {
			if (old != null || sealed.containsKey(center))
				forgetTunnel(level, center);
			return false;
		}
		// Con una parte sin cargar no hace falta mirarlo en cada tick.
		if (old == null && sealed.containsKey(center) && time % RECOMPUTE_TICKS != 0)
			return true;
		if (old == null || old.radius() != radius || old.age(level) >= RECOMPUTE_TICKS && old.isStale(level, (long) time * REPAIRS_PER_TICK, REPAIRS_PER_TICK)) {
			DomeTunnel now = new DomeTunnel(level, center, radius);
			boolean known = sealed.containsKey(center);
			// Falta por cargar una parte: el tunel guardado se queda como esta.
			if (known && now.isIncomplete()) {
				return true;
			}
			tunnels.put(center.immutable(), now);
			if (now.isValid()) {
				sealed.put(center.immutable(), radius);
				if (!known)
					closing.put(center.immutable(), level.getGameTime());
				setDirty();
			} else if (known) {
				sealed.remove(center);
				closing.remove(center);
				setDirty();
			}
			refreshCaps(level);
		}
		return sealed.containsKey(center);
	}

	private void forgetTunnel(ServerLevel level, BlockPos center) {
		tunnels.remove(center);
		closing.remove(center);
		if (sealed.remove(center) != null) {
			setDirty();
			refreshCaps(level);
		}
	}

	/** Vuelve a mirar que cierres tocan ahora: los que se estan formando esperan a que les llegue la energia. */
	private void refreshCaps(ServerLevel level) {
		LongSet now = new LongOpenHashSet(DomeTunnel.capCells(tunnels.values()).keySet());
		for (Map.Entry<BlockPos, Long> entry : closing.entrySet()) {
			DomeTunnel tunnel = tunnels.get(entry.getKey());
			for (DomeTunnel.Cap cap : tunnel.caps()) {
				if (level.getGameTime() - entry.getValue() < tunnel.arrival(cap))
					now.removeAll(cap.cells());
			}
		}
		for (long cell : caps) {
			if (!now.contains(cell))
				leaving.enqueue(cell);
		}
		for (long cell : now) {
			if (!caps.contains(cell))
				pending.enqueue(cell);
		}
		caps = now;
	}

	private void tickTunnels(ServerLevel level) {
		if (!closing.isEmpty()) {
			refreshCaps(level);
			closing.entrySet().removeIf(entry -> level.getGameTime() - entry.getValue() >= tunnels.get(entry.getKey()).formTicks());
		}
		if (level.getGameTime() % 20 != 0)
			return;
		for (BlockPos center : List.copyOf(sealed.keySet())) {
			if (level.isLoaded(center) && !level.getBlockState(center).is(DomeContent.EMITTER))
				forgetTunnel(level, center);
		}
		// Lo que ocupaba el sitio del campo puede haberse quitado.
		caps.forEach(pending::enqueue);
	}

	/** Lo llama cada emisor en cada tick con su radio, o 0 si esta apagado. */
	void update(ServerLevel level, BlockPos center, int radius, int time) {
		if (updateTunnel(level, center, radius, time))
			radius = 0;
		Dome old = domes.get(center);
		if ((old == null ? 0 : old.radius()) != radius) {
			change(level, center.immutable(), old, radius == 0 ? null : new Dome(center.immutable(), radius));
		} else if (old != null && rises.isEmpty()) {
			DomeReach reach = reaches.get(old.center());
			long from = (long) time * REPAIRS_PER_TICK;
			if (reach == null || reach.age(level) >= RECOMPUTE_TICKS && reach.isStale(level, old, from, REPAIRS_PER_TICK)) {
				// Tambien al cargar el mundo: pudo guardarse a medio cerrar.
				DomeReach now = reach(level, old);
				for (Dome dome : now.union()) {
					for (long cell : shell(dome)) {
						if (reach == null || reach.holds(cell) != now.holds(cell))
							pending.enqueue(cell);
					}
				}
			}
			long[] shell = Dome.shell(radius);
			BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
			for (int i = 0; i < Math.min(REPAIRS_PER_TICK, shell.length); i++)
				refresh(level, pos.set(shell[(int) ((from + i) % shell.length)]).move(center));
		}
	}

	/** Calcula hasta donde llega el campo de un domo y de los que forman uno solo con el. */
	private DomeReach reach(ServerLevel level, Dome dome) {
		DomeReach reach = new DomeReach(level, domes.values(), dome);
		for (Dome member : reach.union())
			reaches.put(member.center(), reach);
		return reach;
	}

	private LongLinkedOpenHashSet shell(Dome dome) {
		LongLinkedOpenHashSet cells = new LongLinkedOpenHashSet();
		addShell(dome, cells);
		return cells;
	}

	void remove(ServerLevel level, BlockPos center) {
		forgetTunnel(level, center);
		Dome old = domes.get(center);
		if (old != null)
			change(level, center, old, null);
	}

	private void change(ServerLevel level, BlockPos center, Dome old, Dome now) {
		LongLinkedOpenHashSet before = shellAround(old, now);
		if (now == null) {
			domes.remove(center);
		} else {
			domes.put(center, now);
		}
		setDirty();
		DomeReach split = reaches.remove(center);
		rises.removeIf(rise -> rise.dome.center().equals(center));
		LongLinkedOpenHashSet after = shellAround(now, old);
		LongLinkedOpenHashSet removed = new LongLinkedOpenHashSet(before);
		removed.removeAll(after);
		LongLinkedOpenHashSet added = after;
		added.removeAll(before);
		if (now != null) {
			DomeReach reach = reach(level, now);
			added.removeIf((long cell) -> !reach.holds(cell));
			rises.add(new Rise(now, added.toLongArray(), old == null ? removed.toLongArray() : new long[0]));
			if (old == null)
				return;
		}
		if (split != null) {
			// Los domos vecinos se vuelven a cerrar por donde se unian a este.
			for (Dome member : split.union()) {
				if (domes.get(member.center()) == member && reaches.get(member.center()) == split)
					reach(level, member);
			}
		}
		if (now == null)
			added.forEach(pending::enqueue);
		removed.forEach(leaving::enqueue);
	}

	/** El campo, tal como es ahora, de ese domo y de los que toca. */
	private LongLinkedOpenHashSet shellAround(Dome dome, Dome other) {
		LongLinkedOpenHashSet cells = new LongLinkedOpenHashSet();
		if (dome != null && domes.containsValue(dome))
			addShell(dome, cells);
		for (Dome neighbor : domes.values()) {
			if (neighbor != dome && (dome != null && neighbor.overlaps(dome) || other != null && neighbor.overlaps(other)))
				addShell(neighbor, cells);
		}
		return cells;
	}

	private void addShell(Dome dome, LongLinkedOpenHashSet cells) {
		List<Dome> near = new ArrayList<>();
		for (Dome other : domes.values()) {
			if (other.overlaps(dome))
				near.add(other);
		}
		BlockPos center = dome.center();
		for (long offset : Dome.shell(dome.radius())) {
			int x = BlockPos.getX(offset) + center.getX(), y = BlockPos.getY(offset) + center.getY(), z = BlockPos.getZ(offset) + center.getZ();
			if (near.size() == 1 || Dome.isShell(near, x, y, z))
				cells.add(BlockPos.asLong(x, y, z));
		}
	}

	void tick(ServerLevel level) {
		tickTunnels(level);
		if (level.getGameTime() % 20 == 0) {
			// Emisores que han desaparecido sin avisar, por ejemplo con un editor de mundos.
			for (BlockPos center : List.copyOf(domes.keySet())) {
				if (level.isLoaded(center) && !level.getBlockState(center).is(DomeContent.EMITTER))
					remove(level, center);
			}
		}
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < CHANGES_PER_TICK && !pending.isEmpty(); i++)
			refresh(level, pos.set(pending.dequeueLong()));
		while (!leaving.isEmpty())
			pending.enqueue(leaving.dequeueLong());
		for (Iterator<Rise> it = rises.iterator(); it.hasNext();) {
			Rise rise = it.next();
			rise.age++;
			// El campo baja desde la cima, como lo dibuja el cliente.
			int radius = rise.dome.radius();
			boolean done = rise.age >= Dome.formTicks(radius);
			double height = radius * Math.cos(Dome.frontAngle(rise.age, radius));
			while (rise.next < rise.cells.length) {
				pos.set(rise.cells[rise.next]);
				if (!done && (rise.age <= Dome.beamTicks(radius) || pos.getY() - rise.dome.center().getY() < height))
					break;
				refresh(level, pos);
				rise.next++;
			}
			if (done) {
				for (long cell : rise.inner)
					pending.enqueue(cell);
				it.remove();
			}
		}
	}

	/** Como refresh, pero espera si un domo se esta cerrando: los trozos que tapa se quitan al final. */
	public void tidy(ServerLevel level, BlockPos pos) {
		if (rises.isEmpty())
			refresh(level, pos);
	}

	/** Si ahora hay campo en esa posicion, o lo cruza ahi un haz de energia. */
	public boolean holds(BlockPos pos) {
		if (caps.contains(pos.asLong()))
			return true;
		if (!Dome.isShell(domes.values(), pos.getX(), pos.getY(), pos.getZ()))
			return false;
		for (Dome dome : domes.values()) {
			DomeReach reach = dome.contains(pos.getX(), pos.getY(), pos.getZ()) ? reaches.get(dome.center()) : null;
			if (reach != null && reach.holds(pos.asLong()))
				return true;
		}
		return false;
	}

	private static int distance(BlockPos a, BlockPos b) {
		return Math.max(Math.abs(a.getX() - b.getX()), Math.max(Math.abs(a.getY() - b.getY()), Math.abs(a.getZ() - b.getZ())));
	}

	/** Vuelve a mirar esa posicion al acabar el tick. */
	public void recheck(BlockPos pos) {
		pending.enqueue(pos.asLong());
	}

	/** Pone o quita el campo de una posicion segun los domos encendidos ahora. Si la cruza un haz de energia, lo deja y solo cambia si detiene o no. */
	private void refresh(ServerLevel level, BlockPos pos) {
		if (!level.isLoaded(pos))
			return;
		BlockState state = level.getBlockState(pos);
		boolean isField = DomeContent.isField(state), isBeam = DomeReach.isBeam(state);
		if (!isField && !isBeam && !DomeReach.canHold(state))
			return;
		boolean known = true, wanted = caps.contains(pos.asLong());
		for (Map.Entry<BlockPos, Integer> entry : isField && !wanted ? sealed.entrySet() : Set.<Map.Entry<BlockPos, Integer>>of())
			known &= tunnels.containsKey(entry.getKey()) || distance(entry.getKey(), pos) > entry.getValue() + 1;
		if (Dome.isShell(domes.values(), pos.getX(), pos.getY(), pos.getZ())) {
			boolean reached = false;
			for (Dome dome : domes.values()) {
				DomeReach reach = dome.contains(pos.getX(), pos.getY(), pos.getZ()) ? reaches.get(dome.center()) : null;
				reached |= reach != null;
				wanted |= reach != null && reach.holds(pos.asLong());
			}
			known &= reached;
		}
		// Sin el emisor cargado no se sabe si llega: se deja como este.
		if (!known || wanted == isField)
			return;
		if (isBeam) {
			level.setBlock(pos, state.setValue(LightWireBlock.CROSSING, wanted), Block.UPDATE_CLIENTS);
		} else if (wanted) {
			if (DomeReach.isKelp(state))
				cutKelp(level, pos);
			if (DomeReach.isDropped(state) || state.getBlock() instanceof DoublePlantBlock)
				breakPlant(level, pos.immutable(), state);
			boolean water = state.getFluidState().is(Fluids.WATER) && state.getFluidState().isSource();
			level.setBlock(pos, DomeContent.FIELD.defaultBlockState().setValue(DomeFieldBlock.WATERLOGGED, water), Block.UPDATE_CLIENTS);
		} else {
			clear(level, pos, state);
		}
	}

	/** Lo que queda por encima se quedaria sin raiz: se quita sin soltar nada, que en un bosque de algas serian cientos de objetos. */
	private static void cutKelp(ServerLevel level, BlockPos pos) {
		BlockPos.MutableBlockPos above = pos.mutable().move(Direction.UP);
		while (DomeReach.isKelp(level.getBlockState(above))) {
			level.setBlock(above, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
			above.move(Direction.UP);
		}
	}

	/** Suelta lo mismo que daria la planta al romperla a mano, salvo la hierba. Si ocupa dos bloques, se quita entera para que la otra mitad no suelte nada por su cuenta. */
	private void breakPlant(ServerLevel level, BlockPos pos, BlockState state) {
		BlockPos root = pos, other = null;
		if (state.getBlock() instanceof DoublePlantBlock) {
			boolean upper = state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
			BlockPos beside = upper ? pos.below() : pos.above();
			BlockState half = level.getBlockState(beside);
			if (half.is(state.getBlock()) && half.getValue(DoublePlantBlock.HALF) != state.getValue(DoublePlantBlock.HALF)) {
				other = beside;
				if (upper) {
					root = beside;
					state = half;
				}
			}
		}
		List<ItemStack> drops = DomeReach.isDropped(state) ? Block.getDrops(state, level, root, null, null, ItemStack.EMPTY) : List.of();
		if (other != null)
			level.setBlock(other, level.getFluidState(other).createLegacyBlock(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
		if (drops.isEmpty())
			return;
		BlockPos inside = inside(level, pos);
		drops.forEach(drop -> Block.popResource(level, inside, drop));
	}

	/** El hueco libre mas cercano por el lado del emisor. En su propio sitio el objeto acabaria dentro del campo, y podria salir por fuera. */
	private BlockPos inside(ServerLevel level, BlockPos pos) {
		BlockPos center = null;
		for (Dome dome : domes.values()) {
			if (dome.contains(pos.getX(), pos.getY(), pos.getZ()) && (center == null || pos.distSqr(dome.center()) < pos.distSqr(center)))
				center = dome.center();
		}
		for (BlockPos emitter : center == null ? sealed.keySet() : Set.<BlockPos>of()) {
			if (center == null || pos.distSqr(emitter) < pos.distSqr(center))
				center = emitter;
		}
		if (center == null)
			return pos;
		BlockPos best = pos;
		double least = Double.MAX_VALUE;
		for (BlockPos near : BlockPos.betweenClosed(pos.offset(-2, -2, -2), pos.offset(2, 2, 2))) {
			double toCenter = near.distSqr(center), score = near.distSqr(pos) * 10000 + toCenter;
			if (score < least && toCenter < pos.distSqr(center) && !caps.contains(near.asLong()) && !Dome.isShell(domes.values(), near.getX(), near.getY(), near.getZ()) && level.getBlockState(near).getCollisionShape(level, near).isEmpty()) {
				best = near.immutable();
				least = score;
			}
		}
		return best;
	}

	private static void clear(ServerLevel level, BlockPos pos, BlockState field) {
		level.setBlock(pos, field.getValue(DomeFieldBlock.WATERLOGGED) ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
	}
}
