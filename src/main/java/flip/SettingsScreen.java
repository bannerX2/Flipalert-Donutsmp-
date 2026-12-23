package flip;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

class SettingsScreen extends Screen {
    private final FlipAlert mod;
    private int y;

    SettingsScreen(FlipAlert mod) {
        super(Component.literal("Flip Alert"));
        this.mod = mod;
    }

    @Override
    protected void init() {
        y = Math.max(4, height / 2 - 115);
        add(() -> "§6§l✦ FLIP ALERT ✦", () -> {}).active = false;
        add(() -> "Alerts: " + onOff(mod.enabled), () -> mod.enabled = !mod.enabled);
        add(() -> "Sound: " + onOff(mod.sound), () -> mod.sound = !mod.sound);
        add(() -> "Tips: " + onOff(mod.tips), () -> mod.tips = !mod.tips);
        add(() -> "Reminders: " + onOff(mod.reminders), () -> mod.reminders = !mod.reminders);
        add(() -> "Min margin: §e" + Math.round(mod.minMargin * 100) + "%",
            () -> mod.minMargin = next(mod.minMargin * 100, 0, 5, 10, 15, 25, 50, 100) / 100);
        add(() -> "Min profit per craft: §a$" + Math.round(mod.minProfit),
            () -> mod.minProfit = next(mod.minProfit, 0, 100, 500, 1000, 5000, 10000));
        add(() -> "Tax: §c" + Math.round((mod.tax - 1) * 100) + "%",
            () -> mod.tax = mod.tax > 1 ? 1 : 1.02);
        add(() -> "Price memory: §b" + mod.maxAge / 60000 + " min",
            () -> mod.maxAge = (long) next(mod.maxAge / 60000.0, 2, 5, 10, 30) * 60000);
        add(() -> "§6Show best flips", () -> mod.showBest(minecraft));
        add(() -> "§aSave & close", () -> minecraft.gui.setScreen(null));
    }

    private Button add(Supplier<String> label, Runnable click) {
        Button button = Button.builder(Component.literal(label.get()), b -> {
            click.run();
            b.setMessage(Component.literal(label.get()));
        }).bounds(width / 2 - 100, y, 200, 20).build();
        y += 21;
        return addRenderableWidget(button);
    }

    @Override
    public void removed() {
        mod.saveSettings();
    }

    private static String onOff(boolean on) {
        return on ? "§aON" : "§cOFF";
    }

    private static double next(double now, double... options) {
        for (double option : options) {
            if (option > now + 0.001) return option;
        }
        return options[0];
    }
}
