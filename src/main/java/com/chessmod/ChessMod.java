package com.chessmod;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public class ChessMod implements ModInitializer {
    static final List<Game> GAMES = new ArrayList<>();
    private static final Map<UUID, int[]> STYLES = new HashMap<>();
    private record Challenge(UUID from, long expires) {}
    private static final Map<UUID, Challenge> CHALLENGES = new HashMap<>();

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(LockPayload.TYPE, LockPayload.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (Game g : new ArrayList<>(GAMES)) g.tick();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((listener, server) -> {
            UUID id = listener.player.getUUID();
            Game g = gameOf(id);
            if (g != null) g.forfeit(id);
            CHALLENGES.remove(id);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Game g : new ArrayList<>(GAMES)) g.close();
            CHALLENGES.clear();
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
                literal("chess")
                        .then(literal("ai")
                                .then(literal("easy").executes(c -> startAi(c, 0)))
                                .then(literal("medium").executes(c -> startAi(c, 1)))
                                .then(literal("hard").executes(c -> startAi(c, 2))))
                        .then(literal("challenge").then(argument("player", StringArgumentType.word())
                                .executes(ChessMod::challenge)))
                        .then(literal("accept").executes(ChessMod::accept))
                        .then(literal("decline").executes(ChessMod::decline))
                        .then(literal("click").executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            Game g = gameOf(p.getUUID());
                            if (g != null) g.click(p);
                            return 1;
                        }))
                        .then(literal("resign").executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            Game g = gameOf(p.getUUID());
                            if (g != null) g.forfeit(p.getUUID());
                            return 1;
                        }))
                        .then(literal("view").executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            Game g = gameOf(p.getUUID());
                            if (g != null) g.toggleView(p);
                            return 1;
                        }))
                        .then(literal("hint").executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            Game g = gameOf(p.getUUID());
                            if (g != null) g.hint(p);
                            return 1;
                        }))
                        .then(literal("emote").then(argument("which", IntegerArgumentType.integer(0, EMOTES.length - 1)).executes(c -> {
                            UUID id = c.getSource().getPlayerOrException().getUUID();
                            Game g = gameOf(id);
                            if (g != null) g.say(id, EMOTES[IntegerArgumentType.getInteger(c, "which")]);
                            return 1;
                        })))
                        .then(literal("style").then(argument("values", StringArgumentType.greedyString()).executes(ChessMod::style)))
                        .then(literal("rating").executes(c -> {
                            ServerPlayer p = c.getSource().getPlayerOrException();
                            say(p, Ratings.record(c.getSource().getServer(), p.getUUID()));
                            return 1;
                        }))));
    }

    static final String[] EMOTES = {"Good luck!", "Nice move!", "Oops...", "Hmm...", "GG!"};

    private static Game gameOf(UUID id) {
        for (Game g : GAMES) if (g.has(id)) return g;
        return null;
    }

    private static void say(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text));
    }

    static int[] style(UUID id) {
        return STYLES.computeIfAbsent(id, k -> Style.defaults());
    }

    private static int style(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        UUID id = c.getSource().getPlayerOrException().getUUID();
        int[] next = Style.read(StringArgumentType.getString(c, "values"));
        int[] old = style(id);
        STYLES.put(id, next);
        Game g = gameOf(id);
        // promotion (last slot) never needs a rebuild
        boolean changed = !Arrays.equals(old, 0, Style.PROMOTE, next, 0, Style.PROMOTE);
        if (g != null && g.hostIs(id) && !g.over && !g.animating() && changed) g.restyle(next);
        return 1;
    }

    private static void begin(ServerPlayer a, ServerPlayer b, int level) {
        Game g = new Game(a, b, level, style(a.getUUID()));
        if (!g.hasRoom()) {
            say(a, "Chess needs open flat ground: about 5 blocks in front of you and 3 wide.");
            if (b != null) say(b, "The challenger needs more open space. Ask them to challenge again.");
            return;
        }
        GAMES.add(g);
        g.start();
    }

    private static int startAi(CommandContext<CommandSourceStack> c, int level) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        if (gameOf(p.getUUID()) != null) say(p, "You are already in a game.");
        else begin(p, null, level);
        return 1;
    }

    private static int challenge(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer from = c.getSource().getPlayerOrException();
        ServerPlayer to = c.getSource().getServer().getPlayerList()
                .getPlayerByName(StringArgumentType.getString(c, "player"));
        if (to == null || to == from) say(from, "Pick another player who is online.");
        else if (gameOf(from.getUUID()) != null || gameOf(to.getUUID()) != null) say(from, "One of you is already playing.");
        else {
            CHALLENGES.put(to.getUUID(), new Challenge(from.getUUID(), System.currentTimeMillis() + 60_000));
            say(from, "Challenge sent.");
            say(to, from.getGameProfile().name() + " challenged you to chess! Open the chess menu (K) and press Accept, "
                    + "or type /chess accept. You have 60 seconds.");
        }
        return 1;
    }

    private static int accept(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Challenge ch = CHALLENGES.remove(p.getUUID());
        ServerPlayer from = ch == null ? null : c.getSource().getServer().getPlayerList().getPlayer(ch.from);
        if (from == null || System.currentTimeMillis() > ch.expires) say(p, "No active challenge.");
        else if (gameOf(p.getUUID()) != null || gameOf(from.getUUID()) != null) say(p, "One of you is already playing.");
        else begin(from, p, 0);
        return 1;
    }

    private static int decline(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Challenge ch = CHALLENGES.remove(p.getUUID());
        if (ch != null) {
            ServerPlayer from = c.getSource().getServer().getPlayerList().getPlayer(ch.from);
            if (from != null) say(from, p.getGameProfile().name() + " declined your challenge.");
        }
        return 1;
    }
}
