package net.mcreator.fbab.dome;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Lo que se guarda en un emisor de domo: el polvo de blaze con el que evapora su agua. */
public class DomeEmitterMenu extends AbstractContainerMenu {
	/** Polvo de blaze que gasta cada vez, y el maximo que cabe. */
	public static final int FUEL = 4;
	public static final int EVAPORATE = 0;
	public static final int FUEL_X = 9, FUEL_Y = 59, INVENTORY_X = 8, INVENTORY_Y = 116;
	private static final Identifier FUEL_ICON = Identifier.withDefaultNamespace("container/slot/brewing_fuel");

	public final BlockPos pos;
	@Nullable
	private final DomeEmitterBlockEntity emitter;
	private final DataSlot busy;

	/** En el cliente. */
	DomeEmitterMenu(int id, Inventory inventory, BlockPos pos) {
		this(id, inventory, pos, null, new SimpleContainer(1));
	}

	DomeEmitterMenu(int id, Inventory inventory, DomeEmitterBlockEntity emitter) {
		this(id, inventory, emitter.getBlockPos(), emitter, emitter.fuel());
	}

	private DomeEmitterMenu(int id, Inventory inventory, BlockPos pos, @Nullable DomeEmitterBlockEntity emitter, Container fuel) {
		super(DomeContent.EMITTER_MENU, id);
		this.pos = pos;
		this.emitter = emitter;
		addSlot(new Slot(fuel, 0, FUEL_X, FUEL_Y, Slot.Section.FUEL) {
			@Override
			public boolean mayPlace(ItemStack stack) {
				return stack.is(Items.BLAZE_POWDER);
			}

			@Override
			public int getMaxStackSize() {
				return FUEL;
			}

			@Override
			public Identifier getNoItemIcon() {
				return FUEL_ICON;
			}
		});
		addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y);
		busy = addDataSlot(emitter == null ? DataSlot.standalone() : new DataSlot() {
			@Override
			public int get() {
				return emitter.isHeating() ? 1 : 0;
			}

			@Override
			public void set(int value) {
			}
		});
	}

	public boolean hasFuel() {
		return slots.getFirst().getItem().getCount() >= FUEL;
	}

	/** Si ya se esta sobrecalentando. */
	public boolean isBusy() {
		return busy.get() != 0;
	}

	@Override
	public boolean clickMenuButton(Player player, int button) {
		if (button != EVAPORATE || emitter == null || !hasFuel() || !player.mayBuild() || !(player instanceof ServerPlayer server) || !emitter.evaporate(server))
			return false;
		server.closeContainer();
		return true;
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		Slot slot = slots.get(index);
		if (!slot.hasItem())
			return ItemStack.EMPTY;
		ItemStack stack = slot.getItem(), before = stack.copy();
		if (index == 0 ? !moveItemStackTo(stack, 1, slots.size(), true) : !moveItemStackTo(stack, 0, 1, false))
			return ItemStack.EMPTY;
		if (stack.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY);
		} else {
			slot.setChanged();
		}
		return before;
	}

	@Override
	public boolean stillValid(Player player) {
		return emitter == null || !emitter.isRemoved() && player.isWithinBlockInteractionRange(pos, 4);
	}
}
