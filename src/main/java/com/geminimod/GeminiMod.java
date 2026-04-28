package com.geminimod;

import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.*;
import java.util.concurrent.CompletableFuture;

public class GeminiMod implements DedicatedServerModInitializer {

    private static final Path KEY_FILE = FabricLoader.getInstance()
            .getConfigDir().resolve("gemini_api_key.txt");
    private static final String MODEL = "gemma-4-31b-it";
    private static final String API_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/"
            + MODEL + ":generateContent?key=";
    private static final HttpClient HTTP = HttpClient.newHttpClient();



    private static String loadKey() {
        try {
            if (Files.exists(KEY_FILE)) return Files.readString(KEY_FILE).strip();
        } catch (IOException ignored) {}
        return null;
    }

    private static void saveKey(String key) throws IOException {
        Files.writeString(KEY_FILE, key, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    private static void deleteKey() throws IOException { Files.deleteIfExists(KEY_FILE); }

    private static String jsonEscape(String s) {
        return s.replace("\\","\\\\").replace("\"","\\\"").replace("\n","\\n").replace("\r","\\r").replace("\t","\\t");
    }

    private static String parseGeminiResponse(String json) {
        int idx = json.indexOf("\"text\":");
        if (idx == -1) return "(no response — check your API key)";
        int start = json.indexOf("\"", idx + 7) + 1, end = start;
        while (end < json.length()) {
            char c = json.charAt(end);
            if (c == '\\') { end += 2; continue; }
            if (c == '"') break;
            end++;
        }
        return json.substring(start, end).replace("\\n","\n").replace("\\\"","\"").replace("\\\\","\\");
    }

    private int cmdGemini(CommandContext<CommandSourceStack> ctx) {
        String prompt = StringArgumentType.getString(ctx, "prompt");
        CommandSourceStack src = ctx.getSource();
        String key = loadKey();
        if (key == null || key.isEmpty()) {
            src.sendFailure(Component.literal("[Gemini] No API key. An OP must run: /gemini_api_key <key>"));
            return 0;
        }
        src.sendSystemMessage(Component.literal("§d[Gemini] §7Thinking..."));
        final String finalKey = key;
        CompletableFuture.supplyAsync(() -> {
            try {
                String body = "{\"contents\":[{\"parts\":[{\"text\":\"" + jsonEscape(prompt) + "\"}]}]}";
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(API_URL + finalKey))
                        .header("Content-Type", "application/json")
                        .POST(BodyPublishers.ofString(body)).build();
                return HTTP.send(req, BodyHandlers.ofString()).body();
            } catch (Exception e) { return "{\"error\":\"" + jsonEscape(e.getMessage()) + "\"}"; }
        }).thenAccept(body -> src.getServer().getPlayerList().broadcastSystemMessage(
                Component.literal("§d[Gemini] §f" + parseGeminiResponse(body)), false));
        return 1;
    }

private int cmdSetKey(CommandContext<CommandSourceStack> ctx) {
    CommandSourceStack src = ctx.getSource();
    try { saveKey(StringArgumentType.getString(ctx, "key")); src.sendSystemMessage(Component.literal("§a[Gemini] Key saved.")); }
    catch (IOException e) { src.sendFailure(Component.literal("[Gemini] Error: " + e.getMessage())); }
    return 1;
}

private int cmdDeleteKey(CommandContext<CommandSourceStack> ctx) {
    CommandSourceStack src = ctx.getSource();
    try { deleteKey(); src.sendSystemMessage(Component.literal("§a[Gemini] Key deleted.")); }
    catch (IOException e) { src.sendFailure(Component.literal("[Gemini] Error: " + e.getMessage())); }
    return 1;
}

    @Override
    public void onInitializeServer() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(Commands.literal("gemini")
                    .then(Commands.argument("prompt", StringArgumentType.greedyString())
                            .executes(this::cmdGemini)));
            dispatcher.register(Commands.literal("gemini_api_key")
                    .then(Commands.literal("delete").executes(this::cmdDeleteKey))
                    .then(Commands.argument("key", StringArgumentType.greedyString()).executes(this::cmdSetKey)));
        });
    }
}
