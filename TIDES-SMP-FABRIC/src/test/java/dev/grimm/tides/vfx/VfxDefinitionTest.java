package dev.grimm.tides.vfx;

import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VfxDefinitionTest {

	private static final String ACTOR = """
			{"duration": 20, "actors": [{"model": "a:m", "texture": "a:t.png", "duration": 10,
			"alpha": 0.8, "fade_in": 4, "fade_out": 2,
			"path": [{"time": 2, "offset": [0, 0, 0]}, {"time": 6, "offset": [4, 2, 0], "ease": "in"}]}]}""";

	private static DataResult<VfxDefinition> parse(String json) {
		return VfxDefinition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json));
	}

	@Test
	void pathsInterpolateAndHold() {
		var actor = parse(ACTOR).getOrThrow().actors().getFirst();
		assertEquals(Vec3.ZERO, actor.offsetAt(0));
		assertEquals(new Vec3(1, 0.5, 0), actor.offsetAt(4), "eased in: a quarter of the way at half time");
		assertEquals(new Vec3(4, 2, 0), actor.offsetAt(6));
		assertEquals(new Vec3(4, 2, 0), actor.offsetAt(9));
	}

	@Test
	void fades() {
		var actor = parse(ACTOR).getOrThrow().actors().getFirst();
		assertEquals(0, actor.alphaAt(0));
		assertEquals(0.4F, actor.alphaAt(2), 1.0E-6);
		assertEquals(0.8F, actor.alphaAt(5), 1.0E-6);
		assertEquals(0.4F, actor.alphaAt(9), 1.0E-6);
	}

	@Test
	void mistakesAreReported() {
		assertTrue(parse(ACTOR.replace("\"duration\": 20", "\"duration\": 5")).isError(), "actor too long");
		assertTrue(parse(ACTOR.replace("\"time\": 6", "\"time\": 2")).isError(), "path not increasing");
		assertTrue(parse(ACTOR.replace("\"in\"", "\"bouncy\"")).isError(), "unknown ease");
		assertTrue(parse(ACTOR.replace("\"alpha\": 0.8", "\"tint\": \"red\"")).isError(), "bad colour");
	}

	@Test
	void aPathCanRunFromOneEndOfTheEffectToTheOther() {
		var actor = parse(ACTOR.replace("\"time\": 2,", "\"time\": 2, \"anchor\": \"source\",")).getOrThrow()
				.actors().getFirst();
		// The source is at x = 10, the target (the actor's own anchor) at the origin.
		Vec3 halfway = actor.positionAt(4, (anchor, offset) -> offset.add(anchor == VfxDefinition.Anchor.SOURCE
				? 10 : 0, 0, 0));
		assertEquals(10 + (4 - 10) * 0.25, halfway.x, 1.0E-6);
	}

	@Test
	void repeatingCues() {
		var cue = parse(ACTOR.replace("]}]}", "]}], \"cues\": [{\"time\": 2, \"every\": 3, \"until\": 9}]}"))
				.getOrThrow().cues().getFirst();
		assertEquals(java.util.List.of(2, 5, 8), java.util.stream.IntStream.range(0, 20).filter(cue::firesAt)
				.boxed().toList());
	}

	@Test
	void offsetsAreRelativeToTheDirectionOfTheAttack() {
		Vec3 source = Vec3.ZERO;
		Vec3 offset = new Vec3(1, 2, 3); // right, up, forward
		assertEquals(new Vec3(-1, 2, 13), VfxDefinition.place(new Vec3(0, 0, 10), source, new Vec3(0, 5, 10), offset));
		assertEquals(new Vec3(13, 2, 1), VfxDefinition.place(new Vec3(10, 0, 0), source, new Vec3(10, 0, 0), offset));
		// Source and target in the same place still give a direction.
		assertEquals(new Vec3(-1, 2, 3), VfxDefinition.place(Vec3.ZERO, source, source, offset));
	}
}
