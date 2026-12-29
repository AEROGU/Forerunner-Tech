package net.mcreator.fbab.building;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Lo que tarda un panel en modo boton en volver a su estado base, y cuando lo hace. Las dos mitades de uno doble guardan lo mismo. */
public class ForerunnerPanelBlockEntity extends BlockEntity {
	public static final int MIN_SECONDS = 1, MAX_SECONDS = 60, DEFAULT_SECONDS = 5;

	private int seconds = DEFAULT_SECONDS;
	/** Tick de la partida en el que vuelve, o 0 si no lo sabe. */
	private long until;

	public ForerunnerPanelBlockEntity(BlockPos pos, BlockState state) {
		super(BuildingContent.PANEL_ENTITY, pos, state);
	}

	public int seconds() {
		return seconds;
	}

	int duration() {
		return seconds * 20;
	}

	long until() {
		return until;
	}

	void set(int newSeconds, long newUntil) {
		seconds = Math.clamp(newSeconds, MIN_SECONDS, MAX_SECONDS);
		until = newUntil;
		setChanged();
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		seconds = Math.clamp(input.getIntOr("seconds", DEFAULT_SECONDS), MIN_SECONDS, MAX_SECONDS);
		until = input.getLongOr("until", 0);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putInt("seconds", seconds);
		output.putLong("until", until);
	}

	@Override
	public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
		return saveCustomOnly(registries);
	}

	@Override
	@Nullable
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}
}
