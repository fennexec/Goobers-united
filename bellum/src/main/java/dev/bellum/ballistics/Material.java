package dev.bellum.ballistics;

import dev.bellum.Bellum;
import dev.bellum.gun.BellumSounds;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** What a bullet meets. Data packs put blocks into one with the block tags {@code bellum:material/<name>}; the first that fits counts, and everything else is stone. */
public enum Material {
	GLASS("glass", 450, 0, BellumSounds.HIT_STONE),
	LEAVES("leaves", 60, 0, BellumSounds.HIT_SOFT),
	CLOTH("cloth", 900, 0, BellumSounds.HIT_SOFT),
	WOOD("wood", 1300, 0, BellumSounds.HIT_WOOD),
	EARTH("earth", 3000, 4, BellumSounds.HIT_SOFT),
	METAL("metal", 220000, 24, BellumSounds.HIT_METAL),
	STONE("stone", 60000, 18, BellumSounds.HIT_STONE);

	private final TagKey<Block> tag;
	private final double resistance;
	private final double ricochet;
	private final SoundEvent sound;

	Material(String name, double resistance, double ricochet, SoundEvent sound) {
		this.tag = TagKey.create(Registries.BLOCK, Bellum.id("material/" + name));
		this.resistance = resistance;
		this.ricochet = ricochet;
		this.sound = sound;
	}

	public static Material of(BlockState state) {
		for (Material material : values()) {
			if (state.is(material.tag)) {
				return material;
			}
		}
		return STONE;
	}

	/** Joules for each block of thickness. */
	public double resistance() {
		return resistance;
	}

	/** Bullets that come in flatter than this, in degrees, may fly on. 0 for never. */
	public double ricochet() {
		return ricochet;
	}

	public SoundEvent sound() {
		return sound;
	}
}
