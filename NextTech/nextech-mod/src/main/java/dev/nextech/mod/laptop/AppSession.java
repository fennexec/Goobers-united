package dev.nextech.mod.laptop;

import dev.nextech.mod.content.network.LaptopBlockEntity;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * One player's use of one app on one laptop: which app is open, what is selected in it and the
 * result of the last action. Kept in memory only (navigation is not world state).
 */
public final class AppSession {
	private final ServerPlayer player;
	private final LaptopBlockEntity laptop;
	private final String app;
	private @Nullable String selection;
	private String feedback = "";
	private boolean feedbackOk = true;

	/**
	 * Starts a session.
	 *
	 * @param player the player
	 * @param laptop the laptop
	 * @param app    the app id
	 */
	public AppSession(ServerPlayer player, LaptopBlockEntity laptop, String app) {
		this.player = player;
		this.laptop = laptop;
		this.app = app;
	}

	/** @return the player */
	public ServerPlayer player() {
		return player;
	}

	/** @return the laptop */
	public LaptopBlockEntity laptop() {
		return laptop;
	}

	/** @return the app's id */
	public String app() {
		return app;
	}

	/** @return what the app has selected (its own format), or null */
	public @Nullable String selection() {
		return selection;
	}

	/** @param selection the new selection, or null */
	public void select(@Nullable String selection) {
		this.selection = selection;
	}

	/** @return the last action's result, or "" */
	public String feedback() {
		return feedback;
	}

	/** @return whether the last action succeeded */
	public boolean feedbackOk() {
		return feedbackOk;
	}

	/**
	 * Records the result of an action.
	 *
	 * @param text    the message
	 * @param success whether it worked
	 */
	public void feedback(String text, boolean success) {
		this.feedback = text;
		this.feedbackOk = success;
	}

	/** Clears the feedback (after it was shown with a fresh selection). */
	public void clearFeedback() {
		this.feedback = "";
		this.feedbackOk = true;
	}
}
