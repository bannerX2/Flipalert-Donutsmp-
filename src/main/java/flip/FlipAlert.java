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

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/** Reads prices from /orders screens YOU open. Never clicks or sends anything. */
public class FlipAlert implements ClientModInitializer {
    private boolean enabled = true, sound = true;
    private double tax = 1.02, minMargin = 0.15, minProfit = 0;
    private long maxAge = 10 * 60 * 1000;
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
        new Recipe("bone_block", 1, "bone_meal", 9));

    private final Map<String, Price> prices = new HashMap<>();
    private final Map<Recipe, Long> alerted = new HashMap<>();

    @Override
    public void onInitializeClient() {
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
            if (in == null || out == null) continue;
            if (now - in.time() > maxAge || now - out.time() > maxAge) continue;
            double cost = in.value() * r.inCount() * tax;
            double profit = out.value() * r.outCount() - cost;
            if (profit / cost < minMargin || profit < minProfit) continue;
            if (now - alerted.getOrDefault(r, 0L) < maxAge) continue;
            alerted.put(r, now);
            client.player.sendSystemMessage(Component.literal(String.format(
                "[FLIP] %d %s -> %d %s: +$%,.0f per craft (%.0f%%)",
                r.inCount(), r.in(), r.outCount(), r.out(), profit, 100 * profit / cost)));
            if (sound) client.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f, 1f);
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
