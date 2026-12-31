package net.mcreator.fbab.dome;

import net.minecraft.world.MenuProvider;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModSounds;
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
public class DomeEmitterBlockEntity extends BlockEntity implements MenuProvider {
	private int radius = Dome.DEFAULT_RADIUS;
	private int time;
	private final SimpleContainer fuel = new SimpleContainer(1) {
		@Override
		public void setChanged() {
			super.setChanged();
			DomeEmitterBlockEntity.this.setChanged();
		}
	};
	/** Ticks que lleva sobrecalentandose para evaporar el agua, o 0. */
	private int heat;
	@Nullable
	private DomeDrain drain;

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

	SimpleContainer fuel() {
		return fuel;
	}

	boolean isHeating() {
		return heat > 0;
	}

	/** Gasta el polvo de blaze y empieza a sobrecalentarse. Si no hay agua que quitar no gasta nada. */
	boolean evaporate(ServerPlayer player) {
		if (heat > 0 || !(level instanceof ServerLevel server) || !getBlockState().getValue(DomeEmitterBlock.POWERED) || fuel.getItem(0).getCount() < DomeEmitterMenu.FUEL)
			return false;
		DomeReach reach = DomeFields.get(server).closed(worldPosition);
		List<DomeTunnel> tunnels = DomeFields.get(server).closedTunnels(worldPosition);
		if (reach != null && DomeDrain.find(server, reach).isEmpty() || !tunnels.isEmpty() && DomeDrain.find(server, tunnels).isEmpty()) {
			player.sendOverlayMessage(Component.translatable("gui.forerunner_bridges_and_barriers.dome_emitter.dry"));
			player.closeContainer();
			return false;
		}
		fuel.removeItem(0, DomeEmitterMenu.FUEL);
		heat = 1;
		setChanged();
		return true;
	}

	private void overheat(ServerLevel level, BlockState state) {
		if (!state.getValue(DomeEmitterBlock.POWERED)) {
			// Se ha apagado o ha caido: se queda a medias.
			heat = 0;
			drain = null;
			setChanged();
			return;
		}
		if (drain != null) {
			if (drain.tick(level)) {
				heat = 0;
				drain = null;
				setChanged();
			}
			return;
		}
		DomeReach reach = DomeFields.get(level).closed(worldPosition);
		List<DomeTunnel> tunnels = DomeFields.get(level).closedTunnels(worldPosition);
		if (heat < Dome.HEAT_TICKS) {
			if (heat % 15 == 1)
				level.playSound(null, worldPosition, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 1.5f, 0.7f + 0.2f * (heat / 15));
			if (heat % 20 == 1)
				send(level, reach, tunnels, heat);
			heat++;
		} else if (reach != null || !tunnels.isEmpty()) {
			drain = reach != null ? new DomeDrain(level, reach) : new DomeDrain(level, tunnels);
			send(level, reach, tunnels, Dome.HEAT_TICKS);
			level.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 3, 0.6f);
			level.playSound(null, worldPosition, ForerunnerBridgesAndBarriersModSounds.ENERGY_BRIDGE_ACTIVATION, SoundSource.BLOCKS, 3, 1.5f);
			drain.tick(level);
		}
	}

	private void send(ServerLevel level, @Nullable DomeReach reach, List<DomeTunnel> tunnels, int age) {
		List<BlockPos> emitters = reach != null ? reach.union().stream().map(Dome::center).toList() : tunnels.isEmpty() ? List.of(worldPosition) : tunnels.stream().map(DomeTunnel::center).toList();
		DomeHeatPayload payload = new DomeHeatPayload(emitters, age);
		PacketDistributor.sendToPlayersTrackingChunk(level, ChunkPos.containing(worldPosition), payload);
	}

	@Override
	public void onLoad() {
		super.onLoad();
		if (level.isClientSide())
			net.mcreator.fbab.compat.ClientEvents.loaded(this);
	}

	@Override
	public void preRemoveSideEffects(BlockPos pos, BlockState state) {
		super.preRemoveSideEffects(pos, state);
		if (level != null)
			Containers.dropContents(level, pos, fuel);
	}

	@Override
	public Component getDisplayName() {
		return Component.translatable("gui.forerunner_bridges_and_barriers.dome_emitter.title");
	}

	@Override
	public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
		return new DomeEmitterMenu(id, inventory, this);
	}

	/** El menu necesita saber de que emisor es. Va aqui para que llegue tambien cuando lo abre un espectador. */
	@Override
	public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
		buffer.writeBlockPos(worldPosition);
	}

	void serverTick(ServerLevel level, BlockState state) {
		DomeFields.get(level).update(level, worldPosition, state.getValue(DomeEmitterBlock.POWERED) ? radius : 0, time++ & 0xFFFFFF);
		if (heat > 0)
			overheat(level, state);
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		radius = Dome.clampRadius(input.getIntOr("radius", Dome.DEFAULT_RADIUS));
		heat = input.getIntOr("heat", 0);
		fuel.setItem(0, input.read("fuel", ItemStack.CODEC).orElse(ItemStack.EMPTY));
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putInt("radius", radius);
		if (heat > 0)
			output.putInt("heat", heat);
		if (!fuel.isEmpty())
			output.store("fuel", ItemStack.CODEC, fuel.getItem(0));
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
