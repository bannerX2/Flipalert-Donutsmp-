package flip;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Reads prices from /orders screens YOU open. Never clicks or sends anything. */
public class FlipAlert implements ClientModInitializer {
    boolean openMenu;
    boolean enabled = true, sound = true, tips = true, reminders = false;
    private long lastReminder = System.currentTimeMillis();
    private final Map<String, Long> tipped = new HashMap<>();
    double tax = 1.02, minMargin = 0.15, minProfit = 0;
    long maxAge = 10 * 60 * 1000;
    private static final Pattern PRICE =
        Pattern.compile("\\$\\s*([\\d.,]+)\\s*([KMB]?)\\s*each", Pattern.CASE_INSENSITIVE);

    record Recipe(String in, int inCount, String out, int outCount) {}
    record Price(double value, long time) {}

    private static final List<Recipe> RECIPES = List.of(
        new Recipe("coal", 9, "coal_block", 1),
        new Recipe("redstone", 9, "redstone_block", 1),
        new Recipe("clay_ball", 4, "clay", 1),
        new Recipe("quartz", 4, "quartz_block", 1),
        new Recipe("emerald_block", 1, "emerald", 9),
        new Recipe("raw_iron_block", 1, "raw_iron", 9),
        new Recipe("bone", 1, "bone_meal", 3),
        new Recipe("diamond", 9, "diamond_block", 1),
        new Recipe("lapis_lazuli", 9, "lapis_block", 1),
        new Recipe("iron_ingot", 9, "iron_block", 1),
        new Recipe("gold_ingot", 9, "gold_block", 1),
        new Recipe("wheat", 9, "hay_block", 1),
        new Recipe("slime_ball", 9, "slime_block", 1),
        new Recipe("dried_kelp", 9, "dried_kelp_block", 1),
        new Recipe("glowstone_dust", 4, "glowstone", 1),
        new Recipe("iron_block", 1, "iron_ingot", 9),
        new Recipe("redstone_block", 1, "redstone", 9),
        new Recipe("coal_block", 1, "coal", 9),
        new Recipe("bone_block", 1, "bone_meal", 9));

    private final Map<String, Price> prices = new HashMap<>();
    private final Map<Recipe, Long> alerted = new HashMap<>();

