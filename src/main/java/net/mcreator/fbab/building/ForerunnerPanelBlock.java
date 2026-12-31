package net.mcreator.fbab.building;

import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Interruptor empotrado en la pared, con un holograma flotando delante. Dos puestos uno encima del otro se
 * unen en un solo panel: comparten el holograma y el estado.
 *
 * Funciona como palanca o, si se elige en su menu, como boton: al pulsarlo cambia y vuelve solo a su estado
 * base, apagado o encendido, y las barras de su holograma muestran lo que falta.
 *
 * El holograma es parte del modelo, sin nada que dibujar ni calcular por fotograma.
 */
public class ForerunnerPanelBlock extends Block implements EntityBlock {
	public enum Part implements StringRepresentable {
		SINGLE("single"), LOWER("lower"), UPPER("upper");

		private final String name;

		Part(String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return name;
		}

		/** Hacia donde esta su otra mitad. */
		@Nullable
		Direction partner() {
			return this == SINGLE ? null : this == LOWER ? Direction.UP : Direction.DOWN;
		}

		/** La mitad que es quien tiene a la otra en esa direccion. */
		static Part toward(Direction partner) {
			return partner == Direction.UP ? LOWER : UPPER;
		}
	}

	public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
	public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);
	/** En modo boton. */
	public static final BooleanProperty TIMED = BooleanProperty.create("timed");
	/** Barras de la cuenta atras que siguen encendidas; ninguna si no esta contando. */
	public static final int BARS = 8;
	public static final IntegerProperty LEFT = IntegerProperty.create("left", 0, BARS);

	/** Abre el menu. Lo pone el cliente: el servidor no tiene interfaces. */
	public static Consumer<BlockPos> screenOpener = pos -> {
	};

	public ForerunnerPanelBlock(BlockBehaviour.Properties properties) {
		// Como el conductor: si dejara pasar senales ajenas, se confundirian con la suya.
		super(properties.forceSolidOn().isRedstoneConductor((state, level, pos) -> false));
		registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false).setValue(PART, Part.SINGLE).setValue(TIMED, false).setValue(LEFT, 0));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(FACING, POWERED, PART, TIMED, LEFT);
	}

	/** Lo que comparten las dos mitades. */
	private static BlockState copy(BlockState from, BlockState to) {
		return to.setValue(POWERED, from.getValue(POWERED)).setValue(TIMED, from.getValue(TIMED)).setValue(LEFT, from.getValue(LEFT));
	}

	/** Mira a quien lo pone, y se une al panel suelto que tenga debajo o, si no, encima. */
	@Override
	public BlockState getStateForPlacement(BlockPlaceContext context) {
		BlockState state = defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
		for (Direction side : new Direction[] {Direction.DOWN, Direction.UP}) {
			BlockState other = context.getLevel().getBlockState(context.getClickedPos().relative(side));
			if (other.is(this) && other.getValue(PART) == Part.SINGLE && other.getValue(FACING) == state.getValue(FACING))
				return copy(other, state.setValue(PART, Part.toward(side)));
		}
		return state;
	}

	/** Al unirse a otro, toma tambien su tiempo. */
	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (!level.isClientSide())
			copyPartner(level, pos, state);
	}

	/** Un panel suelto se une al que acaban de poner a su lado; una mitad copia lo que haga la otra, y se suelta si desaparece. */
	@Override
	protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
		if (direction.getAxis() == Direction.Axis.Y) {
			boolean joined = neighbor.is(this) && neighbor.getValue(FACING) == state.getValue(FACING) && neighbor.getValue(PART).partner() == direction.getOpposite();
			Direction partner = state.getValue(PART).partner();
			if (joined && (partner == null || partner == direction))
				return copy(neighbor, state.setValue(PART, Part.toward(direction)));
			if (partner == direction) {
				// La cuenta atras la llevaba la otra mitad.
				if (isCounting(state))
					level.scheduleTick(pos, this, 1);
				return state.setValue(PART, Part.SINGLE);
			}
		}
		return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
	}

	/** Solo por delante, donde esta el holograma: por los otros lados se pueden pegar bloques como a cualquier otro. */
	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (hit.getDirection() != state.getValue(FACING))
			return InteractionResult.PASS;
		if (!level.isClientSide()) {
			// Como boton, pulsarlo otra vez vuelve a empezar la cuenta.
			if (state.getValue(TIMED)) {
				boolean restsOn = restsOn(state);
				count(level, pos, state, restsOn, entity(level, pos).seconds());
				playSwitch(level, pos, player, !restsOn);
			} else {
				boolean on = !state.getValue(POWERED);
				// La otra mitad se entera por updateShape.
				level.setBlock(pos, state.setValue(POWERED, on), UPDATE_ALL);
				playSwitch(level, pos, player, on);
			}
		}
		return InteractionResult.SUCCESS;
	}

	private static void playSwitch(Level level, BlockPos pos, @Nullable Player player, boolean on) {
		level.playSound(null, pos, on ? BuildingContent.PANEL_ON : BuildingContent.PANEL_OFF, SoundSource.BLOCKS, 0.6f, 1);
		level.gameEvent(player, on ? GameEvent.BLOCK_ACTIVATE : GameEvent.BLOCK_DEACTIVATE, pos);
	}

	/** Agachado abre el menu, salvo con un bloque en la mano, que se coloca. Va antes que el uso normal para que valga con cualquier otro objeto. */
	static InteractionResult openMenu(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
		BlockState state = level.getBlockState(hit.getBlockPos());
		if (!(state.getBlock() instanceof ForerunnerPanelBlock) || hand != InteractionHand.MAIN_HAND || !player.isSecondaryUseActive() || !player.mayBuild() || player.isSpectator() || hit.getDirection() != state.getValue(FACING) || player.getMainHandItem().getItem() instanceof BlockItem)
			return InteractionResult.PASS;
		if (level.isClientSide())
			screenOpener.accept(hit.getBlockPos());
		return InteractionResult.SUCCESS;
	}

	void configure(Level level, BlockPos pos, boolean timed, boolean restsOn, int seconds) {
		BlockState state = level.getBlockState(pos);
		boolean wasOn = state.getValue(POWERED), leverOn = !state.getValue(TIMED) && wasOn;
		setTime(level, pos, state, seconds, 0);
		if (timed && (isCounting(state) || leverOn && !restsOn)) {
			count(level, pos, state.setValue(TIMED, true), restsOn, seconds);
		} else {
			// Si pasa a palanca, se queda como estaba.
			level.setBlock(pos, state.setValue(TIMED, timed).setValue(LEFT, 0).setValue(POWERED, timed ? restsOn : wasOn), UPDATE_ALL);
		}
		boolean on = level.getBlockState(pos).getValue(POWERED);
		if (on != wasOn)
			playSwitch(level, pos, null, on);
	}

	private static boolean isCounting(BlockState state) {
		return state.getValue(TIMED) && state.getValue(LEFT) > 0;
	}

	/** El estado base de un boton: como esta en reposo, y al reves de como esta mientras cuenta. */
	public static boolean restsOn(BlockState state) {
		return state.getValue(TIMED) && state.getValue(POWERED) != isCounting(state);
	}

	private static ForerunnerPanelBlockEntity entity(Level level, BlockPos pos) {
		return level.getBlockEntity(pos) instanceof ForerunnerPanelBlockEntity panel ? panel : new ForerunnerPanelBlockEntity(pos, level.getBlockState(pos));
	}

	/** De las dos mitades, la que lleva la cuenta: la de abajo. */
	private static BlockPos master(BlockState state, BlockPos pos) {
		return state.getValue(PART) == Part.UPPER ? pos.below() : pos;
	}

	private static void setTime(Level level, BlockPos pos, BlockState state, int seconds, long until) {
		Direction partner = state.getValue(PART).partner();
		for (BlockPos half : partner == null ? new BlockPos[] {pos} : new BlockPos[] {pos, pos.relative(partner)})
			if (level.getBlockEntity(half) instanceof ForerunnerPanelBlockEntity panel) {
				panel.set(seconds, until);
				BlockState now = level.getBlockState(half);
				level.sendBlockUpdated(half, now, now, UPDATE_CLIENTS);
			}
	}

	private void copyPartner(Level level, BlockPos pos, BlockState state) {
		Direction partner = state.getValue(PART).partner();
		if (partner != null && level.getBlockEntity(pos.relative(partner)) instanceof ForerunnerPanelBlockEntity other)
			setTime(level, pos, state, other.seconds(), other.until());
		if (isCounting(state))
			level.scheduleTick(master(state, pos), this, 1);
	}

	/** Deja su estado base y empieza la cuenta atras. */
	private void count(Level level, BlockPos pos, BlockState state, boolean restsOn, int seconds) {
		int duration = Math.clamp(seconds, ForerunnerPanelBlockEntity.MIN_SECONDS, ForerunnerPanelBlockEntity.MAX_SECONDS) * 20;
		setTime(level, pos, state, seconds, level.getGameTime() + duration);
		level.setBlock(pos, state.setValue(POWERED, !restsOn).setValue(LEFT, BARS), UPDATE_ALL);
		// Fuera el aviso de una cuenta anterior, que podia ser mas larga.
		if (level instanceof ServerLevel server)
			server.getBlockTicks().clearArea(new BoundingBox(master(state, pos)));
		level.scheduleTick(master(state, pos), this, delay(duration, duration, BARS));
	}

	/** Ticks que faltan para que se apague la barra siguiente. */
	private static int delay(int remaining, int duration, int bars) {
		return Math.max(1, remaining - (bars - 1) * duration / BARS);
	}

	/** Calcula las barras con la hora, y no una a una, para que valga aunque se pulse otra vez o se rompa una mitad. */
	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (!isCounting(state) || state.getValue(PART) == Part.UPPER)
			return;
		if (entity(level, pos).until() == 0 && state.getValue(PART) != Part.SINGLE && level.getBlockEntity(pos.above()) instanceof ForerunnerPanelBlockEntity other && other.until() != 0)
			setTime(level, pos, state, other.seconds(), other.until());
		ForerunnerPanelBlockEntity panel = entity(level, pos);
		int duration = panel.duration(), remaining = (int) Math.clamp(panel.until() - level.getGameTime(), 0, duration), bars = Math.ceilDiv(remaining * BARS, duration);
		if (bars == 0) {
			boolean restsOn = restsOn(state);
			level.setBlock(pos, state.setValue(POWERED, restsOn).setValue(LEFT, 0), UPDATE_ALL);
			playSwitch(level, pos, null, restsOn);
			return;
		}
		if (bars != state.getValue(LEFT))
			level.setBlock(pos, state.setValue(LEFT, bars), UPDATE_CLIENTS);
		level.scheduleTick(pos, this, delay(remaining, duration, bars));
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new ForerunnerPanelBlockEntity(pos, state);
	}

	@Override
	protected boolean isSignalSource(BlockState state) {
		return true;
	}

	@Override
	protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(POWERED) ? 15 : 0;
	}

	/** Como una palanca, alimenta tambien el bloque en el que se apoya: el de detras. */
	@Override
	protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
		return state.getValue(POWERED) && direction == state.getValue(FACING) ? 15 : 0;
	}

	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(state, level, pos, oldState, moving);
		if (!level.isClientSide() && state.getValue(POWERED) != (oldState.is(this) && oldState.getValue(POWERED)))
			notifySignal(state, level, pos);
	}

	@Override
	protected void onRemove(BlockState state, Level world, BlockPos pos, BlockState newState, boolean moving) {
		super.onRemove(state, world, pos, newState, moving);
		if (!(world instanceof ServerLevel level) || state.is(newState.getBlock()))
			return;
		if (state.getValue(POWERED))
			notifySignal(state, level, pos);
	}

	private void notifySignal(BlockState state, Level level, BlockPos pos) {
		level.updateNeighborsAt(pos, this);
		level.updateNeighborsAt(pos.relative(state.getValue(FACING).getOpposite()), this);
	}

	@Override
	protected BlockState rotate(BlockState state, Rotation rotation) {
		return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
	}

	@Override
	protected BlockState mirror(BlockState state, Mirror mirror) {
		return state.rotate(mirror.getRotation(state.getValue(FACING)));
	}
}
