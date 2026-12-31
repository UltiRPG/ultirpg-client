package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScreen;
import com.ultirpg.client.enhance.EnhanceOffer;
import com.ultirpg.client.enhance.EnhanceScreen;
import com.ultirpg.client.enhance.ForgeScreen;
import com.ultirpg.client.enhance.ForgeTab;
import com.ultirpg.client.enhance.InheritOffer;
import com.ultirpg.client.enhance.InheritScreen;
import com.ultirpg.client.network.ForgeReplyPayload;
import com.ultirpg.client.network.SkillKeyPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;

/**
 * Enhances and inherits against the real test server, prepared by UltiRPG/records/28-enhance/setup.py, whose chances
 * are all 0 or 100. The account must be an operator.
 */
final class ForgeServerChecks extends ServerChecks {

    private static final Path PLUGINS = Path.of(System.getProperty("ultirpg.serverPlugins", ""));
    private static final Path SETTINGS = PLUGINS.resolve("UltiRpgCore/enhance.yml");
    private static final String LEVEL = "ULTIRPG_ENHANCE_LEVEL";
    /**
     * Skills that hit by themselves. CHARGE only moves, and RAMPAGE, WINDRAZOR, ARCANE_MISSILE and ASSASSINS_BLADE
     * only help the player or change other attacks. DEADLY_JAVELIN never hurt the golem, enhanced or not.
     */
    private static final Map<String, List<String>> SKILLS = Map.of(
            "WARRIOR4", List.of("BRUTAL_STRIKE", "DOUBLE_EDGE", "JUDGEMENT"),
            "ARCHER4", List.of("QUICK_SHOT", "DRAGON_PIERCER"),
            "MAGE4", List.of("FIRE_BALL", "FROST_NOVA", "METEOR", "INFERNO_CHAINS"),
            "ASSASSIN4", List.of("BLADE_SLASH", "DASH", "DAGGER_THROW", "BLADE_DANCE"),
            "PALADIN4", List.of("HOLY_STRIKE", "HAMMER_OF_JUSTICE", "BOUND_SEAL"));

    private final String name = client.getSession().getUsername();
    private long secondPress;

    ForgeServerChecks(Checks game) {
        super(game, new Vec3d(-1120.3743, 84, 200.5816)); // the blacksmith
    }

    @Override
    void run() {
        game.size(1280, 720, 3);
        arrive();
        prepare("ENHANCE_TEST1", "ENHANCE_TEST2", "ENHANCE_TEST3");
        command("mmoitems give MATERIAL REINFORCEMENT_STONE1 " + name + " 7");
        command("mmoitems give MATERIAL REINFORCEMENT_STONE2 " + name + " 1");
        command("mmoitems give GEM_STONE ENHANCE_GEM " + name + " 1");
        waitFor(() -> slot("ENHANCE_GEM") >= 0);
        dialogue();
        tooltip();
        enhancing();
        rejecting();
        reloading();
        gems();
        inheriting();
        reforging();
    }

    // ---- helpers

    @Override
    String world() {
        return "rpg";
    }

    private void waitFor(java.util.function.BooleanSupplier condition) {
        waitLong(condition);
    }

    private void prepare(String... weapons) {
        command("gamemode survival");
        command("minecraft:clear @s");
        command("effect give @s minecraft:resistance infinite 5 true");
        command("eco set " + name + " 1000000");
        Checks.pause(300);
        for (String weapon : weapons) {
            command("mmoitems give SWORD " + weapon + " " + name + " 1");
        }
        waitFor(() -> IntStream.range(0, weapons.length).allMatch(i -> slot(weapons[i]) >= 0));
        game.run(() -> client.getToastManager().clear());
    }

    private NbtCompound data(int slot) {
        var data = client.player.getInventory().getStack(slot).get(DataComponentTypes.CUSTOM_DATA);
        return data == null ? new NbtCompound() : data.copyNbt();
    }

    /** @return inventory slot of the MMOItems item, or -1 */
    private int slot(String id) {
        return IntStream.range(0, 36).filter(slot -> data(slot).getString("MMOITEMS_ITEM_ID").equals(id)).findFirst().orElse(-1);
    }

    private int level(String id) {
        return data(slot(id)).getInt(LEVEL);
    }

    private int count(String id) {
        return slot(id) < 0 ? 0 : client.player.getInventory().getStack(slot(id)).getCount();
    }

