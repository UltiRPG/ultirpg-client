package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.enhance.EnhanceHandler;
import com.ultirpg.client.enhance.EnhanceOffer;
import com.ultirpg.client.enhance.EnhanceResult;
import com.ultirpg.client.enhance.EnhanceScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Plays the server for the enhancement window. Every number here is made up. */
final class EnhanceSample implements EnhanceHandler {

    static final Map<String, EnhanceResult> RESULTS = Map.of("성공", EnhanceResult.SUCCESS,
            "실패", EnhanceResult.FAILURE, "대실패", EnhanceResult.CRITICAL_FAILURE);

    private final MinecraftClient client = MinecraftClient.getInstance();
    private final EnhanceScreen screen = new EnhanceScreen(this);
    /** Always this result, or null for the shown chances. */
    private final EnhanceResult forced;
    private final Map<Integer, String> names = new HashMap<>();
    private final Map<Integer, Integer> levels = new HashMap<>();
    private long balance = 250_000;

    private EnhanceSample(EnhanceResult forced) {
        this.forced = forced;
    }

    static EnhanceScreen open(EnhanceResult forced) {
        EnhanceSample sample = new EnhanceSample(forced);
        sample.give(0, Items.DIAMOND_SWORD, "시험용 검", 5);
        sample.give(1, Items.NETHERITE_AXE, "시험용 도끼", 9);
        sample.give(2, Items.BOW, "시험용 활", 0);
        sample.give(9, Items.IRON_CHESTPLATE, "시험용 갑옷", 3);
        sample.give(10, Items.GOLDEN_HELMET, "시험용 투구", 14);
        sample.set(8, new ItemStack(Items.BREAD, 12));
        sample.client.setScreen(sample.screen);
        return sample.screen;
    }

    private void give(int slot, Item item, String name, int level) {
        names.put(slot, name);
        levels.put(slot, level);
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal((level > 0 ? "+" + level + " " : "") + name)
                .styled(style -> style.withItalic(false).withColor(Formatting.AQUA)));
        set(slot, stack);
    }

    /** Changes the real inventory on the test world's server as well as the copy on screen. */
    private void set(int slot, ItemStack stack) {
        client.player.getInventory().setStack(slot, stack.copy());
        client.getServer().execute(() -> {
            PlayerInventory inventory = client.getServer().getPlayerManager().getPlayerList().getFirst().getInventory();
            inventory.setStack(slot, stack);
        });
    }

    private EnhanceOffer offer(int slot) {
        int level = levels.get(slot);
        double success = Math.max(5, 100 - level * 7.5);
        double critical = level < 5 ? 0 : (level - 4) * 2.5;
        return new EnhanceOffer(level, success, 100 - success - critical, critical, 5_000L * (level + 1), balance);
    }

    @Override
    public void select(int slot) {
        if (levels.containsKey(slot)) {
            screen.show(slot, offer(slot));
        } else {
            screen.refuse(slot);
        }
    }

    @Override
    public void enhance(int slot) {
        EnhanceOffer paid = offer(slot);
        balance -= paid.price();
        double roll = ThreadLocalRandom.current().nextDouble(100);
        EnhanceResult result = forced != null ? forced : roll < paid.success() ? EnhanceResult.SUCCESS
                : roll < paid.success() + paid.failure() ? EnhanceResult.FAILURE : EnhanceResult.CRITICAL_FAILURE;
        int level = switch (result) {
            case SUCCESS -> paid.level() + 1;
            case FAILURE -> paid.level();
            case CRITICAL_FAILURE -> Math.max(0, paid.level() - 1);
        };
        give(slot, client.player.getInventory().getStack(slot).getItem(), names.get(slot), level);
        screen.finish(result, offer(slot));
    }

    @Override
    public void closed() {
    }
}
