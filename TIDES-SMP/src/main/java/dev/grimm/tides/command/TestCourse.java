package dev.grimm.tides.command;

import dev.grimm.tides.content.TidesBlocks;
import dev.grimm.tides.block.ShrineBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * A walk-through course for testing TIDES by hand: twelve stations along a road, each with signs that
 * say what to try and what should happen. Built where the operator stands with {@code /tides course}.
 * It is development tooling and changes nothing else in the world.
 */
public final class TestCourse {

	private static final String TAG = "tides_course";
	private static final int STATIONS = 15;
	private static final int WIDTH = 13;

	private final ServerLevel level;
	private final BlockPos origin;

	private TestCourse(ServerLevel level, BlockPos origin) {
		this.level = level;
		this.origin = origin;
	}

	/** Build the course with its start at {@code origin}, extending east. Returns the station count. */
	public static int build(ServerPlayer player) {
		TestCourse course = new TestCourse(player.level(), player.blockPosition());
		course.clear();
		for (int i = 0; i < STATIONS; i++) {
			course.station(i);
		}
		return STATIONS;
	}

	/** Where to stand to read a station. */
	public static BlockPos stationStart(BlockPos origin, int station) {
		return origin.offset(station * WIDTH + 4, 0, 0);
	}

	private void clear() {
		BlockPos low = origin.offset(-4, -1, -6);
		BlockPos high = origin.offset(STATIONS * WIDTH + 4, 18, 22);
		level.getEntitiesOfClass(Mob.class, new AABB(low.getX(), low.getY(), low.getZ(), high.getX(), high.getY(),
				high.getZ()), mob -> mob.entityTags().contains(TAG)).forEach(Mob::discard);
		for (BlockPos pos : BlockPos.betweenClosed(low, high)) {
			level.setBlock(pos, pos.getY() == origin.getY() - 1 ? Blocks.SMOOTH_STONE.defaultBlockState()
					: Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		}
	}

	private BlockPos at(int x, int y, int z) {
		return origin.offset(x, y, z);
	}

	private void set(int x, int y, int z, Block block) {
		level.setBlock(at(x, y, z), block.defaultBlockState(), Block.UPDATE_CLIENTS);
	}

	private void set(int x, int y, int z, BlockState state) {
		level.setBlock(at(x, y, z), state, Block.UPDATE_CLIENTS);
	}

	private void fill(int x1, int y1, int z1, int x2, int y2, int z2, Block block) {
		for (BlockPos pos : BlockPos.betweenClosed(at(x1, y1, z1), at(x2, y2, z2))) {
			level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
		}
	}

	private void fill(int x1, int y1, int z1, int x2, int y2, int z2, BlockState state) {
		for (BlockPos pos : BlockPos.betweenClosed(at(x1, y1, z1), at(x2, y2, z2))) {
			level.setBlock(pos, state, Block.UPDATE_CLIENTS);
		}
	}

	private void zombie(int x, int y, int z, boolean frozen) {
		var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
		zombie.setNoAi(frozen);
		zombie.setPersistenceRequired();
		zombie.addTag(TAG);
		// Daylight must not burn the dummies: a helmet stops it.
		zombie.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.STONE_BUTTON));
		zombie.setCanPickUpLoot(false);
		zombie.snapTo(at(x, y, z).getX() + 0.5, at(x, y, z).getY(), at(x, y, z).getZ() + 0.5, 180, 0);
		level.addFreshEntity(zombie);
	}

	/** A wall of stone bricks with signs on its road side, and a doorway at its east end. */
	private void board(int x0, DyeColor colour, List<String[]> signs) {
		fill(x0, 0, 3, x0 + 8, 3, 3, Blocks.STONE_BRICKS);
		fill(x0, 0, 2, x0 + 8, 0, 2, colourBlock(colour));
		for (int i = 0; i < signs.size(); i++) {
			int x = x0 + 1 + (i % 4) * 2;
			// The first four signs on the top row, so that the board reads from the top down.
			int y = 2 - i / 4;
			BlockState state = Blocks.OAK_WALL_SIGN.defaultBlockState().setValue(WallSignBlock.FACING, Direction.NORTH);
			set(x, y, 2, state);
			if (level.getBlockEntity(at(x, y, 2)) instanceof SignBlockEntity sign) {
				List<Component> lines = new ArrayList<>();
				for (int line = 0; line < 4; line++) {
					String text = line < signs.get(i).length ? signs.get(i)[line] : "";
					lines.add(line == 0 ? Component.literal(text).withStyle(ChatFormatting.BOLD)
							: Component.literal(text));
				}
				sign.setText(new SignText(lines, lines, DyeColor.BLACK, false), SignTextSlot.FRONT);
				sign.setWaxed(true);
			}
		}
	}

	private static Block colourBlock(DyeColor colour) {
		return switch (colour) {
			case RED -> named("red_concrete");
			case LIGHT_BLUE -> named("light_blue_concrete");
			case YELLOW -> named("yellow_concrete");
			case ORANGE -> named("orange_concrete");
			case GREEN -> named("green_concrete");
			case PURPLE -> named("purple_concrete");
			case WHITE -> named("white_concrete");
			default -> named("gray_concrete");
		};
	}

	private static Block named(String name) {
		return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(
				net.minecraft.resources.Identifier.withDefaultNamespace(name));
	}

	private static String[] sign(String... lines) {
		return lines;
	}

	private void station(int index) {
		int x0 = index * WIDTH + 2;
		// The road, with a marker for each station.
		fill(x0 - 2, 0, -1, x0 + 10, 0, 1, named("light_gray_concrete"));
		set(x0 + 4, 0, 0, Blocks.SEA_LANTERN);
		switch (index) {
			case 0 -> start(x0);
			case 1 -> totems(x0);
			case 2 -> resonance(x0);
			case 3 -> arbiter(x0);
			case 4 -> bulwark(x0);
			case 5 -> drifter(x0);
			case 6 -> mirage(x0);
			case 7 -> marauder(x0);
			case 8 -> farsight(x0);
			case 9 -> hermit(x0);
			case 10 -> wraith(x0);
			case 11 -> duel(x0);
			case 12 -> shrine(x0);
			case 13 -> hearts(x0);
			default -> finish(x0);
		}
	}

	private void start(int x0) {
		board(x0, DyeColor.WHITE, List.of(
				sign("TIDES", "TEST COURSE", "15 stations", "Walk east >>>"),
				sign("1. Get items", "/tides kit", "Totems, Seed,", "Heart, Soul, gear"),
				sign("Reset", "/tides reset", "Clears timers,", "wounds, meter"),
				sign("Dev timers", "Short cooldowns", "are in config/", "tides.json"),
				sign("How to test", "Do what a sign", "says, then watch", "the result."),
				sign("Report", "Note anything", "odd: what you", "did and saw."),
				sign("Needs op", "Commands need", "operator rights", "(/op <name>)"),
				sign("Creative", "skips all", "cooldowns, so", "test in survival")));
		fill(x0 + 2, 1, 6, x0 + 6, 1, 6, Blocks.CHEST);
	}

	private void totems(int x0) {
		board(x0, DyeColor.PURPLE, List.of(
				sign("2. THE TOTEM", "You start with", "a random one,", "already worn"),
				sign("Menu: G", "Hover each", "slot to read", "its ability"),
				sign("Stages", "Skill R from", "the start. Seed", "of Life = V"),
				sign("Awakened", "Soul of the End", "needs the Demon", "Heart stage"),
				sign("Reroll", "Rune of Fate:", "new class,", "same stage"),
				sign("Swap Totem", "Take it out in", "the menu first", "(not in combat)"),
				sign("Keys", "R = skill", "V = ultimate", "(rebindable)"),
				sign("Check", "HUD bottom-", "right: 3 slots", "icon + timer")));
		set(x0 + 3, 1, 8, Blocks.ENCHANTING_TABLE);
	}

	private void resonance(int x0) {
		board(x0, DyeColor.YELLOW, List.of(
				sign("3. ART GAUGE", "Hit the zombies", "The V slot fills", "from the bottom"),
				sign("Full", "Full: V slot", "glows. V uses", "it all up"),
				sign("Needs II", "V needs stage II", "(Seed of Life)", "R needs none"),
				sign("Shortcut", "/tides resonance", "fill", "fills the gauge"),
				sign("Allies", "Hitting an ally", "or a stand gives", "NO gauge"),
				sign("Drain", "Idle 20 s: the", "gauge slowly", "drains"),
				sign("Get a class", "/tides kit, then", "use a Sigil to", "equip it"),
				sign("Old patrons", "Cerberus etc. are", "legacy: still in", "the kit")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("yellow_terracotta"));
		for (int i = 0; i < 5; i++) {
			zombie(x0 + 1 + i * 2, 1, 9, true);
		}
	}

	/** A free zombie behind bars: it hits whoever stands at the bars, and cannot leave. */
	private void pen(int x0, int zStart) {
		fill(x0 + 3, 1, zStart, x0 + 7, 2, zStart, Blocks.IRON_BARS);
		fill(x0 + 3, 1, zStart + 3, x0 + 7, 2, zStart + 3, Blocks.IRON_BARS);
		fill(x0 + 3, 1, zStart, x0 + 3, 2, zStart + 3, Blocks.IRON_BARS);
		fill(x0 + 7, 1, zStart, x0 + 7, 2, zStart + 3, Blocks.IRON_BARS);
		fill(x0 + 3, 3, zStart, x0 + 7, 3, zStart + 3, Blocks.IRON_BARS);
		zombie(x0 + 5, 1, zStart + 1, false);
	}

	/** Two dispensers that fire arrows across a gold stand when the button is pressed. */
	private void arrows(int x0) {
		set(x0 + 5, 0, 9, Blocks.GOLD_BLOCK);
		fill(x0 + 2, 1, 9, x0 + 2, 2, 9, Blocks.STONE_BRICKS);
		fill(x0 + 8, 1, 9, x0 + 8, 2, 9, Blocks.STONE_BRICKS);
		set(x0 + 3, 1, 9, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.EAST));
		set(x0 + 7, 1, 9, Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, Direction.WEST));
		for (int x : new int[] {x0 + 3, x0 + 7}) {
			if (level.getBlockEntity(at(x, 1, 9)) instanceof DispenserBlockEntity dispenser) {
				for (int slot = 0; slot < 9; slot++) {
					dispenser.setItem(slot, new ItemStack(Items.ARROW, 64));
				}
			}
		}
		set(x0 + 5, 1, 12, Blocks.STONE_BRICKS);
		set(x0 + 5, 2, 12, Blocks.STONE_BUTTON.defaultBlockState()
				.setValue(net.minecraft.world.level.block.ButtonBlock.FACING, Direction.NORTH)
				.setValue(net.minecraft.world.level.block.ButtonBlock.FACE,
						net.minecraft.world.level.block.state.properties.AttachFace.WALL));
	}

	private void arbiter(int x0) {
		board(x0, DyeColor.YELLOW, List.of(
				sign("4. ARBITER", "Counter / parry.", "No R skill: the", "parry is built in"),
				sign("Holding", "Hold right-click", "with a SWORD: you", "take half damage"),
				sign("Parry", "Raise the sword just", "before the zombie's", "hit lands"),
				sign("Expect", "0 damage, a pip", "(max 5, HUD) and", "the zombie is shoved"),
				sign("Knockback", "Hit a zombie: all", "pips spent, it", "flies back"),
				sign("Not holding", "Keeping it raised", "earns nothing:", "time it"),
				sign("Arrows too", "Gold stand + the", "button: raise it as", "the arrow arrives"),
				sign("Primal V", "/tides resonance", "fill, V: 20 s", "cleaves 3 zombies")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("yellow_terracotta"));
		pen(x0, 6);
		arrows(x0);
		for (int i = 0; i < 3; i++) {
			zombie(x0 + 4 + i, 1, 11, true);
		}
	}

	private void bulwark(int x0) {
		board(x0, DyeColor.LIGHT_BLUE, List.of(
				sign("5. BULWARK", "Tank. Passive:", "knockback resist", "armor toughness"),
				sign("Iron Stance", "Block a hit with", "the shield: 4 s of", "Resistance, slow"),
				sign("Windburst R", "Face the zombies:", "they fly up and", "take damage"),
				sign("Arrows", "Gold stand + the", "button: R sends", "arrows back"),
				sign("Dive: TAP V", "/tides resonance", "fill, tap V: dive,", "MASSIVE damage"),
				sign("Dive: HOLD V", "Hold V until you", "land: a zone where", "nobody is hurt"),
				sign("Sanctuary", "Lasts while held", "(max 8 s). Hit a", "zombie inside: 0"),
				sign("No fall dmg", "The dive does not", "hurt you to land", "")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("light_blue_terracotta"));
		pen(x0, 6);
		arrows(x0);
		for (int i = 0; i < 4; i++) {
			zombie(x0 + 2 + i * 2, 1, 14, true);
		}
	}

	private void drifter(int x0) {
		board(x0, DyeColor.GREEN, List.of(
				sign("6. DRIFTER", "Mobility.", "Passive: step up", "full blocks"),
				sign("Claw R @ block", "Look at the tower", "R: you fly to it", "no fall damage"),
				sign("Claw @ zombie", "R on a zombie:", "it is pulled to", "you"),
				sign("Spike V", "/tides resonance", "fill, aim at the", "far zombies, V"),
				sign("Expect", "Big blast, damage,", "you are kicked", "back"),
				sign("Second Wind", "/damage @s 1000", "You survive once", "10 min cooldown"),
				sign("Again", "A 2nd lethal hit", "kills (/tides", "reset to retry)"),
				sign("Awakened", "No recoil, blast", "pins targets 3 s", "(Soul)")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("green_terracotta"));
		fill(x0 + 8, 1, 14, x0 + 9, 12, 15, Blocks.STONE_BRICKS);
		for (int i = 0; i < 2; i++) {
			zombie(x0 + 2 + i * 3, 1, 10, true);
		}
		for (int i = 0; i < 3; i++) {
			zombie(x0 + 3 + i, 1, 20, true);
		}
	}

	private void mirage(int x0) {
		board(x0, DyeColor.PURPLE, List.of(
				sign("7. MIRAGE", "Evasion. Passive:", "faster, and slips", "the first hit"),
				sign("Twin Step", "Stand at the bars:", "the first hit", "misses, you hop"),
				sign("Recharge", "Back after ~8 s", "(2 charges at", "stage III)"),
				sign("Echo R", "Hit a zombie with", "a sword, then R:", "half hits again"),
				sign("No hit", "R with no recent", "hit: nothing,", "no cooldown"),
				sign("Vanish V", "/tides resonance", "fill, V: invisible", "10 s + speed"),
				sign("Allies", "A 2nd player near", "is hidden too", "(not allied: no)"),
				sign("Awakened", "15 s, and the", "first hit from", "hiding is +50%")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("purple_terracotta"));
		pen(x0, 6);
		for (int i = 0; i < 3; i++) {
			zombie(x0 + 4 + i, 1, 11, true);
		}
	}

	private void marauder(int x0) {
		board(x0, DyeColor.RED, List.of(
				sign("8. MARAUDER", "Brawler. Passive:", "more health and", "knockback resist"),
				sign("Counterpunch R", "Stand at the bars:", "R winds up 0.8 s", "then a huge punch"),
				sign("While winding", "Half damage, can't", "be pushed or killed", "(1 heart left)"),
				sign("Expect", "Zombies in front", "fly back and are", "stunned"),
				sign("Banner V", "/tides resonance", "fill, V: a column", "of soul fire"),
				sign("Inside it", "Allies hit 15% more", "enemies take 2", "damage a second"),
				sign("Lasts", "20 s where you", "stood (30 s with", "the Soul)"),
				sign("Cooldown", "R: 12 s", "(config)", "")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("red_terracotta"));
		pen(x0, 6);
		for (int i = 0; i < 3; i++) {
			zombie(x0 + 3 + i * 2, 1, 11, true);
		}
	}

	private void farsight(int x0) {
		board(x0, DyeColor.LIGHT_BLUE, List.of(
				sign("9. FARSIGHT", "Ranged. Passive:", "arrows hit harder", "(/tides kit: bow)"),
				sign("Mark Dash R", "R at the zombies:", "dash through them", "and mark them"),
				sign("Marked", "They glow and take", "10% more from", "everyone for 10 s"),
				sign("Test", "Shoot a marked and", "an unmarked one:", "compare the damage"),
				sign("Piercing V", "/tides resonance", "fill, V at the row", "of zombies"),
				sign("Expect", "One arrow hits all", "in the line, armor", "ignored"),
				sign("Walls", "Stop it (the Soul", "form goes through)", ""),
				sign("Cooldown", "R: 10 s", "(config)", "")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("light_blue_terracotta"));
		for (int i = 0; i < 5; i++) {
			zombie(x0 + 5, 1, 7 + i * 3, true);
		}
	}

	private void hermit(int x0) {
		board(x0, DyeColor.PURPLE, List.of(
				sign("10. HERMIT", "Caster. Passive:", "residue pips over", "the first slot"),
				sign("Residue", "Hit the zombies:", "each hit near you", "gives 1 (max 3)"),
				sign("Cocktail R", "Aim at a zombie,", "R: more residue =", "more damage"),
				sign("Kinds", "1 pip: fire, 2: frost", "and slow, 3: shock +", "lightning to 3 more"),
				sign("Pages V", "/tides resonance", "fill, V: zombies", "glow, threaded"),
				sign("Shared pain", "Hit one: all the", "others take half", "of it (lines show)"),
				sign("Friends", "A threaded ally is", "healed by it, and a", "zombie hitting it hurts"),
				sign("Cooldown", "R: 8 s", "(config)", "")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("purple_terracotta"));
		for (int i = 0; i < 4; i++) {
			zombie(x0 + 2 + i * 2, 1, 9, true);
		}
	}

	private void wraith(int x0) {
		board(x0, DyeColor.GRAY, List.of(
				sign("11. WRAITH", "Summoner.", "Passive: the slain", "may rise for you"),
				sign("Necromancy", "Kill zombies with", "a sword: 25% rise", "and fight for you"),
				sign("Capture C", "Aim at a zombie, C:", "it glows. Kill it:", "it joins your pool"),
				sign("Call R", "R calls back the", "pool (up to 5) for", "2 minutes"),
				sign("Expect", "They fight your", "enemies, never you", "or allies"),
				sign("March V", "/tides resonance", "fill, V: you and", "allies can't die"),
				sign("Test", "/damage @s 1000:", "you stay at one", "heart for 15 s"),
				sign("Awakened", "March 25 s, calls", "last 3 minutes", "")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("gray_terracotta"));
		for (int i = 0; i < 4; i++) {
			zombie(x0 + 2 + i * 2, 1, 10, true);
		}
	}

	private void duel(int x0) {
		board(x0, DyeColor.GRAY, List.of(
				sign("12. DUEL", "Needs TWO", "players", "(Alice & Bob)"),
				sign("Setup", "/ally nobody:", "do NOT ally", "to test hits"),
				sign("Pick", "Both /tides kit,", "use different", "Sigils"),
				sign("Fight", "Gauge fills as", "you land hits", "then use V"),
				sign("Death", "Dying to a", "player: 1 wound", "(HUD)"),
				sign("Kept", "Totem stays; the", "Soul drops", ""),
				sign("Allies", "/ally request X", "/ally accept X", "no harm to ally"),
				sign("Counters", "Arbiter absorbs", "Drifter's pull", "Bulwark is slow")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("gray_terracotta"));
		set(x0 + 2, 0, 8, Blocks.GOLD_BLOCK);
		set(x0 + 8, 0, 8, Blocks.GOLD_BLOCK);
		fill(x0, 1, 5, x0, 3, 12, Blocks.IRON_BARS);
		fill(x0 + 10, 1, 5, x0 + 10, 3, 12, Blocks.IRON_BARS);
	}

	private void shrine(int x0) {
		board(x0, DyeColor.GREEN, List.of(
				sign("13. SHRINE", "Take your Totem", "out (menu, G)", "then use on it"),
				sign("Charge", "Right-click the", "shrine with it:", "wait the time"),
				sign("Domain", "Stay near: more", "hearts, shorter", "cooldowns"),
				sign("Take back", "Sneak + empty", "hand on shrine", ""),
				sign("WOUNDS", "/tides wounds", "<you> 2: slow", "cooldowns, HUD"),
				sign("Mend", "Ash of Mending", "on the shrine", "holding YOUR Totem"),
				sign("Not mended", "by time, food,", "or by others'", "shrines"),
				sign("Break it", "3 blocks tall,", "breaks as one", "")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("green_terracotta"));
		for (int part = 0; part < 3; part++) {
			set(x0 + 5, 1 + part, 9, TidesBlocks.TOTEM_SHRINE.defaultBlockState().setValue(ShrineBlock.PART, part));
		}
	}

	private void hearts(int x0) {
		board(x0, DyeColor.RED, List.of(
				sign("14. LIFESTEAL", "/gamerule", "tides:lifesteal", "true / false"),
				sign("Off", "Hearts vanish", "from max health", "no hearts move"),
				sign("On", "PvP kill: take a", "heart (/hearts)", "limits apply"),
				sign("Reset", "/hearts set X 10", "(op)", ""),
				sign("Stolen", "A heart drops if", "killer is at 20", "right-click it"),
				sign("Settings", "config/tides.json", "lifesteal block", ""),
				sign("Soul", "/give @s", "tides:soul_of_", "the_end"),
				sign("Avatar", "Totem Active +", "Soul = Stage IV", "Totem glows")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("red_terracotta"));
	}

	private void finish(int x0) {
		board(x0, DyeColor.WHITE, List.of(
				sign("15. DONE", "Try combos:", "R then V, full", "bar, wounds"),
				sign("Config", "config/tides.json", "resonance,", "wounds, abilities"),
				sign("Settings", "Everything is", "a number there", "/reload: restart"),
				sign("Creative", "/gamemode", "creative: no", "cooldowns"),
				sign("Sim", "Combat sim:", "./gradlew build", "docs/COMBAT_..."),
				sign("Bugs", "Write down what", "you did + saw", ""),
				sign("Rebuild", "/tides course", "again resets", "the course"),
				sign("Thanks", "", "", "")));
		fill(x0, 0, 5, x0 + 10, 0, 12, named("white_terracotta"));
	}
}
