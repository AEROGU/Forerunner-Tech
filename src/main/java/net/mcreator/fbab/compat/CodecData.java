package net.mcreator.fbab.compat;

import java.util.function.Function;
import java.util.function.Supplier;

import com.mojang.serialization.Codec;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Datos guardados con el mundo y descritos por un codec: lo que en las versiones nuevas hace SavedDataType. */
public record CodecData<T, D extends SavedData>(String name, Codec<T> codec, Supplier<D> empty, Function<T, D> loaded) {
	public D get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(empty, (tag, registries) -> codec.parse(NbtOps.INSTANCE, tag.get("data")).result().map(loaded).orElseGet(empty)), name);
	}

	public CompoundTag save(CompoundTag tag, T value) {
		Tag data = codec.encodeStart(NbtOps.INSTANCE, value).getOrThrow();
		tag.put("data", data);
		return tag;
	}
}