    @Override
    public void onInitializeClient() {
        loadSettings();
        FlipCommands.register(this);
        KeyMapping.Category category = KeyMapping.Category.register(
            Identifier.fromNamespaceAndPath("flipalert", "main"));
        KeyMapping open = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.flipalert.settings", InputConstants.Type.KEYBOARD, InputConstants.KEY_Y, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (open.consumeClick()) client.gui.setScreen(new SettingsScreen(this));
            if (openMenu) {
                openMenu = false;
                client.gui.setScreen(new SettingsScreen(this));
            }
            if (reminders && client.player != null
                    && System.currentTimeMillis() - lastReminder > 10 * 60_000) {
                lastReminder = System.currentTimeMillis();
                client.player.sendSystemMessage(Component.literal(
                    "§b§lREMINDER §7Check your flips in /orders."));
            }
        });
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> box)) return;
            if (!screen.getTitle().getString().toLowerCase(Locale.ROOT).contains("order")) return;
            loadSettings();
            if (!enabled) return;
            ScreenEvents.afterTick(screen).register(s -> scan(client, box));
        });
    }

    /** config/flipalert.properties, re-read each time an order screen opens. */
    private void loadSettings() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("flipalert.properties");
        try {
            if (Files.notExists(file)) {
                Files.writeString(file, """
                    enabled=true
                    sound=true
                    tips=true
                    reminders=false
                    min_margin_percent=15
                    min_profit_per_craft=0
                    tax_percent=2
                    price_memory_minutes=10
                    """);
            }
            Properties p = new Properties();
            try (var reader = Files.newBufferedReader(file)) { p.load(reader); }
            enabled = Boolean.parseBoolean(p.getProperty("enabled", "true").trim());
            sound = Boolean.parseBoolean(p.getProperty("sound", "true").trim());
            tips = Boolean.parseBoolean(p.getProperty("tips", "true").trim());
            reminders = Boolean.parseBoolean(p.getProperty("reminders", "false").trim());
            minMargin = Double.parseDouble(p.getProperty("min_margin_percent", "15").trim()) / 100;
            minProfit = Double.parseDouble(p.getProperty("min_profit_per_craft", "0").trim());
            tax = 1 + Double.parseDouble(p.getProperty("tax_percent", "2").trim()) / 100;
            maxAge = (long) (Double.parseDouble(p.getProperty("price_memory_minutes", "10").trim()) * 60_000);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[flipalert] Bad settings file: " + e);
        }
    }

    private void scan(Minecraft client, AbstractContainerScreen<?> box) {
        if (client.player == null) return;
        long now = System.currentTimeMillis();
        Map<String, Double> page = new HashMap<>();
        for (Slot slot : box.getMenu().slots) {
            if (slot.container instanceof Inventory) continue;
            ItemStack stack = slot.getItem();
            ItemLore lore = stack.get(DataComponents.LORE);
            if (stack.isEmpty() || lore == null) continue;
            String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            for (Component line : lore.lines()) {
                Matcher m = PRICE.matcher(line.getString());
                if (m.find()) page.merge(id, number(m.group(1), m.group(2)), Math::max);
            }
        }
        page.forEach((id, value) -> prices.put(id, new Price(value, now)));

        for (Recipe r : RECIPES) {
            Price in = prices.get(r.in()), out = prices.get(r.out());
            boolean seen = page.containsKey(r.in()) || page.containsKey(r.out());
            if (in == null || out == null) {
                if (seen) tip(client, r, "next", "Now check §f"
                    + name(in == null ? r.in() : r.out()) + "§7 in /orders.");
                continue;
            }
            if (now - in.time() > maxAge || now - out.time() > maxAge) continue;
            double cost = in.value() * r.inCount() * tax;
            double profit = out.value() * r.outCount() - cost;
            if (profit / cost < minMargin || profit < minProfit) {
                String flip = name(r.in()) + " → " + name(r.out());
                if (seen) tip(client, r, profit < 0 ? "loss" : "small", profit < 0
                    ? "§cSkip " + flip + ", you would lose money."
                    : "§e" + flip + " only makes a small profit.");
                continue;
            }
            if (now - alerted.getOrDefault(r, 0L) < maxAge) continue;
            alerted.put(r, now);
            client.player.sendSystemMessage(Component.literal(String.format(
                "§8§m      §r §6§l✦ BIG FLIP ✦ §8§m      §r\n"
                + "§7Buy §f%d %s §7→ craft §f%d %s\n"
                + "§7Profit: §a§l+$%,.0f §7per craft §e(%.0f%%)",
                r.inCount(), name(r.in()), r.outCount(), name(r.out()),
                profit, 100 * profit / cost)));
            if (sound) client.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f, 1f);
        }
    }

    void showBest(Minecraft client) {
        if (client.player == null) return;
        long now = System.currentTimeMillis();
        record Result(Recipe r, double profit) {}
        List<Result> results = new ArrayList<>();
        for (Recipe r : RECIPES) {
            Price in = prices.get(r.in()), out = prices.get(r.out());
            if (in == null || out == null) continue;
            if (now - in.time() > maxAge || now - out.time() > maxAge) continue;
            double profit = out.value() * r.outCount() - in.value() * r.inCount() * tax;
            if (profit > 0) results.add(new Result(r, profit));
        }
        results.sort((a, b) -> Double.compare(b.profit(), a.profit()));
        client.player.sendSystemMessage(Component.literal(results.isEmpty()
            ? "§7No profitable flips seen yet. Browse /orders first."
            : "§6§lBest flips (profit per 64 crafts)"));
        for (Result x : results.subList(0, Math.min(3, results.size()))) {
            client.player.sendSystemMessage(Component.literal(String.format(
                "§f%s → %s §a+$%,.0f", name(x.r().in()), name(x.r().out()), 64 * x.profit())));
        }
    }

    private void tip(Minecraft client, Recipe r, String kind, String text) {
        long now = System.currentTimeMillis();
        String key = r + kind;
        if (!tips || now - tipped.getOrDefault(key, 0L) < maxAge) return;
        tipped.put(key, now);
        client.player.sendSystemMessage(Component.literal("§b§lTIP §7" + text));
    }

    private static String name(String id) {
        return id.replace('_', ' ');
    }

    void saveSettings() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("flipalert.properties");
        try {
            Files.writeString(file, "enabled=" + enabled
                + "\nsound=" + sound
                + "\ntips=" + tips
                + "\nreminders=" + reminders
                + "\nmin_margin_percent=" + Math.round(minMargin * 100)
                + "\nmin_profit_per_craft=" + Math.round(minProfit)
                + "\ntax_percent=" + Math.round((tax - 1) * 100)
                + "\nprice_memory_minutes=" + maxAge / 60_000 + "\n");
        } catch (IOException e) {
            System.err.println("[flipalert] Could not save settings: " + e);
        }
    }

    private static double number(String digits, String suffix) {
        double v;
        try { v = Double.parseDouble(digits.replace(",", "")); }
        catch (NumberFormatException e) { return 0; }
        return switch (suffix.toUpperCase(Locale.ROOT)) {
            case "K" -> v * 1e3;
            case "M" -> v * 1e6;
            case "B" -> v * 1e9;
            default -> v;
        };
    }
}
