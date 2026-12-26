package dev.bellum.ballistics;

import dev.bellum.Bellum;
import dev.bellum.gun.Cartridge;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Knows where the bullet went in, and what it was. */
public final class BulletSource extends DamageSource {
	public static final ResourceKey<DamageType> BULLET = ResourceKey.create(Registries.DAMAGE_TYPE, Bellum.id("bullet"));

	private final Vec3 place;
	private final Cartridge cartridge;
	private final Track track;

	/** @param track null for bodies of which nothing is known */
	BulletSource(ServerLevel level, ServerPlayer shooter, Vec3 place, Cartridge cartridge, @Nullable Track track) {
		super(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(BULLET), shooter);
		this.place = place;
		this.cartridge = cartridge;
		this.track = track;
	}

	/** In the world. */
	public Vec3 place() {
		return place;
	}

	public Cartridge cartridge() {
		return cartridge;
	}

	/** What it went through, or null for bodies of which nothing is known. */
	@Nullable
	public Track track() {
		return track;
	}
}
