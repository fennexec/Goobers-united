package dev.nextech.mod.device;

import dev.nextech.core.device.PlacementClaim;
import dev.nextech.mod.platform.Ids;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Base class for blocks that host a NexTech device through a {@link DeviceHostBlockEntity}.
 *
 * <p>Every placement through an item ({@code BlockItem.place} calls {@link #setPlacedBy}) creates a
 * fresh device identity: any device id and placement claim copied from the item are dropped
 * (docs/BATTERY_BANKS.md §8.3 rule 6). A real player — a {@link Player} that is not a Fabric
 * {@link FakePlayer} — becomes the owner and gets a placement claim; any other placer leaves the
 * device unowned.
 */
public abstract class DeviceHostBlock extends BaseEntityBlock {
	protected DeviceHostBlock(Properties properties) {
		super(properties);
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);
		if (level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof DeviceHostBlockEntity host) {
			UUID player = realPlayer(placer);
			PlacementClaim claim = null;
			long now = server.getServer().overworld().getGameTime();
			if (player != null && now >= 0) {
				claim = new PlacementClaim(player, Ids.location(server.dimension(), pos), now, null);
			}
			host.prepareItemPlacement(player, claim);
		}
	}

	/**
	 * The UUID of a real player, for ownership (fake players are not players here).
	 *
	 * @param placer the placer
	 * @return the UUID, or {@code null}
	 */
	public static @Nullable UUID realPlayer(@Nullable LivingEntity placer) {
		return placer instanceof Player player && !(placer instanceof FakePlayer) ? player.getUUID() : null;
	}
}
