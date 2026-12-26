package dev.malady.agility;

import net.minecraft.server.level.ServerPlayer;

/** For tests in other packages. */
public final class AgilityAccess {
	private AgilityAccess() {
	}

	public static void crawl(ServerPlayer player, boolean down) {
		Agility.crawl(player, down);
	}
}
