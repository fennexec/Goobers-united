package dev.nextech.mod.api;

import net.fabricmc.fabric.api.transfer.v1.fluid.FluidConstants;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributeHandler;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariantAttributes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A fluid for pipes, tanks, machines and buckets that is never poured into the world, such as diesel or a slurry (API 1.1).
 * One call registers the fluid, its bucket and how it looks, on client and server:
 *
 * <pre>{@code
 * public static final StoredFluid DIESEL = StoredFluid.register(id("diesel"), new StoredFluid.Settings(0xC9A227).viscosity(2500));
 * }</pre>
 *
 * <p>You add: the names {@code fluid.<mod>.<name>} and {@code item.<mod>.<name>_bucket}, and an item model for the bucket.
 * A fluid that should also flow in the world is an ordinary Minecraft {@code FlowingFluid}; pipes and tanks take it as well.
 */
public final class StoredFluid extends Fluid {
	private static final List<StoredFluid> ALL = new CopyOnWriteArrayList<>();

	/** How a fluid looks and behaves. */
	public static final class Settings {
		private final int colour;
		private int viscosity = FluidConstants.WATER_VISCOSITY;
		private int temperature = FluidConstants.WATER_TEMPERATURE;
		private int light;
		private @Nullable ResourceLocation texture;

		/**
		 * A fluid as thin and cool as water.
		 *
		 * @param colour its colour, {@code 0xRRGGBB}
		 */
		public Settings(int colour) {
			this.colour = colour & 0xFFFFFF;
		}

		/**
		 * How thick it is: the thicker, the less of it a long pipe carries. Water 1,000, lava 6,000.
		 *
		 * @param value the viscosity, at least 1
		 * @return this
		 */
		public Settings viscosity(int value) {
			if (value < 1) {
				throw new IllegalArgumentException("viscosity is at least 1, not " + value);
			}
			viscosity = value;
			return this;
		}

		/**
		 * How hot it is. Nothing in NexTech uses it; other mods may.
		 *
		 * @param kelvin the temperature; water 300, lava 1,300
		 * @return this
		 */
		public Settings temperature(int kelvin) {
			if (kelvin < 0) {
				throw new IllegalArgumentException("a temperature in kelvin is not negative");
			}
			temperature = kelvin;
			return this;
		}

		/**
		 * Makes it glow in pipes and tanks.
		 *
		 * @param level 0 to 15
		 * @return this
		 */
		public Settings light(int level) {
			if (level < 0 || level > 15) {
				throw new IllegalArgumentException("light is 0 to 15");
			}
			light = level;
			return this;
		}

		/**
		 * A picture of its own instead of NexTech's plain grey one; the colour is still laid over it.
		 *
		 * @param sprite a block texture, such as {@code mymod:block/crude_oil}
		 * @return this
		 */
		public Settings texture(ResourceLocation sprite) {
			texture = sprite;
			return this;
		}
	}

	private final Settings settings;
	private @Nullable BucketItem bucket;

	private StoredFluid(Settings settings) {
		this.settings = settings;
	}

	/**
	 * Registers a fluid under an id and its bucket under {@code <id>_bucket}. Call it while your mod initialises.
	 *
	 * @param id       its permanent id; worlds are saved with it
	 * @param settings how it looks and behaves
	 * @return the fluid
	 */
	public static StoredFluid register(ResourceLocation id, Settings settings) {
		StoredFluid fluid = Registry.register(BuiltInRegistries.FLUID, id, new StoredFluid(settings));
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id.withSuffix("_bucket"));
		fluid.bucket = Registry.register(BuiltInRegistries.ITEM, key, new BucketItem(fluid,
				new Item.Properties().setId(key).craftRemainder(Items.BUCKET).stacksTo(1)));
		Component name = Component.translatable(id.toLanguageKey("fluid"));
		FluidVariantAttributes.register(fluid, new FluidVariantAttributeHandler() {
			@Override
			public Component getName(FluidVariant variant) {
				return name;
			}

			@Override
			public int getViscosity(FluidVariant variant, @Nullable Level level) {
				return settings.viscosity;
			}

			@Override
			public int getTemperature(FluidVariant variant) {
				return settings.temperature;
			}

			@Override
			public int getLuminance(FluidVariant variant) {
				return settings.light;
			}
		});
		ALL.add(fluid);
		return fluid;
	}

	/** @return every fluid registered here, of all mods */
	public static List<StoredFluid> all() {
		return List.copyOf(ALL);
	}

	/** @return its colour, {@code 0xRRGGBB} */
	public int colour() {
		return settings.colour;
	}

	/** @return its picture, a block texture */
	public ResourceLocation texture() {
		return settings.texture != null ? settings.texture : ResourceLocation.fromNamespaceAndPath("nextech", "block/stored_fluid");
	}

	@Override
	public Item getBucket() {
		return bucket == null ? Items.AIR : bucket;
	}

	// ------------------------------------------------------------------ it is never in the world

	@Override
	protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid fluid, Direction direction) {
		return true;
	}

	@Override
	protected Vec3 getFlow(BlockGetter level, BlockPos pos, FluidState state) {
		return Vec3.ZERO;
	}

	@Override
	public int getTickDelay(LevelReader level) {
		return 0;
	}

	@Override
	protected float getExplosionResistance() {
		return 0;
	}

	@Override
	public float getHeight(FluidState state, BlockGetter level, BlockPos pos) {
		return 0;
	}

	@Override
	public float getOwnHeight(FluidState state) {
		return 0;
	}

	@Override
	protected BlockState createLegacyBlock(FluidState state) {
		return Blocks.AIR.defaultBlockState();
	}

	/** Always: Fabric's transfer API takes only fluids at rest. */
	@Override
	public boolean isSource(FluidState state) {
		return true;
	}

	@Override
	public int getAmount(FluidState state) {
		return 8;
	}

	@Override
	public VoxelShape getShape(FluidState state, BlockGetter level, BlockPos pos) {
		return Shapes.empty();
	}
}
