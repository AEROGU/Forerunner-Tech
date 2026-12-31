package net.mcreator.fbab.compat;

import net.minecraft.client.Minecraft;

public final class Sections {
	private Sections() {
	}

	/** Vuelve a construir las mallas de esas secciones. */
	public static void setRangeDirty(int x0, int y0, int z0, int x1, int y1, int z1) {
		for (int x = x0; x <= x1; x++) {
			for (int y = y0; y <= y1; y++) {
				for (int z = z0; z <= z1; z++)
					Minecraft.getInstance().levelRenderer.setSectionDirty(x, y, z);
			}
		}
	}
}
