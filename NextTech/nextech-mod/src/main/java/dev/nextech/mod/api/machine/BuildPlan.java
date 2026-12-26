package dev.nextech.mod.api.machine;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * How a machine is put together, and what it looks like: the data file
 * {@code data/<mod>/nextech/build_plan/<machine>.json} (docs/MACHINE_KIT.md §3). The server sends it to every player.
 *
 * <p>Places are in sixteenths of a block, measured for a machine that faces north, from the lower north-west corner of its
 * control block: the same numbers as in Blockbench. Models are files in {@code assets/<mod>/models/machine_part/}.
 *
 * @param frame   what is seen from the beginning
 * @param steps   the steps, in the order they are built
 * @param running the sound of the running machine
 * @param notes   what the build guide says of the finished machine
 * @param text    what the machine is good for, in a line, for the menu of builds; may be empty
 * @param moving  what moves and belongs to no part, for a machine without steps
 */
public record BuildPlan(List<Model> frame, List<Step> steps, Optional<Sound> running, List<Note> notes, Component text, List<Moving> moving) {
	/** Most steps of a machine. */
	public static final int MAX_STEPS = 16;
	/** The registry of all plans; a machine's plan has the machine's id. */
	public static final ResourceKey<Registry<BuildPlan>> KEY = ResourceKey.createRegistryKey(ResourceLocation.fromNamespaceAndPath("nextech", "build_plan"));
	/** The plan of a machine that has none: finished as soon as it is placed. */
	public static final BuildPlan NONE = new BuildPlan(List.of(), List.of(), Optional.empty(), List.of(), Component.empty(), List.of());

	/**
	 * A model that stands still. It becomes part of the world like any block and costs nothing per picture.
	 *
	 * @param model the model, such as {@code mymod:machine_part/engine}
	 * @param at    where its corner is
	 */
	public record Model(ResourceLocation model, Vec3 at) {
		static final Codec<Model> CODEC = RecordCodecBuilder.create(i -> i.group(
				ResourceLocation.CODEC.fieldOf("model").forGetter(Model::model),
				Vec3.CODEC.optionalFieldOf("at", Vec3.ZERO).forGetter(Model::at)
		).apply(i, Model::new));
	}

	/**
	 * A model that turns, rocks or slides while the machine runs. It is drawn anew in every picture, so keep it small.
	 * All parts of a machine with the same number of turns stay in step: a crank turns, a beam rocks, a rod goes up and down.
	 *
	 * <p>With {@code turns} strokes a second, a part stands at time {@code t} at
	 * {@code swing * sin(360° * (turns * t + phase))} and {@code slide * sin(360° * turns * t)}.
	 *
	 * @param model the model
	 * @param at    where its corner is
	 * @param axis  about which axis it turns
	 * @param pivot a point on that axis
	 * @param turns turns, or strokes to and fro, per second at full speed; negative the other way
	 * @param swing if not 0 it does not go round but rocks, so many degrees to each side
	 * @param phase how far it rocks ahead of the others, 0 to 1 of a stroke
	 * @param slide if not zero it slides so far to each side, and only turns if it has a swing too
	 */
	public record Moving(ResourceLocation model, Vec3 at, Direction.Axis axis, Vec3 pivot, float turns, float swing, float phase, Vec3 slide) {
		static final Codec<Moving> CODEC = RecordCodecBuilder.create(i -> i.group(
				ResourceLocation.CODEC.fieldOf("model").forGetter(Moving::model),
				Vec3.CODEC.optionalFieldOf("at", Vec3.ZERO).forGetter(Moving::at),
				Direction.Axis.CODEC.fieldOf("axis").forGetter(Moving::axis),
				Vec3.CODEC.fieldOf("pivot").forGetter(Moving::pivot),
				Codec.floatRange(-10, 10).optionalFieldOf("turns", 1f).forGetter(Moving::turns),
				Codec.floatRange(-90, 90).optionalFieldOf("swing", 0f).forGetter(Moving::swing),
				Codec.floatRange(0, 1).optionalFieldOf("phase", 0f).forGetter(Moving::phase),
				Vec3.CODEC.optionalFieldOf("slide", Vec3.ZERO).forGetter(Moving::slide)
		).apply(i, Moving::new));

		/**
		 * Where it stands.
		 *
		 * @param seconds how long the machine has run at full speed
		 * @return its angle, degrees
		 */
		public float angle(double seconds) {
			double strokes = seconds * turns;
			if (swing != 0) {
				return (float) (swing * Math.sin((strokes + phase) % 1 * 2 * Math.PI));
			}
			return slide.equals(Vec3.ZERO) ? (float) (strokes % 1 * 360) : 0;
		}

		/**
		 * How far it has slid.
		 *
		 * @param seconds how long the machine has run at full speed
		 * @return the way from where it rests, sixteenths of a block
		 */
		public Vec3 slid(double seconds) {
			return slide.equals(Vec3.ZERO) ? slide : slide.scale(Math.sin(seconds * turns % 1 * 2 * Math.PI));
		}
	}

	/**
	 * Particles while the machine runs, such as smoke.
	 *
	 * @param particle which
	 * @param at       where they appear
	 * @param speed    how they fly, blocks per tick
	 * @param every    ticks between two of them at full speed; more when it runs slower
	 */
	public record Effect(ParticleOptions particle, Vec3 at, Vec3 speed, int every) {
		static final Codec<Effect> CODEC = RecordCodecBuilder.create(i -> i.group(
				ParticleTypes.CODEC.fieldOf("particle").forGetter(Effect::particle),
				Vec3.CODEC.fieldOf("at").forGetter(Effect::at),
				Vec3.CODEC.optionalFieldOf("speed", Vec3.ZERO).forGetter(Effect::speed),
				Codec.intRange(1, 200).optionalFieldOf("every", 4).forGetter(Effect::every)
		).apply(i, Effect::new));
	}

