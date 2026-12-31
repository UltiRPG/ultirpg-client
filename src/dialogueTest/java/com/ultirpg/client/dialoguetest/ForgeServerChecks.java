package com.ultirpg.client.dialoguetest;

import com.ultirpg.client.UltiRpgClientMod;
import com.ultirpg.client.dialogue.DialogueLayout.Rect;
import com.ultirpg.client.dialogue.DialogueScreen;
import com.ultirpg.client.enhance.EnhanceOffer;
import com.ultirpg.client.enhance.EnhanceScreen;
import com.ultirpg.client.enhance.ForgeScreen;
import com.ultirpg.client.enhance.ForgeTab;
import com.ultirpg.client.enhance.InheritOffer;
import com.ultirpg.client.enhance.InheritScreen;
import com.ultirpg.client.network.ForgeReplyPayload;
import com.ultirpg.client.network.SkillHudPayload;
import com.ultirpg.client.network.SkillKeyPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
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
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;

/**
 * Enhances and inherits against the real test server, prepared by UltiRPG/records/28-enhance/setup.py, whose chances
 * are all 0 or 100. The account must be an operator.
 */
final class ForgeServerChecks extends ServerChecks {

    private static final Path PLUGINS = Path.of(System.getProperty("ultirpg.serverPlugins", ""));
    private static final Path SETTINGS = PLUGINS.resolve("UltiRpgCore/enhance.yml");
    private static final Path CONFIG = PLUGINS.resolve("UltiRpgCore/config.yml");
    private static final String LEVEL = "ULTIRPG_ENHANCE_LEVEL";
    private final String name = client.getSession().getUsername();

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
                List.of("시험용 검", "1티어", "다음 단계: 공격력 11")), lines);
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
                && offer().balance() == 1_000_000 && offer().level() == 0
                && offer().attack() == 10 && offer().nextAttack() == 11);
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
                "강화한 공격력: 20 (+10)", "최대 단계")), lines);
        close();
        send(ForgeReplyPayload.select(game.on(() -> slot("ENHANCE_TEST2"))));
        send(ForgeReplyPayload.enhance(old + 2));
        Checks.pause(400);
        game.check("창을 닫은 뒤의 요청은 무시", () -> level("ENHANCE_TEST2") == 0);
    }

    private void reloading() {
        open();
        choose("ENHANCE_TEST2");
        rewrite(SETTINGS, "price: 1000, attack: 10,", "price: 1500, attack: 12.5,");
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
        game.check("바뀐 효과가 설명에 바로 보임", () -> describe("ENHANCE_TEST2").contains("강화한 공격력: 11.3 (+1.3)"));
        rewrite(SETTINGS, "price: 천원, attack: 12.5,", "price: 1000, attack: 10,");
        rewrite(SETTINGS, "max-level: 5", "max-level: 3");
        command("얼티 관리 설정다시읽기");
        waitFor(() -> describe("ENHANCE_TEST1").contains("강화한 공격력: 15 (+5)"));
        List<String> lines = game.on(() -> describe("ENHANCE_TEST1"));
        game.check("최대 단계를 낮추면 단계는 남고 효과만 줄어듦", lines.contains("강화한 공격력: 15 (+5)")
                && lines.getFirst().equals("+5 시험용 검"), lines);
        rewrite(SETTINGS, "max-level: 3", "max-level: 5");
        command("얼티 관리 설정다시읽기");
        waitFor(() -> describe("ENHANCE_TEST1").contains("강화한 공격력: 20 (+10)"));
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
        game.check("계승 견적", () -> field(client.currentScreen, "offer").equals(new InheritOffer(11, 20, 1, 500, 993_500)));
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

    /** Hits a golem and checks that enhancing adds to the attack power of the weapon, and to nothing else. */
    void damage() {
        game.size(1280, 720, 3);
        waitLong(() -> client.player != null && client.world != null);
        Checks.pause(5000);
        game.check("6번 칸이 빈 채로 접속하면 기본 공격이 장착됨", () -> basicAttackShown()); // setup.py empties the slot
        game.run(() -> client.setScreen(null));
        command("execute in minecraft:overworld run minecraft:tp @s 3000 200 3000 0 10");
        Checks.pause(3000);
        command("fill 2985 199 2985 3015 199 3045 stone"); // charging skills need room
        prepare("ENHANCE_TEST3", "ENHANCE_TEST4", "ENHANCE_TEST1");
        command("minecraft:kill @e[tag=forge]");
        waitFor(() -> golem() == null);
        command("summon iron_golem 3000.5 200 3003 {NoAI:1b,Tags:[\"forge\"],Health:1024f,"
                + "attributes:[{id:\"minecraft:generic.max_health\",base:1024d}]}");
        waitFor(() -> golem() != null);
        command("mmocore admin nocd " + name);
        command("mmocore admin force-class " + name + " WARRIOR4");
        Checks.pause(500);
        command("mmocore admin level set " + name + " main 100");
        rewrite(CONFIG, "basic-attack:\n  enabled: true", "basic-attack:\n  enabled: false"); // otherwise only skills hurt
        command("얼티 관리 설정다시읽기");
        Checks.pause(700);
        Runnable attack = () -> client.interactionManager.attackEntity(client.player, golem());
        double plain = hit("ENHANCE_TEST3", 0, attack);
        compare("+1이면 공격력 10만큼 더 아픔", plain + 10, hit("ENHANCE_TEST3", 1, attack));
        compare("강화하지 않은 무기로 바꾸면 늘지 않음", plain, hit("ENHANCE_TEST1", 0, attack));
        hold("ENHANCE_TEST3");
        rewrite(SETTINGS, "price: 1000, attack: 100,", "price: 1000, attack: 50,");
        reload("강화한 공격력: 15 (+5)");
        compare("설정을 다시 읽으면 들고 있는 무기도 바뀜", plain + 5, hit("ENHANCE_TEST3", 1, attack));
        rewrite(SETTINGS, "price: 1000, attack: 50,", "price: 1000, attack: 100,");
        reload("강화한 공격력: 20 (+10)");
        hit("ENHANCE_TEST4", 1, attack);
        command("mmocore admin level set " + name + " main 1");
        Checks.pause(1000);
        command("mmocore admin level set " + name + " main 100");
        Checks.pause(1000);
        compare("레벨이 낮아 못 쓰다가 다시 쓸 수 있게 되면 적용됨", plain + 10, hit("ENHANCE_TEST4", 1, attack));
        command("mmocore admin slot bind " + name + " 1 BRUTAL_STRIKE");
        Checks.pause(200);
        Runnable skill = () -> ClientPlayNetworking.send(new SkillKeyPayload((byte) 0, SkillKeyPayload.ACTION_PRESS));
        double fixed = hit("ENHANCE_TEST3", 0, skill);
        compare("피해가 고정된 스킬은 그대로", fixed, hit("ENHANCE_TEST3", 1, skill));
        rewrite(CONFIG, "basic-attack:\n  enabled: false", "basic-attack:\n  enabled: true");
        command("얼티 관리 설정다시읽기");
        Checks.pause(700);
        command("mmocore admin force-class " + name + " HUMAN");
        Checks.pause(500);
        List<Float> hits = mash(attack);
        game.check("직업이 없으면 연타해도 피해 없음", hits.isEmpty(), hits);
        String told = game.on(() -> String.valueOf(field(client.inGameHud, "overlayMessage")));
        game.check("직업이 필요하다고 알림", told.contains("직업을 얻어야"), told);
        command("mmocore admin force-class " + name + " WARRIOR4");
        Checks.pause(1000);
        List<Float> skills = mash(attack);
        game.check("직업을 얻으면 기본 공격이 자동 장착되고, 연타해도 스킬 피해만 들어감", !skills.isEmpty()
                && skills.stream().allMatch(hit -> Math.abs(hit - fixed) < 0.3), skills);
        command("minecraft:kill @e[tag=forge]");
        command("fill 2985 199 2985 3015 199 3045 air");
        Checks.pause(300);
    }

    private static boolean basicAttackShown() {
        Object mod = FabricLoader.getInstance().getEntrypoints("client", ClientModInitializer.class).stream()
                .filter(UltiRpgClientMod.class::isInstance).findFirst().orElseThrow();
        Object[] slots = (Object[]) field(field(mod, "skillHudState"), "slots");
        return ((SkillHudPayload.SlotData) field(slots[5], "data")).bound();
    }

    /** Attacks twenty times a second for three seconds. */
    private List<Float> mash(Runnable attack) {
        command("minecraft:tp @s 3000.5 200 3000.5 0 10");
        command("data merge entity @e[tag=forge,limit=1,sort=nearest] {Health:1024f}");
        waitFor(() -> golem().getHealth() == 1024);
        List<Float> hits = new ArrayList<>();
        float before = 1024;
        for (int i = 0; i < 60; i++) {
            game.run(attack);
            Checks.pause(50);
            float health = game.on(() -> golem().getHealth());
            if (health < before) {
                hits.add(Math.round((before - health) * 10) / 10f);
            }
            before = health;
        }
        return hits;
    }

    private IronGolemEntity golem() {
        return StreamSupport.stream(client.world.getEntities().spliterator(), false)
                .filter(IronGolemEntity.class::isInstance).map(IronGolemEntity.class::cast)
                .filter(Entity::isAlive).findFirst().orElse(null);
    }

    /** Reloads until the weapon is described so; the other part may have broken the shared file for a moment. */
    private void reload(String line) {
        for (int i = 0; i < 20 && !game.on(() -> describe("ENHANCE_TEST3").contains(line)); i++) {
            command("얼티 관리 설정다시읽기");
            Checks.pause(700);
        }
    }

    private void compare(String what, double expected, double damage) {
        game.check(what, damage > 0 && Math.abs(damage - expected) < 0.3, "%.1f, 예상 %.1f".formatted(damage, expected));
    }

    /** @return the usual damage of one hit, or 0 if the golem was never hurt */
    private double hit(String weapon, int level, Runnable start) {
        List<Float> hits = hits(weapon, level, start);
        return hits.isEmpty() ? 0 : usual(hits);
    }

    /** @return the most frequent damage, the higher one of two; the number of hits varies. Burning (1) is not part of the attack */
    private static double usual(List<Float> hits) {
        return hits.stream().filter(hit -> hit != 1).max(Comparator.<Float>comparingInt(hit -> Collections.frequency(hits, hit))
                .thenComparing(Comparator.naturalOrder())).orElse(1f);
    }

    /** Attacks until the golem is hurt, and returns every loss of health. */
    private List<Float> hits(String weapon, int level, Runnable start) {
        hold(weapon);
        command("얼티 강화 단계 " + name + " " + level);
        command("mmocore admin resource-mana set " + name + " 1000");
        command("minecraft:tp @s 3000.5 200 3000.5 0 10");
        command("minecraft:tp @e[tag=forge] 3000.5 200 3003");
        command("data merge entity @e[tag=forge,limit=1,sort=nearest] {Health:1024f}");
        waitFor(() -> level(weapon) == level && golem().getHealth() == 1024);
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
            Checks.pause(25);
            now = System.currentTimeMillis();
            float health = game.on(() -> golem().getHealth());
            if (health < before) {
                hits.add(Math.round((before - health) * 10) / 10f);
                end = now + 500;
            }
            before = health;
        }
        return hits;
    }
}
