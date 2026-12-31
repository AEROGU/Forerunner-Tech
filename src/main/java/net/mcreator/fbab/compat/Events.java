package net.mcreator.fbab.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;

import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkTicketLevelUpdatedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Avisos del servidor. */
public final class Events {
	/** Lo que se espera a que un chunk que vuelve a hacer falta este listo. */
	private static final int WAIT = 200;

	private Events() {
	}

	/** Al final de cada tick de cada dimension. */
	public static void onLevelTick(Consumer<ServerLevel> action) {
		NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
			if (event.getLevel() instanceof ServerLevel level)
				action.accept(level);
		});
	}

	/** Cuando un chunk pasa a estar disponible: al cargarse, y tambien si seguia en memoria y vuelve a hacer falta. Puede avisar dos veces. */
	public static void onChunkReady(BiConsumer<ServerLevel, LevelChunk> action) {
		Map<ServerLevel, Long2LongMap> waiting = new WeakHashMap<>();
		NeoForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> {
			if (event.getLevel() instanceof ServerLevel level && event.getChunk() instanceof LevelChunk chunk)
				action.accept(level, chunk);
		});
		NeoForge.EVENT_BUS.addListener((ChunkTicketLevelUpdatedEvent event) -> {
			if (!ChunkLevel.isLoaded(event.getOldTicketLevel()) || !isFull(event.getOldTicketLevel()) && isFull(event.getNewTicketLevel()))
				waiting.computeIfAbsent(event.getLevel(), key -> new Long2LongOpenHashMap()).put(event.getChunkPos(), event.getLevel().getGameTime() + WAIT);
		});
		onLevelTick(level -> {
			Long2LongMap pending = waiting.get(level);
			if (pending == null || pending.isEmpty())
				return;
			List<LevelChunk> ready = new ArrayList<>();
			pending.long2LongEntrySet().removeIf(entry -> {
				LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(entry.getLongKey()), ChunkPos.getZ(entry.getLongKey()));
				if (chunk != null)
					ready.add(chunk);
				return chunk != null || level.getGameTime() > entry.getLongValue();
			});
			ready.forEach(chunk -> action.accept(level, chunk));
		});
	}

	private static boolean isFull(int ticketLevel) {
		return ChunkLevel.fullStatus(ticketLevel).isOrAfter(net.minecraft.server.level.FullChunkStatus.FULL);
	}
}
