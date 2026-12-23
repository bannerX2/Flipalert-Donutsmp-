package flip;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

class FlipCommands {
    static void register(FlipAlert mod) {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
            ClientCommands.literal("flip")
                .executes(c -> say(
                    "§6§lFlip Alert\n§f/flip menu§7, §fbest§7, §fon§7, §foff§7, §ftips§7, §freminders\n"
                    + "§f/flip margin <percent>\n§f/flip calc <buy price> <how many per craft> <sell price>"))
                .then(ClientCommands.literal("menu").executes(c -> {
                    mod.openMenu = true;
                    return 1;
                }))
                .then(ClientCommands.literal("best").executes(c -> {
                    mod.showBest(Minecraft.getInstance());
                    return 1;
                }))
                .then(ClientCommands.literal("on").executes(c -> {
                    mod.enabled = true;
                    return saved(mod, "Alerts on");
                }))
                .then(ClientCommands.literal("off").executes(c -> {
                    mod.enabled = false;
                    return saved(mod, "Alerts off");
                }))
                .then(ClientCommands.literal("tips").executes(c -> {
                    mod.tips = !mod.tips;
                    return saved(mod, "Tips " + (mod.tips ? "on" : "off"));
                }))
                .then(ClientCommands.literal("reminders").executes(c -> {
                    mod.reminders = !mod.reminders;
                    return saved(mod, "Reminders " + (mod.reminders ? "on" : "off"));
                }))
                .then(ClientCommands.literal("margin")
                    .then(ClientCommands.argument("percent", IntegerArgumentType.integer(0, 1000)).executes(c -> {
                        mod.minMargin = IntegerArgumentType.getInteger(c, "percent") / 100.0;
                        return saved(mod, "Min margin " + Math.round(mod.minMargin * 100) + "%");
                    })))
                .then(ClientCommands.literal("calc")
                    .then(ClientCommands.argument("buy", DoubleArgumentType.doubleArg(0))
                        .then(ClientCommands.argument("count", IntegerArgumentType.integer(1))
                            .then(ClientCommands.argument("sell", DoubleArgumentType.doubleArg(0)).executes(c -> {
                                double cost = DoubleArgumentType.getDouble(c, "buy")
                                    * IntegerArgumentType.getInteger(c, "count") * mod.tax;
                                double profit = DoubleArgumentType.getDouble(c, "sell") - cost;
                                return say(String.format("%sProfit per craft: $%,.0f §7(per 64: $%,.0f)",
                                    profit > 0 ? "§a" : "§c", profit, 64 * profit));
                            })))))));
    }

    private static int saved(FlipAlert mod, String text) {
        mod.saveSettings();
        return say("§a" + text);
    }

    private static int say(String text) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.player.sendSystemMessage(Component.literal(text));
        return 1;
    }
}
