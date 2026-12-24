"""Turns Blockbench's "Export Animations to Java" into our class: python3 tools/import_animations.py <exported file>"""
import sys
source = open(sys.argv[1]).read()
body = source[source.index("{", source.index("public class")) + 1:].rstrip()[:-1].strip("\n").replace(", \n", ",\n")
with open("src/client/java/dev/malady/client/animation/PlayerAnimations.java", "w") as out:
    out.write("""package dev.malady.client.animation;

import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.animation.KeyframeAnimations;

/** Generated from art/player.bbmodel, see tools/import_animations.py. Change the animations in Blockbench. */
public final class PlayerAnimations {
""" + body + """

	private PlayerAnimations() {
	}
}
""")
