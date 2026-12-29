package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.door.ForerunnerDoorBlock;

/**
 * Las piezas de la puerta: poligonos vistos de frente y con grosor, iguales por delante y por detras. Se miden en
 * bloques desde la esquina inferior izquierda: x a la derecha, y hacia arriba y d hacia el fondo.
 *
 * Solo se describe la mitad izquierda de la puerta alta; la otra es su reflejo, y la baja tiene las mismas
 * piezas con lo de en medio mas corto. Las texturas estan dibujadas sobre estas medidas.
 */
final class DoorShape {
	/** Lo que se aparta cada hoja para quedar escondida en el marco. */
	static final float TRAVEL = 1.33f;
	/** Por donde se cortan las hojas al esconderse: dentro del marco, para que no asomen por la pared. */
	private static final float EDGE = 0.02f;
	/** El brillo va un poco por delante de lo que ilumina. */
	private static final float LIFT = 0.002f;
	private static final float MIDDLE = ForerunnerDoorBlock.COLUMNS / 2f;

	/** Lo que se acorta la puerta baja: hasta que altura mide lo mismo, y cuanto queda de cada tramo. */
	private static final float[] TALL_AT = {0, 1.15f, 2.4f, 2.9f, 3.4f, 4}, SHORT_AT = {0, 1.15f, 1.6f, 2.1f, 2.4f, 3};

	/** Cada pieza: a que profundidad empieza y, despues, sus esquinas. */
	private static final float[][] LEAF_SOLIDS = {
			{0.25f, 0.08f, 0, 1.5f, 0, 1.5f, 3.46f, 0.08f, 3.46f},
			{0.17f, 0.25f, 0, 0.5f, 0, 0.5f, 0.8f, 0.25f, 1},
			{0.17f, 0.25f, 1, 0.5f, 0.8f, 1.08f, 2.62f, 0.92f, 2.9f},
			{0.17f, 0.92f, 2.9f, 1.08f, 2.62f, 1.5f, 2.62f, 1.5f, 2.9f},
			{0.19f, 1.28f, 0.74f, 1.5f, 0.62f, 1.5f, 2.4f, 1.24f, 2.4f, 1.16f, 2.24f, 1.16f, 0.98f},
			{0.2f, 0.62f, 0.14f, 1.38f, 0.14f, 1.38f, 0.4f, 1.04f, 0.74f, 0.62f, 0.74f}};
	private static final float[][] FRAME_SOLIDS = {
			{0.0625f, 0, 0, 0.1875f, 0, 0.1875f, 2.3f, 0, 2.3f},
			{0.0625f, 0, 2.3f, 0.1875f, 2.3f, 0.7f, 3.4f, 0, 3.4f},
			{0.0625f, 1.5f, 4, 0, 4, 0, 3.4f, 0.7f, 3.4f, 1.5f, 3.4f},
			{-0.03f, 0.07f, 0, 0.1875f, 0, 0.1875f, 2.3f, 0.07f, 2.34f},
			{-0.03f, 0.07f, 2.34f, 0.1875f, 2.3f, 0.7f, 3.4f, 0.62f, 3.53f},
			{-0.03f, 0.62f, 3.53f, 0.7f, 3.4f, 1.5f, 3.4f, 1.5f, 3.53f},
			{-0.03f, 1.3f, 3.6f, 1.5f, 3.6f, 1.5f, 3.9f, 1.22f, 3.9f}};

	enum Skin {
		/** El dibujo de la puerta entera, el cemento de los cantos y las lineas de luz. */
		FRONT, STONE, GLOW
	}

	/** Un trozo que no se sale de un bloque. Por cada esquina: x, y, d, u, v. */
	record Face(int column, int row, Skin skin, float nx, float ny, float nd, List<float[]> corners) {
		Direction side(Direction facing) {
			Direction right = ForerunnerDoorBlock.right(facing);
			if (Math.abs(nd) > 0.5f)
				return nd < 0 ? facing : facing.getOpposite();
			if (Math.abs(ny) > Math.abs(nx))
				return ny > 0 ? Direction.UP : Direction.DOWN;
			return nx > 0 ? right : right.getOpposite();
		}
	}

