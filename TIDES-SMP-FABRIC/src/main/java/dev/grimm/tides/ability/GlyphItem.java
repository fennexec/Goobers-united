package dev.grimm.tides.ability;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A Glyph teaches one ability. Use it once and the ability is yours for good; it is used up. Then
 * choose it, or any other you know, in the abilities menu.
 */
public class GlyphItem extends Item {

	/** Tooltip lines are wrapped at about this many characters. */
	private static final int WRAP = 38;

	private final ResourceLocation ability;

	public GlyphItem(Properties properties, ResourceLocation ability) {
		super(properties);
		this.ability = ability;
	}

	public ResourceLocation ability() {
		return ability;
	}

	public @Nullable AbilityRegistry.Entry entry() {
		return AbilityRegistry.get(ability);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack held = player.getItemInHand(hand);
		AbilityRegistry.Entry entry = entry();
		// Both sides read the same synchronised loadout, so a known Glyph is refused without a swing.
		if (entry == null || LoadoutService.loadout(player).knows(ability)) {
			if (entry != null && player instanceof ServerPlayer serverPlayer) {
				serverPlayer.displayClientMessage(Component.translatable("message.tides.glyph.known", entry.name()), true);
			}
			return InteractionResult.FAIL;
		}
		LoadoutService.Learned learned = player instanceof ServerPlayer serverPlayer
				? LoadoutService.learn(serverPlayer, ability) : LoadoutService.Learned.NOTHING;
		if (player instanceof ServerPlayer serverPlayer && learned != LoadoutService.Learned.NOTHING) {
			serverPlayer.displayClientMessage(Component.translatable(learned == LoadoutService.Learned.EQUIPPED
					? "message.tides.glyph.slotted" : "message.tides.glyph.learned", entry.name(), entry.slot().displayName()), true);
			serverPlayer.awardStat(Stats.ITEM_USED.get(this));
			held.consume(1, player);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	@SuppressWarnings("deprecation")
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display,
			Consumer<Component> lines, TooltipFlag flag) {
		AbilityRegistry.Entry entry = entry();
		if (entry == null) {
			return;
		}
		lines.accept(entry.patron().displayName().copy().append(" · ").append(entry.slot().displayName())
				.withStyle(ChatFormatting.GOLD));
		for (String line : wrap(entry.description().getString())) {
			lines.accept(Component.literal(line).withStyle(ChatFormatting.GRAY));
		}
		lines.accept(Component.translatable("tooltip.tides.glyph.use").withStyle(ChatFormatting.DARK_AQUA));
	}

	/** Words to lines of at most {@link #WRAP} characters, keeping the text's own line breaks. */
	static List<String> wrap(String text) {
		List<String> lines = new ArrayList<>();
		for (String paragraph : text.split("\n")) {
			StringBuilder line = new StringBuilder();
			for (String word : paragraph.split(" ")) {
				if (line.length() > 0 && line.length() + 1 + word.length() > WRAP) {
					lines.add(line.toString());
					line.setLength(0);
				}
				if (line.length() > 0) {
					line.append(' ');
				}
				line.append(word);
			}
			lines.add(line.toString());
		}
		return lines;
	}
}
