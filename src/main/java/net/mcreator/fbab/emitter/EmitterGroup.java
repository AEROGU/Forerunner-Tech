package net.mcreator.fbab.emitter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;
import net.mcreator.fbab.procedures.OnEmitterRedstoneEventProcedure;
import net.mcreator.fbab.shield.LightShields;

/**
 * Emisores contiguos que se encienden y se apagan como uno solo.
 *
 * Un grupo son los emisores del mismo tipo, con la misma orientacion y pegados por
 * los lados en los que su luz se une. Esta encendido mientras al menos uno de sus
 * miembros reciba una senal de redstone real. Que un vecino este encendido no cuenta
 * como senal: si contara, dos emisores se mantendrian encendidos el uno al otro para
 * siempre. Los emisores tampoco emiten redstone, asi que el grupo nunca alimenta el
 * cable que lo activa. Un grupo sobrecargado (LightShields) no se enciende aunque reciba senal.
 *
 * Esta clase no la genera MCreator. La llaman los procedimientos
 * OnEmitterRedstoneEvent y OnEmitterBlockUpdate.
 */
public final class EmitterGroup {

	private static final Direction[] NONE = {};

	private EmitterGroup() {
	}

	/** Indica si algun miembro del grupo recibe senal de redstone. */
	public static boolean isPowered(LevelAccessor world, double x, double y, double z, BlockState on, BlockState off) {
		return world instanceof Level level && isPowered(level, members(level, BlockPos.containing(x, y, z), on, off));
	}

	/** Enciende todo el grupo si recibe senal. Devuelve true solo si algun emisor cambio. */
	public static boolean switchOn(LevelAccessor world, double x, double y, double z, BlockState on, BlockState off) {
		return switchGroup(world, BlockPos.containing(x, y, z), on, off, true);
	}

	/** Apaga todo el grupo si ningun miembro recibe senal. Devuelve true solo si algun emisor cambio. */
	public static boolean switchOff(LevelAccessor world, double x, double y, double z, BlockState on, BlockState off) {
		return switchGroup(world, BlockPos.containing(x, y, z), on, off, false);
	}

	private static boolean switchGroup(LevelAccessor world, BlockPos origin, BlockState on, BlockState off, boolean turnOn) {
		if (!(world instanceof Level level) || level.isClientSide())
			return false;
		List<BlockPos> members = members(level, origin, on, off);
		if (members.isEmpty() || isPowered(level, members) != turnOn)
			return false;
		Block from = (turnOn ? off : on).getBlock();
		Block to = (turnOn ? on : off).getBlock();
		boolean changed = false;
		for (BlockPos pos : members) {
			// Se vuelve a leer: cambiar un miembro avisa a sus vecinos, que pueden haber cambiado ya.
			BlockState state = level.getBlockState(pos);
			if (state.is(from))
				changed |= level.setBlock(pos, to.withPropertiesOf(state), Block.UPDATE_ALL);
		}
		return changed;
	}

	/** Los emisores unidos a ese, el incluido. */
	public static List<BlockPos> group(Level level, BlockPos emitter, Block on, Block off) {
		return members(level, emitter, on.defaultBlockState(), off.defaultBlockState());
	}

	/** Vuelve a mirar si el grupo debe estar encendido, y lo cambia con su sonido. */
	public static void refresh(Level level, BlockPos emitter, Block on, Block off) {
		OnEmitterRedstoneEventProcedure.execute(level, emitter.getX(), emitter.getY(), emitter.getZ(), on.defaultBlockState(), off.defaultBlockState());
	}

	private static boolean isPowered(Level level, List<BlockPos> members) {
		if (level instanceof ServerLevel server) {
			LightShields shields = LightShields.get(server);
			for (BlockPos pos : members) {
				if (shields.isOverloaded(pos))
					return false;
			}
		}
		for (BlockPos pos : members) {
			if (level.hasNeighborSignal(pos))
				return true;
		}
		return false;
	}

	/** El emisor de origin y todos los unidos a el, o una lista vacia si ahi no hay un emisor de este tipo. */
	private static List<BlockPos> members(Level level, BlockPos origin, BlockState on, BlockState off) {
		List<BlockPos> members = new ArrayList<>();
		BlockState state = level.getBlockState(origin);
		if (!isEmitter(state, on, off))
			return members;
		Direction facing = state.getValue(DirectionalBlock.FACING);
		Direction[] sides = joinedSides(off.getBlock(), facing);
		Set<BlockPos> seen = new HashSet<>();
		Deque<BlockPos> pending = new ArrayDeque<>();
		seen.add(origin);
		pending.add(origin);
		while (!pending.isEmpty()) {
			BlockPos pos = pending.remove();
			members.add(pos);
			for (Direction side : sides) {
				BlockPos next = pos.relative(side);
				if (seen.contains(next))
					continue;
				BlockState nextState = level.getBlockState(next);
				if (isEmitter(nextState, on, off) && nextState.getValue(DirectionalBlock.FACING) == facing) {
					seen.add(next);
					pending.add(next);
				}
			}
		}
		return members;
	}

	private static boolean isEmitter(BlockState state, BlockState on, BlockState off) {
		return state.is(on.getBlock()) || state.is(off.getBlock());
	}

	/** Lados por los que la luz de dos emisores vecinos forma una sola superficie. */
	private static Direction[] joinedSides(Block emitterOff, Direction facing) {
		boolean vertical = facing.getAxis() == Direction.Axis.Y;
		if (emitterOff == ForerunnerBridgesAndBarriersModBlocks.LIGHT_BRIDGE_EMITTER)
			return vertical ? new Direction[]{Direction.WEST, Direction.EAST} : new Direction[]{facing.getCounterClockWise(), facing.getClockWise()};
		if (emitterOff == ForerunnerBridgesAndBarriersModBlocks.LIGHT_BARRIER_EMITTER)
			return vertical ? new Direction[]{Direction.NORTH, Direction.SOUTH} : new Direction[]{Direction.DOWN, Direction.UP};
		if (emitterOff == ForerunnerBridgesAndBarriersModBlocks.LIGHT_FLUID_BARRIER_EMITTER) {
			// Su luz ocupa el bloque entero, asi que se une por los cuatro lados.
			List<Direction> sides = new ArrayList<>();
			for (Direction side : Direction.values()) {
				if (side.getAxis() != facing.getAxis())
					sides.add(side);
			}
			return sides.toArray(NONE);
		}
		// Los emisores de energia luminosa siguen siendo canales independientes.
		return NONE;
	}
}
