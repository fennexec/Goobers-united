package dev.grimm.tides.mixin;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.DimensionDataStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Creates {@code data/tides/} before writing into it, as later Minecraft versions do by themselves.
 * Without it nothing the mod saves would reach the disk, so unlike the others this one must apply.
 */
@Mixin(DimensionDataStorage.class)
public class DimensionDataStorageMixin {
	@Shadow
	@Final
	private Path dataFolder;

	@Inject(method = "tryWrite", at = @At("HEAD"), require = 1)
	private void tides$createFolder(SavedDataType<?> type, CompoundTag tag, CallbackInfo ci) {
		if (type.id().startsWith("tides/")) {
			try {
				Files.createDirectories(dataFolder.resolve(type.id()).getParent());
			} catch (IOException e) {
				// Minecraft reports the failed write that follows.
			}
		}
	}
}
