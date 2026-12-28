package net.mcreator.fbab.dome;

import java.util.Arrays;

/** La forma mas barata de separar dos nodos de una red (algoritmo de Dinic). */
final class MinCut {
	/** Pasos que se dan como mucho. Se cuentan, en vez de medir el tiempo, para que cliente y servidor lleguen a lo mismo. */
	private static final int MAX_WORK = 2_500_000;
	private int work;
	private final int[] first, next, to, room, level, turn;
	private final boolean[] end;
	private int edges;

	MinCut(int nodes, int connections) {
		first = new int[nodes];
		Arrays.fill(first, -1);
		level = new int[nodes];
		turn = new int[nodes];
		end = new boolean[nodes];
		next = new int[2 * connections];
		to = new int[2 * connections];
		room = new int[2 * connections];
	}

	void connect(int a, int b, int cost) {
		add(a, b, cost);
		add(b, a, 0);
	}

	private void add(int a, int b, int cost) {
		to[edges] = b;
		room[edges] = cost;
		next[edges] = first[a];
		first[a] = edges++;
	}

	/** Busca el corte. Devuelve false si cuesta tanto como el limite, porque no se pueden separar, o si da demasiado trabajo. */
	boolean solve(int start, int finish, int limit) {
		int[] queue = new int[first.length], path = new int[first.length];
		long total = 0;
		while (spread(start, finish, queue)) {
			if (work > MAX_WORK)
				return false;
			System.arraycopy(first, 0, turn, 0, first.length);
			int depth = 0, node = start;
			while (true) {
				if (node == finish) {
					int least = limit;
					for (int i = 0; i < depth; i++)
						least = Math.min(least, room[path[i]]);
					total += least;
					if (total >= limit)
						return false;
					int back = 0;
					for (int i = depth - 1; i >= 0; i--) {
						room[path[i]] -= least;
						room[path[i] ^ 1] += least;
						if (room[path[i]] == 0)
							back = i;
					}
					depth = back;
					node = to[path[back] ^ 1];
				}
				int edge = turn[node];
				while (edge >= 0 && (room[edge] == 0 || level[to[edge]] != level[node] - 1))
					edge = next[edge];
				turn[node] = edge;
				work++;
				if (edge >= 0) {
					path[depth++] = edge;
					node = to[edge];
				} else if (depth == 0) {
					break;
				} else {
					level[node] = Integer.MAX_VALUE;
					node = to[path[--depth] ^ 1];
				}
			}
		}
		// Desde el final hacia atras: entre los cortes iguales, el que deja mas dentro.
		int count = 0;
		queue[count++] = finish;
		end[finish] = true;
		for (int i = 0; i < count; i++) {
			for (int edge = first[queue[i]]; edge >= 0; edge = next[edge]) {
				if (room[edge ^ 1] > 0 && !end[to[edge]]) {
					end[to[edge]] = true;
					queue[count++] = to[edge];
				}
			}
		}
		return true;
	}

	/** Si, hecho el corte, ese nodo queda del lado del final. */
	boolean reachesEnd(int node) {
		return end[node];
	}

	/** Lo lejos que esta cada nodo del final. Se cuenta desde el, para no perderse luego por donde no hay salida. */
	private boolean spread(int start, int finish, int[] queue) {
		Arrays.fill(level, Integer.MAX_VALUE);
		level[finish] = 0;
		queue[0] = finish;
		for (int i = 0, count = 1; i < count && level[queue[i]] < level[start]; i++) {
			work += 8;
			for (int edge = first[queue[i]]; edge >= 0; edge = next[edge]) {
				if (room[edge ^ 1] > 0 && level[to[edge]] == Integer.MAX_VALUE) {
					level[to[edge]] = level[queue[i]] + 1;
					queue[count++] = to[edge];
				}
			}
		}
		return level[start] < Integer.MAX_VALUE;
	}
}
