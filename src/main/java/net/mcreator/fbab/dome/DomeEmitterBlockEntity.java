package net.mcreator.fbab.dome;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Guarda el radio elegido y mantiene al dia el campo de su domo. */
public class DomeEmitterBlockEntity extends BlockEntity {
	private int radius = Dome.DEFAULT_RADIUS;
	private int time;

	public DomeEmitterBlockEntity(BlockPos pos, BlockState state) {
		super(DomeContent.EMITTER_ENTITY, pos, state);
	}

	public int radius() {
		return radius;
	}

	public void setRadius(int value) {
		int clamped = Dome.clampRadius(value);
		if (clamped == radius)
			return;
		radius = clamped;
		setChanged();
		if (level != null)
			level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
	}

	void serverTick(ServerLevel level, BlockState state) {
		DomeFields.get(level).update(level, worldPosition, state.getValue(DomeEmitterBlock.POWERED) ? radius : 0, time++ & 0xFFFFFF);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		radius = Dome.clampRadius(input.getIntOr("radius", Dome.DEFAULT_RADIUS));
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putInt("radius", radius);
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
