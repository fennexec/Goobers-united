package dev.malady.client.screen;

import dev.malady.client.minigame.Minigame;

/** A wound from near, with a game to play at it. */
public interface WoundScreen {
	Minigame game();

	/** Where a place of the game is on the screen. */
	double[] onScreen(double x, double y);
}
