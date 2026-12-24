package dev.malady.wear;

import dev.malady.Malady;
import dev.malady.injury.BodyPart;
import net.fabricmc.fabric.api.event.registry.FabricRegistryBuilder;
import net.fabricmc.fabric.api.event.registry.RegistryAttribute;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.List;

/** The slots of Malady. Worlds are saved with their ids: never rename one. */
public final class WearSlots {
	public static final ResourceKey<Registry<WearSlot>> KEY = ResourceKey.createRegistryKey(Malady.id("wear_slot"));
	/** Synced, so that everyone has them in the same order. */
	public static final Registry<WearSlot> REGISTRY = FabricRegistryBuilder.createSimple(KEY).attribute(RegistryAttribute.SYNCED).buildAndRegister();

	/** Hats, also over a helmet. */
	public static final WearSlot HEAD = register("head", EquipmentSlot.HEAD, true, BodyPart.HEAD);
	/** Glasses. */
	public static final WearSlot EYES = register("eyes", EquipmentSlot.HEAD, true, BodyPart.HEAD);
	/** Surgical masks and gas masks. */
	public static final WearSlot FACE = register("face", EquipmentSlot.HEAD, true, BodyPart.HEAD);
	/** Necklaces and scarves. What is warm there keeps the face from freezing. */
	public static final WearSlot NECK = register("neck", EquipmentSlot.HEAD, true, BodyPart.TORSO);
	/** Watches. */
	public static final WearSlot LEFT_WRIST = register("left_wrist", EquipmentSlot.CHEST, true, BodyPart.LEFT_ARM);
	public static final WearSlot RIGHT_WRIST = register("right_wrist", EquipmentSlot.CHEST, true, BodyPart.RIGHT_ARM);
	/** Clothes under and over all others. Nothing of Malady fits in yet, so they are hidden until a mod adds something. */
	public static final WearSlot UNDERWEAR = register("underwear", EquipmentSlot.CHEST, false,
			BodyPart.TORSO, BodyPart.LEFT_ARM, BodyPart.RIGHT_ARM, BodyPart.LEFT_LEG, BodyPart.RIGHT_LEG);
	public static final WearSlot OUTERWEAR = register("outerwear", EquipmentSlot.CHEST, false,
			BodyPart.TORSO, BodyPart.LEFT_ARM, BodyPart.RIGHT_ARM, BodyPart.LEFT_LEG, BodyPart.RIGHT_LEG);

	private WearSlots() {
	}

	private static WearSlot register(String id, EquipmentSlot warms, boolean always, BodyPart... parts) {
		return Registry.register(REGISTRY, Malady.id(id), new WearSlot(List.of(parts), warms, always));
	}
}