	interface Quad {
		void draw(float[] a, float[] b, float[] c, float[] d);
	}

	private static final DoorShape TALL = new DoorShape(true), SHORT = new DoorShape(false);

	final List<Face> frame = new ArrayList<>(), left = new ArrayList<>(), right = new ArrayList<>();
	private final boolean tall;
	private final int rows;

	static DoorShape of(BlockState state) {
		return state.getValue(ForerunnerDoorBlock.TALL) ? TALL : SHORT;
	}

	private DoorShape(boolean tall) {
		this.tall = tall;
		rows = tall ? ForerunnerDoorBlock.ROWS : ForerunnerDoorBlock.SHORT_ROWS;
		for (float[] solid : FRAME_SOLIDS) {
			add(frame, FRAME_SOLIDS, solid, false, true);
			add(frame, FRAME_SOLIDS, solid, true, true);
		}
		for (float[] solid : LEAF_SOLIDS) {
			add(left, LEAF_SOLIDS, solid, false, false);
			add(right, LEAF_SOLIDS, solid, true, false);
		}
	}

	private float height(float y) {
		int i = 1;
		while (i < TALL_AT.length - 1 && y > TALL_AT[i])
			i++;
		return tall ? y : SHORT_AT[i - 1] + (y - TALL_AT[i - 1]) * (SHORT_AT[i] - SHORT_AT[i - 1]) / (TALL_AT[i] - TALL_AT[i - 1]);
	}

	private void add(List<Face> faces, float[][] solids, float[] solid, boolean mirrored, boolean joined) {
		float front = solid[0], back = 1 - front;
		List<float[]> outline = outline(solid, mirrored);
		// Las piezas mas gruesas: donde comparten un canto con esta, solo se dibuja el suyo. Dos en el mismo plano parpadean.
		List<List<float[]>> thicker = Arrays.stream(solids).filter(other -> other[0] < front).map(other -> outline(other, mirrored)).toList();
		for (int column = 0; column < ForerunnerDoorBlock.COLUMNS; column++)
			for (int row = 0; row < rows; row++) {
				List<float[]> piece = clip(clip(clip(clip(outline, 0, 1, column), 0, -1, -column - 1), 1, 1, row), 1, -1, -row - 1);
				if (piece.size() < 3)
					continue;
				for (Skin skin : new Skin[] {Skin.FRONT, Skin.GLOW}) {
					float lift = skin == Skin.GLOW ? LIFT : 0;
					List<float[]> near = new ArrayList<>(), far = new ArrayList<>();
					for (float[] p : piece) {
						float u = p[0] / ForerunnerDoorBlock.COLUMNS, v = 1 - p[1] / rows;
						near.add(new float[] {p[0], p[1], front - lift, u, v});
						far.add(new float[] {p[0], p[1], back + lift, u, v});
					}
					faces.add(new Face(column, row, skin, 0, 0, -1, near));
					faces.add(new Face(column, row, skin, 0, 0, 1, far.reversed()));
				}
				for (int i = 0; i < piece.size(); i++) {
					float[] a = piece.get(i), b = piece.get((i + 1) % piece.size());
					float dx = b[0] - a[0], dy = b[1] - a[1], length = (float) Math.hypot(dx, dy);
					// Los cortes entre bloques no son cantos, ni el centro de un marco de una sola pieza, ni lo que toca el suelo.
					if (length < 1e-4f || !isEdge(outline, a, b) || thicker.stream().anyMatch(other -> isEdge(other, a, b)) || a[1] < 1e-4f && b[1] < 1e-4f || joined && Math.abs(a[0] - MIDDLE) < 1e-4f && Math.abs(b[0] - MIDDLE) < 1e-4f)
						continue;
					boolean upright = Math.abs(dy) > Math.abs(dx);
					float z0 = Math.clamp(front, 0, 1), z1 = Math.clamp(back, 0, 1), s = upright ? 1 - (a[1] - row) : a[0] - column, t = upright ? 1 - (b[1] - row) : b[0] - column;
					faces.add(new Face(column, row, Skin.STONE, dy / length, -dx / length, 0, List.of(corner(a, front, upright, z0, s), corner(a, back, upright, z1, s), corner(b, back, upright, z1, t), corner(b, front, upright, z0, t))));
				}
			}
	}