	/**
	 * An item that fits into a step. Several for one step are upgrades of each other: a player swaps them.
	 *
	 * @param item    the item
	 * @param models  what is seen of it
	 * @param moving  what turns
	 * @param effects what comes out while it runs
	 * @param stats   what it is good for, by name; the machine's code asks for them
	 */
	public record Part(Item item, List<Model> models, List<Moving> moving, List<Effect> effects, Map<String, Integer> stats) {
		static final Codec<Part> CODEC = RecordCodecBuilder.create(i -> i.group(
				BuiltInRegistries.ITEM.byNameCodec().fieldOf("item").forGetter(Part::item),
				Model.CODEC.listOf().optionalFieldOf("models", List.of()).forGetter(Part::models),
				Moving.CODEC.listOf().optionalFieldOf("moving", List.of()).forGetter(Part::moving),
				Effect.CODEC.listOf().optionalFieldOf("effects", List.of()).forGetter(Part::effects),
				Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("stats", Map.of()).forGetter(Part::stats)
		).apply(i, Part::new));
	}

	/**
	 * One step: a place for one of the parts.
	 *
	 * @param id    its permanent name within the plan; worlds are saved with it
	 * @param parts what fits, the simplest first
	 * @param from  from where the part slides in, sixteenths of a block away from its place
	 * @param sound what is heard when it is fitted
	 * @param fasten what the player does so that it holds
	 */
	public record Step(String id, List<Part> parts, Vec3 from, SoundEvent sound, Fastening fasten) {
		static final Codec<Step> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.string(1, 64).fieldOf("id").forGetter(Step::id),
				Part.CODEC.listOf(1, 16).fieldOf("parts").forGetter(Step::parts),
				Vec3.CODEC.optionalFieldOf("from", new Vec3(0, 12, 0)).forGetter(Step::from),
				BuiltInRegistries.SOUND_EVENT.byNameCodec().optionalFieldOf("sound", SoundEvents.SMITHING_TABLE_USE).forGetter(Step::sound),
				Fastening.CODEC.optionalFieldOf("fasten", Fastening.BOLTS).forGetter(Step::fasten)
		).apply(i, Step::new));

		/**
		 * The part an item is here.
		 *
		 * @param stack the item
		 * @return the part, if it fits
		 */
		public Optional<Part> part(ItemStack stack) {
			return stack.isEmpty() ? Optional.empty() : parts.stream().filter(p -> stack.is(p.item())).findFirst();
		}
	}

	/**
	 * What is heard of the running machine.
	 *
	 * @param sound  the sound
	 * @param every  ticks between two of them at full speed; more when it runs slower
	 * @param volume how loud
	 * @param pitch  how high at full speed
	 */
	public record Sound(SoundEvent sound, int every, float volume, float pitch) {
		static final Codec<Sound> CODEC = RecordCodecBuilder.create(i -> i.group(
				BuiltInRegistries.SOUND_EVENT.byNameCodec().fieldOf("sound").forGetter(Sound::sound),
				Codec.intRange(1, 1200).optionalFieldOf("every", 20).forGetter(Sound::every),
				Codec.floatRange(0, 1).optionalFieldOf("volume", 0.3f).forGetter(Sound::volume),
				Codec.floatRange(0.5f, 2).optionalFieldOf("pitch", 1f).forGetter(Sound::pitch)
		).apply(i, Sound::new));
	}

	/**
	 * Something worth knowing about the finished machine, such as where its fuel goes. The guide says itself where cables connect.
	 *
	 * @param text what to say, in a line or two
	 * @param cell the block of the machine it is about, see {@link MachineSize}
	 */
	public record Note(Component text, Optional<BlockPos> cell) {
		static final Codec<Note> CODEC = RecordCodecBuilder.create(i -> i.group(
				ComponentSerialization.CODEC.fieldOf("text").forGetter(Note::text),
				BlockPos.CODEC.optionalFieldOf("cell").forGetter(Note::cell)
		).apply(i, Note::new));
	}

	/** How a plan is written. */
	public static final Codec<BuildPlan> CODEC = RecordCodecBuilder.<BuildPlan>create(i -> i.group(
			Model.CODEC.listOf().optionalFieldOf("frame", List.of()).forGetter(BuildPlan::frame),
			Step.CODEC.listOf(0, MAX_STEPS).fieldOf("steps").forGetter(BuildPlan::steps),
			Sound.CODEC.optionalFieldOf("running").forGetter(BuildPlan::running),
			Note.CODEC.listOf(0, 8).optionalFieldOf("notes", List.of()).forGetter(BuildPlan::notes),
			ComponentSerialization.CODEC.optionalFieldOf("text", Component.empty()).forGetter(BuildPlan::text),
			Moving.CODEC.listOf().optionalFieldOf("moving", List.of()).forGetter(BuildPlan::moving)
	).apply(i, BuildPlan::new)).validate(BuildPlan::check);

	private static DataResult<BuildPlan> check(BuildPlan plan) {
		Set<String> seen = new HashSet<>();
		for (Step step : plan.steps) {
			if (!seen.add(step.id)) {
				return DataResult.error(() -> "two steps are called \"" + step.id + "\"");
			}
		}
		return DataResult.success(plan);
	}
}
