package net.mcreator.fbab.dome;

import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModSounds;
import net.mcreator.fbab.shield.LightShields;

/** Emisor de domo: con senal de redstone levanta un campo a su alrededor. El radio se elige con clic derecho. */
public class DomeEmitterBlock extends Block implements EntityBlock {
	public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
	private static final VoxelShape SHAPE = Shapes.or(box(0, 0, 0, 16, 5, 16), box(3, 5, 3, 13, 8, 13), box(5, 8, 5, 11, 14, 11));

	/** Abre la interfaz. Lo asigna el cliente: aqui no se pueden nombrar sus clases. */
	public static Consumer<BlockPos> screenOpener = pos -> {
	};

	public DomeEmitterBlock(BlockBehaviour.Properties properties) {
		super(properties.sound(BlockSoundSets.METAL).strength(5f, 10f).requiresCorrectToolForDrops().noOcclusion().lightLevel(state -> state.getValue(POWERED) ? 12 : 0).isRedstoneConductor((state, level, pos) -> false));
		registerDefaultState(stateDefinition.any().setValue(POWERED, false));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(POWERED);
	}

	@Override
	public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
		return SHAPE;
	}

	@Override
	protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
		if (level.isClientSide())
			screenOpener.accept(pos);
		return InteractionResult.SUCCESS;
	}

	@Override
	public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
		super.onPlace(state, level, pos, oldState, moving);
		if (!oldState.is(this))
			level.scheduleTick(pos, this, 2);
	}

	@Override
	public void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, @Nullable Orientation orientation, boolean moving) {
		super.neighborChanged(state, level, pos, neighbor, orientation, moving);
		if (level instanceof ServerLevel server)
			checkSignal(state, server, pos);
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		checkSignal(state, level, pos);
	}

	/** Lo enciende o lo apaga segun su senal. Sobrecargado, sigue apagado aunque la tenga. */
	public static void checkSignal(BlockState state, ServerLevel level, BlockPos pos) {
		boolean powered = level.hasNeighborSignal(pos) && !LightShields.get(level).isOverloaded(pos);
		if (powered == state.getValue(POWERED))
			return;
		level.setBlock(pos, state.setValue(POWERED, powered), UPDATE_CLIENTS);
		SoundEvent sound = powered ? ForerunnerBridgesAndBarriersModSounds.ENERGY_BRIDGE_ACTIVATION : ForerunnerBridgesAndBarriersModSounds.ENERGY_BRIDGE_DEACTIVATION;
		level.playSound(null, pos, sound, SoundSource.BLOCKS, 2, 1);
	}

	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moving) {
		super.affectNeighborsAfterRemoval(state, level, pos, moving);
		DomeFields.get(level).remove(level, pos);
	}

	@Override
	public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
		return new DomeEmitterBlockEntity(pos, state);
	}

	@Override
	@Nullable
	public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
		if (level.isClientSide() || type != DomeContent.EMITTER_ENTITY)
			return null;
		return (tickLevel, pos, tickState, entity) -> ((DomeEmitterBlockEntity) entity).serverTick((ServerLevel) tickLevel, tickState);
	}
}
