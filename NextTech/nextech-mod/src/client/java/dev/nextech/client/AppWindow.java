package dev.nextech.client;

import dev.nextech.mod.laptop.AppView;
import net.minecraft.client.gui.GuiGraphics;
import org.jetbrains.annotations.Nullable;

/**
 * A server application's window: the generic {@link AppPanel} for its {@link AppView}. Works for
 * every registered {@link dev.nextech.mod.laptop.LaptopApp} without app-specific client code. The
 * server keeps the application's session (its selection and feedback) while the window runs and
 * sends the view of the focused one only; a view arriving for an unfocused window is kept for when
 * it gets the focus again.
 */
final class AppWindow implements WindowContent {
	private final String app;
	private final AppPanel panel;
	private @Nullable AppView latest;
	private @Nullable AppView pending;
	private boolean attached;

	AppWindow(LaptopHost host, String app) {
		this.app = app;
		this.panel = new AppPanel(host.font(), host::add, host::remove, (action, fields) -> host.sendApp(app, action, fields));
	}

	/** @return the application's id */
	String app() {
		return app;
	}

	/** @return the latest view from the server, or null before the first */
	@Nullable AppView view() {
		return latest;
	}

	/** A view from the server. */
	void show(AppView view) {
		latest = view;
		if (attached) {
			panel.show(view);
		} else {
			pending = view;
		}
	}

	@Override
	public void init(Rect r) {
		attached = true;
		panel.bounds(r.x0(), r.y0() + 7, r.x1(), r.y1() - 12);
		if (pending != null) {
			panel.show(pending);
			pending = null;
		}
	}

	@Override
	public void detach() {
		attached = false;
	}

	@Override
	public void refresh() {
	}

	@Override
	public void render(GuiGraphics g, Rect r) {
		panel.render(g);
		panel.renderFeedback(g, r.x0(), r.y1() - 9, r.width());
	}

	@Override
	public boolean scroll(double amount) {
		panel.scroll(amount);
		return true;
	}

	@Override
	public void dispose() {
		panel.clear();
		latest = null;
		pending = null;
		attached = false;
	}

	@Override
	public String title() {
		return latest != null && !latest.title().isEmpty() ? latest.title() : null;
	}
}
