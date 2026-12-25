package dev.nextech.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.nextech.mod.content.energy.CircuitBreakerBlock;
import dev.nextech.mod.content.energy.PowerSwitchBlock;
import dev.nextech.mod.content.network.LaptopBlock;
import dev.nextech.mod.device.DeviceMounting;
import dev.nextech.mod.device.Swing;
import net.fabricmc.fabric.api.client.model.loading.v1.ExtraModelKey;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.SimpleUnbakedExtraModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The parts of devices that swing: their models, where they turn and how far. The pivots are those of
 * the generators ({@code LID_PIVOT}, {@code LEVER_PIVOTS} in design/blockbench).
 */
final class MovingParts {
	/** How far moving parts are drawn, blocks (they are not in the block's own model). */
	static final int VIEW_DISTANCE = 96;
	/** Ticks a lid takes. */
	static final int LID_TICKS = 10;
	/** Ticks a lever takes. */
	static final int LEVER_TICKS = 4;
	private static final float LID_CLOSED = -90;
	private static final float LID_OPEN = 22.5f;
	private static final int FULL_LIGHT = 0xF000F0;

	private static final Map<ResourceLocation, ExtraModelKey<BlockStateModel>> KEYS = new LinkedHashMap<>();
	static final ExtraModelKey<BlockStateModel> LID = part("laptop_lid");
	static final ExtraModelKey<BlockStateModel> LID_SCREEN = part("laptop_lid_screen");
	/** A crusher's roller, about the block's middle. */
	static final ExtraModelKey<BlockStateModel> ROLLER = part("crusher_roller");
	/** The mixer's paddle, about the block's middle. */
	static final ExtraModelKey<BlockStateModel> PADDLE = part("mixer_paddle");
	/** The laptop without its lid (in the hand: placed, it is the block's own model). */
	static final ExtraModelKey<BlockStateModel> LAPTOP_BASE = part("laptop");
	static final ExtraModelKey<BlockStateModel> SWITCH_LEVER = part("power_switch_lever");
	static final ExtraModelKey<BlockStateModel> BREAKER_LEVER = part("circuit_breaker_lever");

	private MovingParts() {
	}

	private static ExtraModelKey<BlockStateModel> part(String name) {
		ExtraModelKey<BlockStateModel> key = ExtraModelKey.create(() -> "nextech:" + name);
		KEYS.put(ResourceLocation.fromNamespaceAndPath("nextech", "block/" + name), key);
		return key;
	}

	static void register() {
		ModelLoadingPlugin.register(context -> KEYS.forEach((id, key) -> context.addModel(key, SimpleUnbakedExtraModel.blockStateModel(id))));
	}

	/** Whether the block state's part belongs at its "on" end: lid open, lever up. */
	static boolean on(BlockState state) {
		return state.getBlock() instanceof LaptopBlock ? state.getValue(LaptopBlock.ON)
				: state.getBlock() instanceof PowerSwitchBlock ? state.getValue(PowerSwitchBlock.CLOSED)
				: !state.getValue(CircuitBreakerBlock.TRIPPED);
	}

	static int ticks(BlockState state) {
		return state.getBlock() instanceof LaptopBlock ? LID_TICKS : LEVER_TICKS;
	}

	/** Turns the pose from the block's to the moving part's. */
	static void turn(PoseStack pose, BlockState state, float position) {
		ScreenCanvas.face(pose, state.getValue(DeviceMounting.FACING));
		float p = Swing.ease(position);
		if (state.getBlock() instanceof LaptopBlock) {
			lid(pose, position);
			return;
		}
		if (state.getValue(DeviceMounting.FLOOR_OR_WALL) == AttachFace.WALL) {
			pose.translate(0, 2 / 16f, 6 / 16f);
		}
		about(pose, 6, state.getBlock() instanceof PowerSwitchBlock ? 7.5f : 7, -180 * (1 - p)); // outwards, past the player's hand
	}

	/** Turns the pose from the laptop's to its lid's. */
	static void lid(PoseStack pose, float position) {
		about(pose, 1.5f, 11.5f, LID_CLOSED + Swing.ease(position) * (LID_OPEN - LID_CLOSED));
	}

	private static void about(PoseStack pose, float y, float z, float degrees) {
		pose.translate(0, y / 16, z / 16);
		pose.mulPose(Axis.XP.rotationDegrees(degrees));
		pose.translate(0, -y / 16, -z / 16);
	}

	/** Where a hand holds the part, in the part's own model (blocks). */
	static Vector3f grip(BlockState state) {
		return state.getBlock() instanceof LaptopBlock ? new Vector3f(8 / 16f, 10.5f / 16, 11.5f / 16)
				: state.getBlock() instanceof PowerSwitchBlock ? new Vector3f(8 / 16f, 10.25f / 16, 7.5f / 16) : new Vector3f(8 / 16f, 8.25f / 16, 7 / 16f);
	}

	static void draw(ExtraModelKey<BlockStateModel> key, PoseStack pose, SubmitNodeCollector out, int light) {
		BlockStateModel model = Minecraft.getInstance().getModelManager().getModel(key);
		if (model != null) {
			out.submitBlockModel(pose, Sheets.cutoutBlockSheet(), model, 1, 1, 1, light, OverlayTexture.NO_OVERLAY, 0);
		}
	}

	static void glow(ExtraModelKey<BlockStateModel> key, PoseStack pose, SubmitNodeCollector out) {
		draw(key, pose, out, FULL_LIGHT);
	}
}
