package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.joml.Vector3f;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import net.mcreator.fbab.dome.Dome;

/**
 * Superficie lisa de un domo, dividida en trozos de un bloque mas o menos.
 *
 * Es un cubo hinchado hasta hacerlo esfera, para que la textura no se deforme en los polos.
 * Donde entra en otro domo se recorta: dos esferas se cortan siempre en un plano, asi que las
 * dos mitades encajan. No se modifica una vez creada: la leen tambien los hilos de los chunks.
 */
final class DomeMesh {
	/** Trozos agrupados por la posicion de campo que les toca, que es la que los dibuja. */
	final Map<Long, List<Patch>> byCell = new HashMap<>();
	final List<Patch> patches = new ArrayList<>();
	final Dome dome;

	/** Un punto de la superficie, relativo al centro del emisor, con su sitio en la textura. */
	record Vertex(float x, float y, float z, float u, float v) {
		private static Vertex between(Vertex a, Vertex b, float t) {
			return new Vertex(Mth.lerp(t, a.x, b.x), Mth.lerp(t, a.y, b.y), Mth.lerp(t, a.z, b.z), Mth.lerp(t, a.u, b.u), Mth.lerp(t, a.v, b.v));
		}
	}

	/** Un plano: queda lo que cumple x*px + y*py + z*pz <= limit. */
	record Cut(float x, float y, float z, float limit) {
		private float excess(Vertex p) {
			return p.x * x + p.y * y + p.z * z - limit;
		}
	}

	/**
	 * @param corners el trozo entero, visto desde fuera en sentido antihorario
	 * @param shape   lo que queda tras los recortes
	 * @param column  columna y fila dentro de su cara del cubo; situan el patron con que se desintegra
	 * @param cell    posicion de campo a la que pertenece
	 */
	record Patch(Vertex[] corners, List<Vertex> shape, Vector3f middle, int column, int row, long cell) {
	}

	/** Trozos agrupados por su distancia a la cima, en bloques, siguiendo la superficie. */
	final List<List<Patch>> rings = new ArrayList<>();
	private final List<Cut> cuts = new ArrayList<>();

	DomeMesh(Dome dome, Collection<Dome> others) {
		this.dome = dome;
		BlockPos center = dome.center();
		List<Dome> union = new ArrayList<>();
		union.add(dome);
		for (Dome other : others) {
			if (!other.overlaps(dome) || other.center().equals(center))
				continue;
			union.add(other);
			float dx = other.center().getX() - center.getX(), dy = other.center().getY() - center.getY(), dz = other.center().getZ() - center.getZ();
			float distance = dx * dx + dy * dy + dz * dz;
			cuts.add(new Cut(dx, dy, dz, (dome.radius() * dome.radius() + distance - other.radius() * other.radius()) / 2));
		}
		int divisions = Math.max(4, Math.round(dome.radius() * Mth.HALF_PI));
		for (int face = 0; face < 6; face++) {
			for (int column = 0; column < divisions; column++) {
				for (int row = 0; row < divisions; row++)
					addPatch(face, column, row, divisions, union);
			}
		}
	}

	private void addPatch(int face, int column, int row, int divisions, List<Dome> union) {
		Vertex[] corners = {corner(face, column, row, 0, 0, divisions), corner(face, column, row, 0, 1, divisions), corner(face, column, row, 1, 1, divisions), corner(face, column, row, 1, 0, divisions)};
		List<Vertex> shape = List.of(corners);
		for (Cut cut : cuts)
			shape = clip(shape, cut);
		if (shape.size() < 3)
			return;
		Vector3f middle = new Vector3f();
		for (Vertex vertex : shape)
			middle.add(vertex.x, vertex.y, vertex.z);
		middle.div(shape.size());
		Patch patch = new Patch(corners, shape, middle, column, row, nearestCell(middle, union));
		patches.add(patch);
		int ring = (int) fromTop(middle.y);
		while (rings.size() <= ring)
			rings.add(new ArrayList<>());
		rings.get(ring).add(patch);
		byCell.computeIfAbsent(patch.cell, key -> new ArrayList<>()).add(patch);
	}

	/** Distancia a la cima, siguiendo la superficie, de un punto que esta a esa altura. */
	float fromTop(float y) {
		return (float) Math.acos(Math.clamp(y / dome.radius(), -1, 1)) * dome.radius();
	}

	private Vertex corner(int face, int column, int row, int right, int down, int divisions) {
		// Con la tangente todos los trozos salen casi del mismo tamano.
		float a = (float) Math.tan(((column + right) * 2f / divisions - 1) * Math.PI / 4), b = (float) Math.tan((1 - (row + down) * 2f / divisions) * Math.PI / 4);
		Vector3f point = switch (face) {
			case 0 -> new Vector3f(a, b, 1);
			case 1 -> new Vector3f(1, b, -a);
			case 2 -> new Vector3f(-a, b, -1);
			case 3 -> new Vector3f(-1, b, a);
			case 4 -> new Vector3f(a, 1, -b);
			default -> new Vector3f(a, -1, b);
		};
		point.normalize(dome.radius());
		// El dibujo de la textura avanza hacia v = 0: esa es la parte de abajo de cada trozo. En las
		// caras de arriba y de abajo del cubo, "abajo" es alejarse de la cima o acercarse al fondo.
		int fromLeft = 2 * column + 1 - divisions, fromTop = 2 * row + 1 - divisions;
		boolean sideways = face >= 4 && Math.abs(fromLeft) > Math.abs(fromTop);
		int along = sideways ? right : down;
		boolean forward = face < 4 || (sideways ? fromLeft : fromTop) > 0 == (face == 4);
		return new Vertex(point.x, point.y, point.z, sideways ? down : right, forward ? 1 - along : along);
	}

	static List<Vertex> clip(List<Vertex> shape, Cut cut) {
		List<Vertex> result = null;
		int size = shape.size();
		for (int i = 0; i < size; i++) {
			Vertex a = shape.get(i), b = shape.get((i + 1) % size);
			float da = cut.excess(a), db = cut.excess(b);
			if (result == null && (da > 0 || db > 0))
				result = new ArrayList<>(shape.subList(0, i));
			if (result == null)
				continue;
			if (da <= 0)
				result.add(a);
			if (da <= 0 != db <= 0)
				result.add(Vertex.between(a, b, da / (da - db)));
		}
		return result == null ? shape : result;
	}

	/** Si un punto de un trozo entero queda dentro de los recortes. */
	boolean keeps(float x, float y, float z) {
		for (Cut cut : cuts) {
			if (x * cut.x + y * cut.y + z * cut.z > cut.limit)
				return false;
		}
		return true;
	}

	private long nearestCell(Vector3f middle, List<Dome> union) {
		BlockPos center = dome.center();
		int x = Math.round(middle.x), y = Math.round(middle.y), z = Math.round(middle.z);
		long best = BlockPos.asLong(center.getX() + x, center.getY() + y, center.getZ() + z);
		float nearest = Float.MAX_VALUE;
		for (int dx = -1; dx <= 1; dx++) {
			for (int dy = -1; dy <= 1; dy++) {
				for (int dz = -1; dz <= 1; dz++) {
					float distance = middle.distanceSquared(x + dx, y + dy, z + dz);
					int cx = center.getX() + x + dx, cy = center.getY() + y + dy, cz = center.getZ() + z + dz;
					if (distance < nearest && Dome.isShell(union, cx, cy, cz)) {
						nearest = distance;
						best = BlockPos.asLong(cx, cy, cz);
					}
				}
			}
		}
		return best;
	}
}
