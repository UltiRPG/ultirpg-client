package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.enhance.EnhanceHandler;
import com.ultirpg.client.enhance.EnhanceOffer;
import com.ultirpg.client.enhance.EnhanceResult;
import com.ultirpg.client.enhance.EnhanceScreen;
import com.ultirpg.client.enhance.ForgeRank;
import com.ultirpg.client.enhance.ForgeTab;
import com.ultirpg.client.enhance.InheritHandler;
import com.ultirpg.client.enhance.InheritOffer;
import com.ultirpg.client.enhance.InheritScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Plays the server for both tabs of the forge window. Every number here is made up. */
final class EnhanceSample implements EnhanceHandler, InheritHandler {

    static final Map<String, EnhanceResult> RESULTS = Map.of("성공", EnhanceResult.SUCCESS,
            "실패", EnhanceResult.FAILURE, "대실패", EnhanceResult.CRITICAL_FAILURE);

    /** What a sample item carries. */
    private record Data(String name, int tier, int level, int gems) {
        Data withLevel(int level) {
            return new Data(name, tier, level, gems);
        }
    }

    private final MinecraftClient client = MinecraftClient.getInstance();
    private final EnhanceScreen enhance = new EnhanceScreen(this);
    private final InheritScreen inherit = new InheritScreen(this);
    /** Always this result, or null for the shown chances. */
    private final EnhanceResult forced;
    private long balance = 250_000;

    private EnhanceSample(EnhanceResult forced) {
        this.forced = forced;
        give(0, Items.DIAMOND_SWORD, new Data("시험용 검", 2, 5, 0));
        give(1, Items.NETHERITE_AXE, new Data("시험용 도끼", 2, 9, 1));
        give(2, Items.BOW, new Data("시험용 활", 2, 0, 0));
        give(9, Items.IRON_CHESTPLATE, new Data("시험용 갑옷", 1, 3, 0));
        give(10, Items.GOLDEN_HELMET, new Data("시험용 투구", 3, 14, 0));
        set(8, new ItemStack(Items.BREAD, 12));
    }

    static EnhanceScreen open(EnhanceResult forced) {
        EnhanceSample sample = new EnhanceSample(forced);
        sample.open(ForgeTab.ENHANCE);
        return sample.enhance;
    }

    static InheritScreen openInherit() {
        EnhanceSample sample = new EnhanceSample(null);
        sample.open(ForgeTab.INHERIT);
        return sample.inherit;
    }

    private void give(int slot, Item item, Data data) {
        NbtCompound nbt = new NbtCompound();
        nbt.putString("name", data.name);
        nbt.putInt("tier", data.tier);
        nbt.putInt("level", data.level);
        nbt.putInt("gems", data.gems);
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(nbt));
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal((data.level > 0 ? "+" + data.level + " " : "")
                + data.name).styled(style -> style.withItalic(false).withColor(Formatting.AQUA)));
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

    /** @return null for an item that is not a sample */
    private static Data data(ItemStack stack) {
        NbtComponent component = stack.get(DataComponentTypes.CUSTOM_DATA);
        if (component == null) {
            return null;
        }
        NbtCompound nbt = component.copyNbt();
        return new Data(nbt.getString("name"), nbt.getInt("tier"), nbt.getInt("level"), nbt.getInt("gems"));
    }

    private Data data(int slot) {
        return data(client.player.getInventory().getStack(slot));
    }

    private void change(int slot, int level) {
        give(slot, client.player.getInventory().getStack(slot).getItem(), data(slot).withLevel(level));
    }

    private EnhanceOffer offer(int slot) {
        int level = data(slot).level;
        double success = Math.max(5, 100 - level * 7.5);
        double critical = level < 5 ? 0 : (level - 4) * 2.5;
        List<EnhanceOffer.Material> materials = level < 9 ? List.of()
                : List.of(new EnhanceOffer.Material("소형 강화석", 3, 12), new EnhanceOffer.Material("대형 강화석", 1, 1))
                .subList(0, level < 14 ? 1 : 2);
        return new EnhanceOffer(level, attack(level), attack(level + 1), success, 100 - success - critical, critical,
                5_000L * (level + 1), balance, materials);
    }

    private static double attack(int level) {
        return 50 * (1 + level * 0.125);
    }

    private InheritOffer offer(int source, int target) {
        return new InheritOffer(attack(data(target).level), attack(data(source).level), data(source).gems,
                3_000L * data(source).level, balance);
    }

    @Override
    public void select(int slot) {
        if (data(slot) != null) {
            enhance.show(slot, offer(slot));
        } else {
            enhance.refuse(slot, false);
        }
    }

    @Override
    public void enhance(int slot) {
        EnhanceOffer paid = offer(slot);
        balance -= paid.price();
        double roll = ThreadLocalRandom.current().nextDouble(100);
        EnhanceResult result = forced != null ? forced : roll < paid.success() ? EnhanceResult.SUCCESS
                : roll < paid.success() + paid.failure() ? EnhanceResult.FAILURE : EnhanceResult.CRITICAL_FAILURE;
        change(slot, switch (result) {
            case SUCCESS -> paid.level() + 1;
            case FAILURE -> paid.level();
            case CRITICAL_FAILURE -> Math.max(0, paid.level() - 1);
        });
        enhance.finish(result, offer(slot));
    }

    @Override
    public ForgeRank rank(ItemStack stack) {
        Data data = data(stack);
        return data == null ? null : new ForgeRank(data.tier, data.level);
    }

    @Override
    public void select(int source, int target) {
        inherit.show(source, target, offer(source, target));
    }

    @Override
    public void inherit(int source, int target) {
        balance -= offer(source, target).price();
        change(target, data(source).level);
        set(source, ItemStack.EMPTY);
        inherit.finish();
    }

    @Override
    public void open(ForgeTab tab) {
        client.setScreen(tab == ForgeTab.ENHANCE ? enhance : inherit);
    }

    @Override
    public void closed() {
    }
}
