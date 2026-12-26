package dev.malady.client.minigame;

import dev.malady.injury.Injury;

/** The stitches of a wound, but on an organ, which goes up and down with breath and heart. */
final class SewGame extends StitchGame {
	/** Where the hand is, while x and y are its place on the organ. */
	private double handX = MIDDLE_X;
	private double handY = HEIGHT - 10;

	SewGame(Injury injury) {
		super(injury);
	}

	private double[] sway() {
		return OpenBody.sway(injury, ticks);
	}

	@Override
	public String hint() {
		return "sew";
	}

	@Override
	public void move(double x, double y) {
		handX = x;
		handY = y;
		double[] sway = sway();
		super.move(x - sway[0], y - sway[1]);
	}

	@Override
	public void tick() {
		super.tick();
		move(handX, handY); // it has moved under the hand
	}

	@Override
	public Aim aim() {
		Aim aim = super.aim();
		double[] sway = sway();
		return aim.speed() == 0 ? new Aim(handX, handY, false, 0) : new Aim(aim.x() + sway[0], aim.y() + sway[1], aim.hold(), aim.speed());
	}

	@Override
	public void render(Canvas graphics, float partialTick) {
		OpenBody.hole(graphics, 1, WIDTH);
		OpenBody.organ(graphics, injury, ticks);
		double[] sway = sway();
		var pose = graphics.graphics().pose();
		pose.pushMatrix();
		pose.translate((float) (graphics.mirrored() ? -sway[0] : sway[0]), (float) sway[1]);
		super.render(graphics, partialTick);
		pose.popMatrix();
		OpenBody.hooks(graphics);
	}
}
