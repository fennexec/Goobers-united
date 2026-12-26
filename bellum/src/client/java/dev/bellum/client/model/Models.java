package dev.bellum.client.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import dev.bellum.Bellum;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

/** Models and movements, read when they are first needed and kept until the resource packs change. */
public final class Models {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final Map<String, Geometry> GEOMETRIES = new HashMap<>();
	private static final Map<String, Map<String, Movement>> MOVEMENTS = new HashMap<>();

	private Models() {
	}

	public static void register() {
		ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
			@Override
			public ResourceLocation getFabricId() {
				return Bellum.id("models");
			}

			@Override
			public void onResourceManagerReload(ResourceManager manager) {
				GEOMETRIES.clear();
				MOVEMENTS.clear();
			}
		});
	}

	private static JsonObject read(String path) {
		try (Reader reader = Minecraft.getInstance().getResourceManager().openAsReader(Bellum.id("geo/" + path + ".json"))) {
			return JsonParser.parseReader(reader).getAsJsonObject();
		} catch (Exception e) {
			throw new IllegalStateException("Bellum cannot read geo/" + path, e);
		}
	}

	/** Null if its files are broken, which is said once. */
	public static Geometry geometry(String name) {
		if (!GEOMETRIES.containsKey(name)) {
			Geometry geometry = null;
			try {
				geometry = new Geometry(read(name + ".geo"), Stream.of("", "_dirt1", "_dirt2", "_dirt3").map(dirt -> Bellum.id("textures/gun/" + name + dirt + ".png"))
						.filter(texture -> texture.getPath().endsWith(name + ".png") || Minecraft.getInstance().getResourceManager().getResource(texture).isPresent()).toArray(ResourceLocation[]::new));
			} catch (RuntimeException e) {
				LOGGER.error("No model {}", name, e);
			}
			GEOMETRIES.put(name, geometry);
		}
		return GEOMETRIES.get(name);
	}

	/** Null if there is none of that name. */
	public static Movement movement(String model, String name) {
		return MOVEMENTS.computeIfAbsent(model, key -> {
			Map<String, Movement> all = new HashMap<>();
			try {
				for (Map.Entry<String, JsonElement> entry : read(key + ".animation").getAsJsonObject("animations").entrySet()) {
					all.put(entry.getKey().substring(entry.getKey().lastIndexOf('.') + 1), new Movement(entry.getValue().getAsJsonObject()));
				}
			} catch (RuntimeException e) {
				LOGGER.error("No movements for {}", key, e);
			}
			return all;
		}).get(name);
	}
}
