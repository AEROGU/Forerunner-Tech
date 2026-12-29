package net.mcreator.fbab.door;

import java.util.function.Consumer;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Avisa al cliente de que las hojas empiezan a moverse. No guarda nada. */
public class ForerunnerDoorBlockEntity extends BlockEntity {
	/** Lo pone el cliente: el servidor no dibuja. */
	public static Consumer<ForerunnerDoorBlockEntity> moved = door -> {
	};

	public ForerunnerDoorBlockEntity(BlockPos pos, BlockState state) {
		super(DoorContent.DOOR_ENTITY, pos, state);
	}

	@Override
	public void setBlockState(BlockState state) {
		boolean starts = state.getValue(ForerunnerDoorBlock.MOVING) && !getBlockState().getValue(ForerunnerDoorBlock.MOVING);
		super.setBlockState(state);
		if (starts && level != null && level.isClientSide())
			moved.accept(this);
	}
}