    private static Object field(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private EnhanceOffer offer() {
        return client.currentScreen instanceof EnhanceScreen screen ? (EnhanceOffer) field(screen, "offer") : null;
    }

    private String notice() {
        return String.valueOf(field(client.currentScreen, "notice"));
    }

    private void click(Rect rect) {
        game.run(() -> client.currentScreen.mouseClicked(rect.x() + rect.w() / 2.0, rect.y() + rect.h() / 2.0, 0));
    }

    private void click(String id) {
        click(game.on(() -> ((ForgeScreen) client.currentScreen).slot(slot(id))));
    }

    private void open() {
        command("얼티 강화 열기");
        waitFor(() -> client.currentScreen instanceof EnhanceScreen);
    }

    private void close() {
        game.run(() -> client.currentScreen.close());
        Checks.pause(200);
    }

    private void choose(String id) {
        click(id);
        waitFor(() -> offer() != null);
    }

    /** Presses the button and waits for the end of the motion. */
    private void strike() {
        click(game.on(() -> ((ForgeScreen) client.currentScreen).button()));
        Checks.pause(300);
        waitFor(() -> !((ForgeScreen) client.currentScreen).isStriking());
    }

    private List<String> describe(String id) {
        return Screen.getTooltipFromItem(client, client.player.getInventory().getStack(slot(id))).stream()
                .map(Text::getString).toList();
    }

    private static void send(ForgeReplyPayload payload) {
        ClientPlayNetworking.send(payload);
    }

    private static void rewrite(Path file, String from, String to) {
        try {
            String text = Files.readString(file);
            if (!text.contains(from)) {
                throw new IllegalStateException(from + " is not in " + file);
            }
            Files.writeString(file, text.replace(from, to));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    // ---- checks

    private void dialogue() {
        DialogueScreen screen = talk();
        int choice = choices(screen).indexOf("장비를 강화하고 싶습니다.");
        game.check("퍼거스에게 강화 선택지가 보임", choice >= 0, choices(screen));
        game.screenshot("서버-1-대화");
        game.click(game.on(() -> screen.layout().choices().get(choice).rect()));
        waitFor(() -> client.currentScreen instanceof EnhanceScreen);
        game.check("선택하면 대화가 끝나고 강화창이 열림", () -> client.currentScreen instanceof EnhanceScreen);
        close();
    }

    private void tooltip() {
        List<String> lines = game.on(() -> describe("ENHANCE_TEST1"));
        game.check("강화하지 않은 무기 설명", lines.subList(0, 3).equals(
                List.of("시험용 검", "1티어", "다음 단계: 주는 피해 +10%")), lines);
        game.check("강화할 수 없는 아이템은 설명이 그대로", () -> describe("REINFORCEMENT_STONE1").stream()
                .noneMatch(line -> line.contains("티어") || line.contains("단계")));
    }

    private void enhancing() {
        open();
        click("REINFORCEMENT_STONE1");
        waitFor(() -> !notice().equals("null"));
        game.check("강화할 수 없는 아이템 거절", () -> notice().equals("enhance.ultirpg.refused"));
        choose("ENHANCE_TEST1");
        game.check("견적이 설정과 같음", () -> offer().success() == 100 && offer().price() == 1000
                && offer().balance() == 1_000_000 && offer().level() == 0);
        strike();
        game.check("성공: +1, 돈 1,000 차감", () -> level("ENHANCE_TEST1") == 1 && offer().balance() == 999_000);
        game.check("+2는 성공 0%", () -> offer().success() == 0 && offer().failure() == 100);
        strike();
        game.check("실패: 단계 그대로, 돈 2,000 차감", () -> level("ENHANCE_TEST1") == 1 && offer().balance() == 997_000);
        game.check("실패가 쌓여 성공 100%", () -> offer().success() == 100 && offer().failure() == 0);
        strike();
        game.check("천장으로 성공: +2", () -> level("ENHANCE_TEST1") == 2 && offer().balance() == 995_000);
        game.check("재료 두 가지가 표시됨", () -> offer().materials().equals(List.of(
                new EnhanceOffer.Material("소형 강화석", 3, 7), new EnhanceOffer.Material("대형 강화석", 1, 1))));
        game.screenshot("서버-2-재료");
        strike();
        game.check("대실패: +1로 내려감, 돈 3,000 차감", () -> level("ENHANCE_TEST1") == 1 && offer().balance() == 992_000);
        game.check("재료를 정한 만큼만 씀", () -> count("REINFORCEMENT_STONE1") == 4 && count("REINFORCEMENT_STONE2") == 0);
        game.check("단계가 바뀌면 천장은 처음부터", () -> offer().success() == 0);
        strike();
        strike();
        game.check("재료가 없으면 강화할 수 없음", () -> level("ENHANCE_TEST1") == 2 && !offer().hasMaterials());
        game.screenshot("서버-3-재료부족");
        click(game.on(() -> ((ForgeScreen) client.currentScreen).button()));
        game.check("부족할 때는 버튼이 눌리지 않음", () -> !((ForgeScreen) client.currentScreen).isStriking());
        close();
    }

    private void rejecting() {
        hold("ENHANCE_TEST1");
        command("얼티 강화 단계 " + name + " 4");
        waitFor(() -> level("ENHANCE_TEST1") == 4);
        open();
        choose("ENHANCE_TEST1");
        command("eco set " + name + " 10");
        Checks.pause(500);
        click(game.on(() -> ((ForgeScreen) client.currentScreen).button()));
        waitFor(() -> !((ForgeScreen) client.currentScreen).isStriking());
        game.check("그사이 돈이 없어지면 취소하고 알림", () -> notice().equals("forge.ultirpg.cancelled")
                && level("ENHANCE_TEST1") == 4);
        game.screenshot("서버-4-취소");
        command("eco set " + name + " 1000000");
        Checks.pause(300);
        choose("ENHANCE_TEST1");
        int old = game.on(() -> (int) field(field(client.currentScreen, "handler"), "offer"));
        choose("ENHANCE_TEST2");
        send(ForgeReplyPayload.enhance(old));
        Checks.pause(500);
        game.check("지난 견적으로는 강화되지 않음", () -> level("ENHANCE_TEST1") == 4 && level("ENHANCE_TEST2") == 0);
        choose("ENHANCE_TEST1");
        strike();
        game.check("최대 단계가 되면 끝", () -> level("ENHANCE_TEST1") == 5 && offer() == null
                && notice().equals("enhance.ultirpg.highest"));
        List<String> lines = game.on(() -> describe("ENHANCE_TEST1"));
        game.check("최대 단계 무기 설명", lines.subList(0, 4).equals(List.of("+5 시험용 검", "1티어",
                "강화 효과: 주는 피해 +100%", "최대 단계")), lines);
        close();
        send(ForgeReplyPayload.select(game.on(() -> slot("ENHANCE_TEST2"))));
        send(ForgeReplyPayload.enhance(old + 2));
        Checks.pause(400);
        game.check("창을 닫은 뒤의 요청은 무시", () -> level("ENHANCE_TEST2") == 0);
    }

    private void reloading() {
        open();
        choose("ENHANCE_TEST2");
        rewrite(SETTINGS, "price: 1000, damage: 10,", "price: 1500, damage: 12.5,");
        command("얼티 관리 설정다시읽기");
        waitFor(() -> offer() != null && offer().price() == 1500);
        game.check("열린 창의 가격이 바로 바뀜", () -> offer().price() == 1500);
        rewrite(SETTINGS, "price: 1500,", "price: 천원,");
        command("얼티 관리 설정다시읽기");
        waitFor(() -> inChat("숫자여야 함"));
        game.check("잘못된 설정은 어디가 틀렸는지 알림", () -> inChat("enhance.yml · tiers.1.levels[1].price: 0 이상의 숫자여야 함. 천원"));
        strike();
        game.check("앞의 설정으로 계속 강화됨",
                game.on(() -> level("ENHANCE_TEST2") == 1 && offer().balance() == 993_500), game.on(this::offer));
        game.check("바뀐 효과가 설명에 바로 보임", () -> describe("ENHANCE_TEST2").contains("강화 효과: 주는 피해 +12.5%"));
        rewrite(SETTINGS, "price: 천원, damage: 12.5,", "price: 1000, damage: 10,");
        rewrite(SETTINGS, "max-level: 5", "max-level: 3");
        command("얼티 관리 설정다시읽기");
        waitFor(() -> describe("ENHANCE_TEST1").contains("강화 효과: 주는 피해 +50%"));
        List<String> lines = game.on(() -> describe("ENHANCE_TEST1"));
        game.check("최대 단계를 낮추면 단계는 남고 효과만 줄어듦", lines.contains("강화 효과: 주는 피해 +50%")
                && lines.getFirst().equals("+5 시험용 검"), lines);
        rewrite(SETTINGS, "max-level: 3", "max-level: 5");
        command("얼티 관리 설정다시읽기");
        waitFor(() -> describe("ENHANCE_TEST1").contains("강화 효과: 주는 피해 +100%"));
        close();
    }

    /** Puts the item into the hand. */
    private void hold(String id) {
        game.run(() -> client.player.getInventory().selectedSlot = slot(id));
        Checks.pause(200);
    }

    private void pick(int slot) {
        game.run(() -> client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId,
                slot < 9 ? 36 + slot : slot, 0, SlotActionType.PICKUP, client.player));
        Checks.pause(300);
    }

    private void gems() {
        int weapon = game.on(() -> slot("ENHANCE_TEST1"));
        String id = game.on(() -> data(weapon).getString("ULTIRPG_ENHANCE_ID"));
        game.run(() -> client.setScreen(new InventoryScreen(client.player)));
        pick(game.on(() -> slot("ENHANCE_GEM")));
        pick(weapon);
        waitFor(() -> data(weapon).getString("MMOITEMS_GEM_STONES").contains("ENHANCE_GEM"));
        game.check("보석을 끼워도 강화가 남음", () -> level("ENHANCE_TEST1") == 5
                && data(weapon).getString("ULTIRPG_ENHANCE_ID").equals(id)
                && data(weapon).getString("MMOITEMS_GEM_STONES").contains("ENHANCE_GEM"));
        close();
    }

    private void inheriting() {
        String source = game.on(() -> data(slot("ENHANCE_TEST1")).getString("ULTIRPG_ENHANCE_ID"));
        open();
        click(game.on(() -> ((ForgeScreen) client.currentScreen).tab(ForgeTab.INHERIT)));
        send(ForgeReplyPayload.selectInherit(game.on(() -> slot("ENHANCE_TEST1")), game.on(() -> slot("ENHANCE_TEST3"))));
        Checks.pause(300);
        click("ENHANCE_TEST1");
        click("ENHANCE_TEST3");
        game.check("다른 티어는 고를 수 없음", () -> (int) field(client.currentScreen, "target") == -1);
        click("ENHANCE_TEST2");
        waitFor(() -> field(client.currentScreen, "offer") != null);
        game.check("계승 견적", () -> field(client.currentScreen, "offer").equals(new InheritOffer(10, 100, 1, 500, 993_500)));
        game.screenshot("서버-5-계승");
        command("eco set " + name + " 10");
        Checks.pause(500);
        click(game.on(() -> ((ForgeScreen) client.currentScreen).button()));
        strike();
        game.check("돈이 없으면 계승을 취소하고 두 장비는 그대로", () -> level("ENHANCE_TEST1") == 5 && level("ENHANCE_TEST2") == 1
                && String.valueOf(field(client.currentScreen, "state")).equals("CANCELLED"));
        command("eco set " + name + " 1000000");
        Checks.pause(300);
        click("ENHANCE_TEST1");
        click("ENHANCE_TEST2");
        waitFor(() -> field(client.currentScreen, "offer") != null);
        click(game.on(() -> ((ForgeScreen) client.currentScreen).button()));
        strike();
        game.screenshot("서버-6-계승완료");
        game.check("받는 장비가 +5, 재료 장비는 사라짐", () -> level("ENHANCE_TEST2") == 5 && slot("ENHANCE_TEST1") == -1
                && client.currentScreen instanceof InheritScreen);
        close();
        command("얼티 강화 복구 " + name + " " + source);
        waitFor(() -> slot("ENHANCE_TEST1") >= 0);
        game.check("운영자가 사라진 재료 장비를 기록에서 되살림", () -> level("ENHANCE_TEST1") == 5
                && data(slot("ENHANCE_TEST1")).getString("MMOITEMS_GEM_STONES").contains("ENHANCE_GEM") && level("ENHANCE_TEST2") == 5);
    }

    /** A higher revision-id makes MMOItems build the item anew. */
    private void reforging() {
        String old = game.on(() -> client.player.getInventory().getStack(slot("ENHANCE_TEST2")).getName().getString());
        rewrite(PLUGINS.resolve("MMOItems/item/sword.yml"), "시험용 새 검'\n    attack-damage: 10.0\n    attack-speed: 1.6\n    revision-id: 1",
                "시험용 바뀐 검'\n    attack-damage: 11.0\n    attack-speed: 1.6\n    revision-id: 2");
        command("mmoitems reload");
        Checks.pause(3000);
        game.run(() -> client.setScreen(new InventoryScreen(client.player)));
        int weapon = game.on(() -> slot("ENHANCE_TEST2"));
        pick(weapon);
        pick(weapon);
        Checks.pause(500);
        game.check("MMOItems가 장비를 새 판으로 바꿔도 강화가 남음", game.on(() -> data(weapon).getInt("MMOITEMS_REVISION_ID") == 2
                && data(weapon).getInt(LEVEL) == 5), old + " → " + game.on(() -> describe("ENHANCE_TEST2")));
        close();
    }

    // ---- damage

    /** Compares every attack skill of every class with the weapon at +0 and at +1, which doubles the damage. */
    void damage() {
        game.size(1280, 720, 3);
        waitLong(() -> client.player != null && client.world != null);
        Checks.pause(5000);
        game.run(() -> client.setScreen(null));
        command("execute in minecraft:overworld run minecraft:tp @s 3000 200 3000 0 10");
        Checks.pause(3000);
        command("fill 2985 199 2985 3015 199 3045 stone"); // charging skills need room
        prepare("ENHANCE_TEST3");
        hold("ENHANCE_TEST3");
        command("minecraft:kill @e[tag=forge]");
        waitFor(() -> golem() == null);
        command("summon iron_golem 3000.5 200 3003 {NoAI:1b,Tags:[\"forge\"],Health:1024f,"
                + "attributes:[{id:\"minecraft:generic.max_health\",base:1024d}]}");
        waitFor(() -> golem() != null);
        command("mmocore admin nocd " + name);
        command("mmocore admin level set " + name + " main 100");
        SKILLS.forEach((job, skills) -> {
            command("mmocore admin force-class " + name + " " + job);
            Checks.pause(500);
            command("mmocore admin level set " + name + " main 100");
            compare(job + " 기본 공격", () -> client.interactionManager.attackEntity(client.player, golem()));
            for (String skill : skills) {
                command("mmocore admin slot bind " + name + " 1 " + skill);
                Checks.pause(200);
                compare(job + " " + skill, () -> {
                    ClientPlayNetworking.send(new SkillKeyPayload((byte) 0, SkillKeyPayload.ACTION_PRESS));
                    if (skill.equals("HAMMER_OF_JUSTICE")) { // needs a double press
                        secondPress = client.world.getTime() + 3;
                    }
                });
            }
        });
        command("minecraft:kill @e[tag=forge]");
        command("fill 2985 199 2985 3015 199 3045 air");
        Checks.pause(300);
    }

    private IronGolemEntity golem() {
        return StreamSupport.stream(client.world.getEntities().spliterator(), false)
                .filter(IronGolemEntity.class::isInstance).map(IronGolemEntity.class::cast)
                .filter(Entity::isAlive).findFirst().orElse(null);
    }

    private void compare(String attack, Runnable start) {
        List<Float> plain = hits(0, start);
        List<Float> strong = plain.isEmpty() ? List.of() : hits(1, start);
        if (strong.isEmpty()) {
            game.screenshot("피해없음-" + attack);
        }
        double ratio = strong.isEmpty() ? 0 : usual(strong) / usual(plain);
        game.check("한 타의 피해 2배 " + attack, Math.abs(ratio - 2) < 0.1, "%.2f배 · %s → %s".formatted(ratio, plain, strong));
    }

    /** @return the most frequent damage, the higher one of two; the number of hits varies. Burning (1) is not part of the attack */
    private static double usual(List<Float> hits) {
        return hits.stream().filter(hit -> hit != 1).max(Comparator.<Float>comparingInt(hit -> Collections.frequency(hits, hit))
                .thenComparing(Comparator.naturalOrder())).orElse(1f);
    }

    /** Attacks until the golem is hurt, and returns every loss of health. */
    private List<Float> hits(int level, Runnable start) {
        command("얼티 강화 단계 " + name + " " + level);
        command("mmocore admin resource-mana set " + name + " 1000");
        command("minecraft:tp @s 3000.5 200 3000.5 0 10");
        command("minecraft:tp @e[tag=forge] 3000.5 200 3003");
        command("data merge entity @e[tag=forge,limit=1,sort=nearest] {Health:1024f}");
        waitFor(() -> level("ENHANCE_TEST3") == level && golem().getHealth() == 1024);
        List<Float> hits = new ArrayList<>();
        float before = 1024;
        long now = System.currentTimeMillis();
        long end = now + 16_000;
        long next = now;
        while (now < end) {
            if (hits.isEmpty() && now >= next) { // MythicMobs cooldowns from the previous attempt may still run
                game.run(start);
                next = now + 2500;
            }
            game.run(() -> {
                if (secondPress != 0 && client.world.getTime() >= secondPress) {
                    secondPress = 0;
                    ClientPlayNetworking.send(new SkillKeyPayload((byte) 0, SkillKeyPayload.ACTION_PRESS));
                }
            });
            Checks.pause(25);
            now = System.currentTimeMillis();
            float health = game.on(() -> golem().getHealth());
            if (health < before) {
                hits.add(Math.round((before - health) * 10) / 10f);
                end = now + 2200; // JUDGEMENT hits every two seconds
            }
            before = health;
        }
        return hits;
    }
}
