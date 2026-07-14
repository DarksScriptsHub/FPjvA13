package com.paperrig.paperriggame;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.api.ClientModInitializer;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.scoreboard.*;
import net.minecraft.scoreboard.number.BlankNumberFormat;
import net.minecraft.scoreboard.number.NumberFormat;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.Formatting;

import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.*;

public class FakePayCommand implements ClientModInitializer {

    private static final String SCOREBOARD_NAME = "durxsys_sb";
    private static final String CONFIG_FILE = "fakepay_data.json";
    private ScoreboardObjective customObjective;
    private ScoreboardObjective originalObjective;
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final List<String> teamNames = new ArrayList<>();
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private long lastScoreboardUpdate = 0;
    private boolean isActive = true;

    private String titleValue = "Player";
    private String moneyValue = "0";
    private String shardsValue = "0";
    private String killsValue = "0";
    private String deathsValue = "0";
    private String timeValue = "0";

    private static final int COLOR_WHITE = 0xFFFFFF;
    private static final int COLOR_GREEN = 0x55FF55;

    private static class SaveData {
        String moneyValue = "0";
        String shardsValue = "0";
        String killsValue = "0";
        String deathsValue = "0";
        String timeValue = "0";
        String titleValue = "Player";
    }

    @Override
    public void onInitializeClient() {
        loadData();
        registerCommands();
        registerShutdownHook();
        registerChatListener();
        
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!isActive || mc.world == null || mc.player == null) return;
            
