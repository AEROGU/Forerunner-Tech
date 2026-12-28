package net.mcreator.fbab.emitter;

import java.util.Locale;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.Fluids;

import net.mcreator.fbab.block.FluidBarrierBlock;
import net.mcreator.fbab.block.LightPowerEmitterONBlock;
import net.mcreator.fbab.block.LightWireBlock;
import net.mcreator.fbab.config.ForerunnerConfig;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;
import net.mcreator.fbab.procedures.LightRankProcedure;

/**
 * Paso de la energia luminosa a traves de la barrera de luz blanda y del campo de los domos.
 *
 * En la barrera, cada bloque recuerda en BEAM hacia donde va el haz que lo cruza: el bloque
 * sigue siendo barrera, asi que no se abre ningun hueco por el que entren fluidos. El haz sale
 * por el otro lado con la potencia que le queda. En un domo, el haz ocupa el sitio del campo y
 * detiene lo mismo que el, y el domo lo repone cuando el haz se apaga.
 */
public final class LightPassage {
	/** Hacia donde va el haz que cruza una barrera blanda. */
	public enum Beam implements StringRepresentable {
		NONE(null), DOWN(Direction.DOWN), UP(Direction.UP), NORTH(Direction.NORTH), SOUTH(Direction.SOUTH), WEST(Direction.WEST), EAST(Direction.EAST);

		@Nullable
		public final Direction direction;

		Beam(@Nullable Direction direction) {
			this.direction = direction;
		}

		public static Beam of(@Nullable Direction direction) {
			for (Beam beam : values()) {
				if (beam.direction == direction)
					return beam;
			}
			return NONE;
		}

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	public static final EnumProperty<Beam> BEAM = EnumProperty.create("beam", Beam.class);

	private LightPassage() {
	}

	/** Si una luz puede ocupar el sitio de lo que tiene delante. */
	public static boolean canEnter(BlockState light, BlockState ahead) {
		if (LightWireBlock.crossesField(ahead))
			return false;
		double rank = LightRankProcedure.execute(ahead);
		if (rank > 0)
			return LightRankProcedure.execute(light) > rank;
		return ahead.canBeReplaced() || isWire(light) && ahead.is(DomeContent.FIELD);
	}

	/** Si lo que hay detras de una luz que avanza hacia ese lado la mantiene encendida. */
	public static boolean feeds(BlockState light, BlockState behind, Direction facing) {
		return behind.is(light.getBlock()) || isWire(light) && carries(behind, facing);
	}

	/** Si un receptor recibe energia del bloque que tiene a ese lado. */
	public static boolean powers(BlockState neighbor, Direction side) {
		return isWire(neighbor) || carries(neighbor, side.getOpposite());
	}

	/** Haz que debe conservar una barrera al ocupar el sitio de otro bloque. */
	public static Beam beamThrough(BlockState replaced) {
		return isWire(replaced) ? Beam.of(replaced.getValue(LightWireBlock.FACING)) : Beam.NONE;
	}

	/**
	 * Al apagarse una barrera, deja en su sitio el haz que la cruzaba. Asi el haz no se corta ni
	 * un instante y el receptor no parpadea. Devuelve si habia haz.
	 */
	public static boolean leaveBeam(LevelAccessor level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (!state.is(ForerunnerBridgesAndBarriersModBlocks.FLUID_BARRIER))
			return false;
		Direction beam = state.getValue(BEAM).direction;
		int power = beam == null ? 0 : power(level, pos, beam);
		if (power <= 0)
			return false;
		level.setBlock(pos, wire(beam, power, false), Block.UPDATE_ALL);
		return true;
	}

	/** Pone al dia el haz que cruza una barrera blanda y lo hace avanzar. */
	public static void update(LevelAccessor level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (level.isClientSide() || !state.is(ForerunnerBridgesAndBarriersModBlocks.FLUID_BARRIER))
			return;
		Direction beam = state.getValue(BEAM).direction;
		int power = beam == null ? 0 : power(level, pos, beam);
		if (power <= 0) {
			Beam next = Beam.NONE;
			for (Direction direction : Direction.values()) {
				if (power(level, pos, direction) > 0) {
					next = Beam.of(direction);
					break;
				}
			}
			// El cambio avisa a los bloques de alrededor y vuelve a llamar a este metodo.
			if (next != state.getValue(BEAM))
				level.setBlock(pos, state.setValue(BEAM, next), Block.UPDATE_ALL);
			return;
		}
		BlockPos ahead = pos.relative(beam);
		BlockState next = level.getBlockState(ahead);
		if (power > 1 && canEnter(ForerunnerBridgesAndBarriersModBlocks.LIGHT_WIRE.defaultBlockState(), next))
			level.setBlock(ahead, wire(beam, power - 1, next.getFluidState().is(Fluids.WATER)), Block.UPDATE_ALL);
	}

	private static BlockState wire(Direction facing, int power, boolean water) {
		return ForerunnerBridgesAndBarriersModBlocks.LIGHT_WIRE.defaultBlockState().setValue(LightWireBlock.FACING, facing).setValue(LightWireBlock.LIGHTPOWER, power).setValue(LightWireBlock.WATERLOGGED, water);
	}

	private static boolean isWire(BlockState state) {
		return state.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_WIRE);
	}

	private static boolean carries(BlockState state, Direction direction) {
		return state.is(ForerunnerBridgesAndBarriersModBlocks.FLUID_BARRIER) && state.getValue(BEAM).direction == direction;
	}

	/** Potencia con que llega a esa posicion un haz que va hacia ese lado, o 0 si no llega ninguno. */
	private static int power(BlockGetter level, BlockPos pos, Direction direction) {
		BlockPos.MutableBlockPos behind = pos.mutable();
		int longest = ForerunnerConfig.maxLightLength();
		for (int distance = 1; distance <= longest; distance++) {
			BlockState state = level.getBlockState(behind.move(direction.getOpposite()));
			if (isWire(state))
				return state.getValue(LightWireBlock.FACING) == direction ? state.getValue(LightWireBlock.LIGHTPOWER) - distance : 0;
			if (state.is(ForerunnerBridgesAndBarriersModBlocks.LIGHT_POWER_EMITTER_ON))
				return state.getValue(LightPowerEmitterONBlock.FACING) == direction ? longest + 1 - distance : 0;
			if (!carries(state, direction))
				return 0;
		}
		return 0;
	}
}
