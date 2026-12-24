package dev.malady.needs;

/** What a player did since the body was last updated. Lives on the server only and is not saved. */
final class Exertion {
	/** In Minecraft's units of exhaustion: 0.1 for a metre sprinted. */
	float amount;
	/** Extra stamina spent, for example on hits. */
	float stamina;
	double lastX;
	double lastZ;
}