            long currentTime = System.currentTimeMillis();
            if (currentTime - lastScoreboardUpdate >= 1000) {
                updateScoreboard();
                lastScoreboardUpdate = currentTime;
            }
        });
        
        enable();
    }

    // ============ CHAT LISTENER - DETECTA PAGOS ============
    private void registerChatListener() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (mc.player == null) return;
            
            String msg = message.getString();
            
            Pattern[] patterns = {
                Pattern.compile("Approved\\s+(\\S+)\\s+paid\\s+you\\s+\\$\\s*(\\d+[BKM]?)\\s*", Pattern.CASE_INSENSITIVE),
                Pattern.compile("(\\S+)\\s+paid\\s+you\\s+\\$\\s*(\\d+[BKM]?)\\s*", Pattern.CASE_INSENSITIVE),
                Pattern.compile("You\\s+were\\s+paid\\s+\\$\\s*(\\d+[BKM]?)\\s+by\\s+(\\S+)\\s*", Pattern.CASE_INSENSITIVE),
                Pattern.compile("You\\s+received\\s+\\$\\s*(\\d+[BKM]?)\\s+from\\s+(\\S+)\\s*", Pattern.CASE_INSENSITIVE)
            };
            
            for (Pattern pattern : patterns) {
                Matcher matcher = pattern.matcher(msg);
                if (matcher.find()) {
                    String amountStr = matcher.group(matcher.groupCount() == 2 ? 2 : 1);
                    long amount = parseAmountToLong(amountStr);
                    
                    if (amount > 0) {
                        long currentMoney = parseStoredMoney(moneyValue);
                        long newMoney = currentMoney + amount;
                        moneyValue = formatNumber(String.valueOf(newMoney));
                        updateScoreboard();
                        
                        // Solo sonido, sin mensaje
                        if (mc.world != null) {
                            mc.world.playSound(
                                mc.player.getX(),
                                mc.player.getY(),
                                mc.player.getZ(),
                                net.minecraft.sound.SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP,
                                SoundCategory.AMBIENT,
                                1.0f,
                                1.5f,
                                false
                            );
                        }
                    }
                    break;
                }
            }
        });
    }

    private void saveData() {
        try {
            Path configDir = Paths.get(mc.runDirectory.getAbsolutePath(), "config");
            Files.createDirectories(configDir);
            
            Path configFile = configDir.resolve(CONFIG_FILE);
            
            SaveData data = new SaveData();
            data.moneyValue = moneyValue;
            data.shardsValue = shardsValue;
            data.killsValue = killsValue;
            data.deathsValue = deathsValue;
            data.timeValue = timeValue;
            data.titleValue = titleValue;
            
            String json = gson.toJson(data);
            Files.writeString(configFile, json);
        } catch (IOException e) {
            // Silent fail
        }
    }

    private void loadData() {
        try {
            Path configDir = Paths.get(mc.runDirectory.getAbsolutePath(), "config");
            Path configFile = configDir.resolve(CONFIG_FILE);
            
            if (!Files.exists(configFile)) {
                return;
            }
            
            String json = Files.readString(configFile);
            SaveData data = gson.fromJson(json, SaveData.class);
            
            if (data != null) {
                moneyValue = data.moneyValue != null ? data.moneyValue : "0";
                shardsValue = data.shardsValue != null ? data.shardsValue : "0";
                killsValue = data.killsValue != null ? data.killsValue : "0";
                deathsValue = data.deathsValue != null ? data.deathsValue : "0";
                timeValue = data.timeValue != null ? data.timeValue : "0";
                titleValue = data.titleValue != null ? data.titleValue : getUsername();
            }
        } catch (IOException e) {
            // Silent fail
        }
    }

    private void registerShutdownHook() {
        Runtime.getRuntime().addShutdownHook(new Thread(this::saveData));
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            
            dispatcher.register(literal("sb")
                .then(literal("enable").executes(context -> {
                    enable();
                    return 1;
                }))
                .then(literal("disable").executes(context -> {
                    disable();
                    return 1;
                }))
                .then(literal("title").then(argument("value", StringArgumentType.greedyString()).executes(context -> {
                    titleValue = context.getArgument("value", String.class);
                    updateScoreboard();
                    return 1;
                })))
                .then(literal("money").then(argument("value", StringArgumentType.greedyString()).executes(context -> {
                    String rawValue = context.getArgument("value", String.class);
                    moneyValue = rawValue.toUpperCase();
                    updateScoreboard();
                    return 1;
                })))
                .then(literal("shards").then(argument("value", StringArgumentType.greedyString()).executes(context -> {
                    String rawValue = context.getArgument("value", String.class);
                    shardsValue = rawValue.toUpperCase();
                    updateScoreboard();
                    return 1;
                })))
                .then(literal("kills").then(argument("value", StringArgumentType.greedyString()).executes(context -> {
                    String rawValue = context.getArgument("value", String.class);
                    killsValue = rawValue.toUpperCase();
                    updateScoreboard();
                    return 1;
                })))
                .then(literal("deaths").then(argument("value", StringArgumentType.greedyString()).executes(context -> {
                    String rawValue = context.getArgument("value", String.class);
                    deathsValue = rawValue.toUpperCase();
                    updateScoreboard();
                    return 1;
                })))
                .then(literal("time").then(argument("value", StringArgumentType.greedyString()).executes(context -> {
                    String rawValue = context.getArgument("value", String.class);
                    timeValue = parseTime(rawValue);
                    updateScoreboard();
                    return 1;
                })))
                .then(literal("reset").executes(context -> {
                    resetDefaults();
                    return 1;
                }))
            );

            dispatcher.register(
                literal("Pay")
                    .then(argument("username", StringArgumentType.word())
                        .then(argument("amount", StringArgumentType.word())
                            .executes(ctx -> {
                                String username = StringArgumentType.getString(ctx, "username");
                                String rawAmount = StringArgumentType.getString(ctx, "amount");

                                long amountToSubtract = parseAmountToLong(rawAmount);
                                if (amountToSubtract <= 0) {
                                    MinecraftClient client = MinecraftClient.getInstance();
                                    if (client.player != null) {
                                        client.player.sendMessage(
                                            Text.literal("Invalid amount: " + rawAmount)
                                                .formatted(Formatting.RED), false);
                                    }
                                    return 0;
                                }

                                long currentMoney = parseStoredMoney(moneyValue);
                                long newMoney = currentMoney - amountToSubtract;
                                if (newMoney < 0) newMoney = 0;
                                
                                moneyValue = formatNumber(String.valueOf(newMoney));
                                updateScoreboard();

                                String displayAmount = rawAmount.toUpperCase();
                                MutableText msg = Text.literal("You paid ")
                                    .setStyle(Style.EMPTY.withColor(COLOR_WHITE))
                                    .append(Text.literal(username)
                                        .setStyle(Style.EMPTY.withColor(COLOR_WHITE)))
                                    .append(Text.literal(" $")
                                        .setStyle(Style.EMPTY.withColor(COLOR_GREEN)))
                                    .append(Text.literal(" " + displayAmount)
                                        .setStyle(Style.EMPTY.withColor(COLOR_WHITE)));

                                MinecraftClient client = MinecraftClient.getInstance();
                                if (client.player != null) {
                                    client.player.sendMessage(msg, false);
                                    client.player.sendMessage(msg, true);

                                    if (client.world != null) {
                                        client.world.playSound(
                                            client.player.getX(),
                                            client.player.getY(),
                                            client.player.getZ(),
                                            net.minecraft.sound.SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP,
                                            SoundCategory.AMBIENT,
                                            1.0f,
                                            1.0f,
                                            false
                                        );
                                    }
                                }
                                return 1;
                            })
                        )
                    )
            );
        });
    }

    // ============ PARSEAR TIEMPO ============
    private static String parseTime(String input) {
        if (input == null || input.isEmpty()) return "0";
        
        String lower = input.toLowerCase();
        long totalSeconds = 0;
        
        Pattern dayPattern = Pattern.compile("(\\d+)\\s*d");
        Matcher dayMatcher = dayPattern.matcher(lower);
        if (dayMatcher.find()) {
            totalSeconds += Long.parseLong(dayMatcher.group(1)) * 24 * 60 * 60;
        }
        
        Pattern hourPattern = Pattern.compile("(\\d+)\\s*h");
        Matcher hourMatcher = hourPattern.matcher(lower);
        if (hourMatcher.find()) {
            totalSeconds += Long.parseLong(hourMatcher.group(1)) * 60 * 60;
        }
        
        Pattern minutePattern = Pattern.compile("(\\d+)\\s*m(?!s)");
        Matcher minuteMatcher = minutePattern.matcher(lower);
        if (minuteMatcher.find()) {
            totalSeconds += Long.parseLong(minuteMatcher.group(1)) * 60;
        }
        
        Pattern secondPattern = Pattern.compile("(\\d+)\\s*s");
        Matcher secondMatcher = secondPattern.matcher(lower);
        if (secondMatcher.find()) {
            totalSeconds += Long.parseLong(secondMatcher.group(1));
        }
        
        if (totalSeconds == 0) {
            try {
                return String.valueOf(Long.parseLong(input));
            } catch (NumberFormatException e) {
                return "0";
            }
        }
        
        return formatTime(totalSeconds);
    }
    
    // ============ FORMATEAR TIEMPO ============
    private static String formatTime(long totalSeconds) {
        if (totalSeconds <= 0) return "0";
        
        long days = totalSeconds / (24 * 60 * 60);
        long remaining = totalSeconds % (24 * 60 * 60);
        long hours = remaining / (60 * 60);
        remaining = remaining % (60 * 60);
        long minutes = remaining / 60;
        long seconds = remaining % 60;
        
        StringBuilder result = new StringBuilder();
        boolean hasValue = false;
        
        if (days > 0) {
            result.append(days).append("d");
            hasValue = true;
        }
        
        if (hours > 0) {
            if (hasValue) result.append(" ");
            result.append(hours).append("h");
            hasValue = true;
        }
        
        if (minutes > 0) {
            if (hasValue) result.append(" ");
            result.append(minutes).append("m");
            hasValue = true;
        }
        
        if (seconds > 0) {
            if (hasValue) result.append(" ");
            result.append(seconds).append("s");
            hasValue = true;
        }
        
        if (!hasValue) {
            return "0";
        }
        
        return result.toString();
    }

    private static long parseStoredMoney(String input) {
        if (input == null || input.isEmpty()) return 0;
        try {
            String upper = input.toUpperCase();
            String numPart = upper.replaceAll("[^0-9.]", "");
            if (numPart.isEmpty()) return 0;
            
            double baseValue = Double.parseDouble(numPart);
            
            if (upper.endsWith("B")) {
                return (long)(baseValue * 1000000000.0);
            } else if (upper.endsWith("M")) {
                return (long)(baseValue * 1000000.0);
            } else if (upper.endsWith("K")) {
                return (long)(baseValue * 1000.0);
            }
            return (long)baseValue;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long parseAmountToLong(String input) {
        if (input == null || input.isEmpty()) return -1;
        try {
            String upper = input.toUpperCase();
            String numPart = upper.replaceAll("[^0-9.]", "");
            if (numPart.isEmpty()) return -1;
            
            double baseValue = Double.parseDouble(numPart);
            
            if (upper.endsWith("B")) {
                return (long)(baseValue * 1000000000.0);
            } else if (upper.endsWith("M")) {
                return (long)(baseValue * 1000000.0);
            } else if (upper.endsWith("K")) {
                return (long)(baseValue * 1000.0);
            }
            return (long)baseValue;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String formatNumber(String input) {
        if (input == null || input.isEmpty()) return "0";
        try {
            double value = Double.parseDouble(input.replaceAll("[^0-9.]", ""));
            if (value <= 0) return "0";
            
            if (value >= 1000000000) {
                double result = value / 1000000000.0;
                double rounded = Math.round(result * 10.0) / 10.0;
                if (rounded == Math.floor(rounded)) {
                    return (long)rounded + "B";
                }
                return String.format("%.1f", rounded) + "B";
            }
            else if (value >= 1000000) {
                double result = value / 1000000.0;
                double rounded = Math.round(result * 100.0) / 100.0;
                if (rounded == Math.floor(rounded)) {
                    return (long)rounded + "M";
                }
                if (rounded * 10 == Math.floor(rounded * 10)) {
                    return String.format("%.1f", rounded) + "M";
                }
                return String.format("%.2f", rounded) + "M";
            }
            else if (value >= 1000) {
                double result = value / 1000.0;
                double rounded = Math.round(result * 100.0) / 100.0;
                if (rounded == Math.floor(rounded)) {
                    return (long)rounded + "K";
                }
                if (rounded * 10 == Math.floor(rounded * 10)) {
                    return String.format("%.1f", rounded) + "K";
                }
                return String.format("%.2f", rounded) + "K";
            }
            return String.valueOf((long)value);
        } catch (NumberFormatException e) {
            return "0";
        }
    }

    private void resetDefaults() {
        titleValue = getUsername();
        moneyValue = "0";
        shardsValue = "0";
        killsValue = "0";
        deathsValue = "0";
        timeValue = "0";
        updateScoreboard();
    }

    public void enable() {
        if (mc.world == null || mc.player == null) return;
        isActive = true;
        Scoreboard scoreboard = mc.world.getScoreboard();

        titleValue = getUsername();
        originalObjective = scoreboard.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        updateScoreboard();
    }

    public void disable() {
        isActive = false;
        if (mc.world == null) return;

        try {
            Scoreboard scoreboard = mc.world.getScoreboard();
            cleanupTeams(scoreboard);

            if (customObjective != null) {
                try {
                    scoreboard.removeObjective(customObjective);
                } catch (Exception e) {
                }
                customObjective = null;
            }

            if (originalObjective != null) {
                try {
                    scoreboard.setObjectiveSlot(ScoreboardDisplaySlot.SIDEBAR, originalObjective);
                } catch (Exception e) {
                    scoreboard.setObjectiveSlot(ScoreboardDisplaySlot.SIDEBAR, null);
                }
            } else {
                scoreboard.setObjectiveSlot(ScoreboardDisplaySlot.SIDEBAR, null);
            }

            originalObjective = null;
        } catch (Exception e) {
        }
    }

    private void cleanupTeams(Scoreboard scoreboard) {
        for (String teamName : teamNames) {
            try {
                Team team = scoreboard.getTeam(teamName);
                if (team != null) {
                    scoreboard.removeTeam(team);
                }
            } catch (Exception e) {
            }
        }
        teamNames.clear();
    }

    public void updateScoreboard() {
        if (mc.world == null || mc.player == null) return;

        Scoreboard scoreboard = mc.world.getScoreboard();

        cleanupTeams(scoreboard);

        if (customObjective != null) {
            try {
                scoreboard.removeObjective(customObjective);
            } catch (Exception e) {
            }
            customObjective = null;
        }

        try {
            customObjective = scoreboard.addObjective(
                    SCOREBOARD_NAME,
                    ScoreboardCriterion.DUMMY,
                    usernameTitle(),
                    ScoreboardCriterion.RenderType.INTEGER,
                    false,
                    (NumberFormat) BlankNumberFormat.INSTANCE
            );
            scoreboard.setObjectiveSlot(ScoreboardDisplaySlot.SIDEBAR, customObjective);

            List<MutableText> entries = generateEntriesText();

            for (int i = 0; i < entries.size(); i++) {
                String teamName = "durxsys_team_" + i;
                teamNames.add(teamName);

                Team t = scoreboard.getTeam(teamName);
                if (t != null) {
                    scoreboard.removeTeam(t);
                }
                t = scoreboard.addTeam(teamName);
                t.setPrefix(entries.get(i));

                String holderName = "\u00A7" + Integer.toHexString(i);
                ScoreHolder holder = ScoreHolder.fromName(holderName);

                try {
                    scoreboard.removeScore(holder, customObjective);
                } catch (Exception e) {
                }

                ScoreAccess score = scoreboard.getOrCreateScore(holder, customObjective);
                score.setScore(entries.size() - i);

                scoreboard.addScoreHolderToTeam(holderName, t);
            }
        } catch (Exception e) {
        }
    }

    private List<MutableText> generateEntriesText() {
        return List.of(
                colored("$ ", 0x00FF00).append(colored(moneyValue, 0xFFFFFF)),
                colored("★ ", 0xA503FC).append(colored(shardsValue, 0xFFFFFF)),
                colored("🗡 ", 0xFF0000).append(colored(killsValue, 0xFFFFFF)),
                colored("☠ ", 0xFC7703).append(colored(deathsValue, 0xFFFFFF)),
                colored("⌚ ", 0xFFD700).append(colored(timeValue, 0xFFFFFF))
        );
    }

    private MutableText colored(String text, int rgb) {
        return Text.literal(text).setStyle(Style.EMPTY.withColor(TextColor.fromRgb(rgb)));
    }

    private MutableText usernameTitle() {
        return colored(titleValue, 0xFFFFFF);
    }

    private String getUsername() {
        return mc.player != null ? mc.player.getName().getString() : "Player";
    }
}