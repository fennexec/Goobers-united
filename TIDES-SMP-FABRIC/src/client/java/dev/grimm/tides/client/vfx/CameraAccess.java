package dev.grimm.tides.client.vfx;

/** Lets the shake turn the camera without moving the player. */
public interface CameraAccess {
	void tides$rotate(float yaw, float pitch);
}