	/** Las esquinas, en el sentido contrario a las agujas del reloj, que el reflejo invierte. */
	private List<float[]> outline(float[] solid, boolean mirrored) {
		List<float[]> outline = new ArrayList<>();
		for (int i = 1; i < solid.length; i += 2)
			outline.add(new float[] {mirrored ? 2 * MIDDLE - solid[i] : solid[i], height(solid[i + 1])});
		return mirrored ? outline.reversed() : outline;
	}

	private static float[] corner(float[] p, float d, boolean upright, float depth, float along) {
		return new float[] {p[0], p[1], d, upright ? depth : along, upright ? along : depth};
	}

	private static boolean isEdge(List<float[]> outline, float[] a, float[] b) {
		for (int i = 0; i < outline.size(); i++) {
			float[] p = outline.get(i), q = outline.get((i + 1) % outline.size());
			if (isOn(p, q, a) && isOn(p, q, b))
				return true;
		}
		return false;
	}

	private static boolean isOn(float[] p, float[] q, float[] at) {
		float dx = q[0] - p[0], dy = q[1] - p[1], along = dx * (at[0] - p[0]) + dy * (at[1] - p[1]);
		return Math.abs(dx * (at[1] - p[1]) - dy * (at[0] - p[0])) < 1e-4f && along > -1e-4f && along < dx * dx + dy * dy + 1e-4f;
	}

	/** Lo que queda donde sign * coordenada >= limit. */
	private static List<float[]> clip(List<float[]> shape, int axis, int sign, float limit) {
		List<float[]> kept = new ArrayList<>(shape.size() + 1);
		for (int i = 0; i < shape.size(); i++) {
			float[] a = shape.get(i), b = shape.get((i + 1) % shape.size());
			float da = sign * a[axis] - limit, db = sign * b[axis] - limit;
			if (da >= 0)
				kept.add(a);
			if (da > 0 && db < 0 || da < 0 && db > 0) {
				float[] cut = new float[a.length];
				for (int k = 0; k < cut.length; k++)
					cut[k] = a[k] + (b[k] - a[k]) * da / (da - db);
				kept.add(cut);
			}
		}
		return kept;
	}

	/** La cara, desplazada hacia un lado y sin lo que se sale del marco, en cuadrilateros. */
	static void quads(Face face, float shift, Quad action) {
		List<float[]> shape = face.corners;
		if (shift != 0) {
			shape = new ArrayList<>(shape.size());
			for (float[] p : face.corners)
				shape.add(new float[] {p[0] + shift, p[1], p[2], p[3], p[4]});
			shape = clip(clip(shape, 0, 1, EDGE), 0, -1, EDGE - ForerunnerDoorBlock.COLUMNS);
		}
		for (int i = 1; i + 1 < shape.size(); i += 2)
			action.draw(shape.get(0), shape.get(i), shape.get(i + 1), shape.get(Math.min(i + 2, shape.size() - 1)));
	}

	/** De la puerta al mundo, desde la esquina inferior noroeste de la base. */
	static float x(Direction facing, float[] p) {
		return 0.5f + ForerunnerDoorBlock.right(facing).getStepX() * (p[0] - MIDDLE) - facing.getStepX() * (p[2] - 0.5f);
	}

	static float z(Direction facing, float[] p) {
		return 0.5f + ForerunnerDoorBlock.right(facing).getStepZ() * (p[0] - MIDDLE) - facing.getStepZ() * (p[2] - 0.5f);
	}
}
