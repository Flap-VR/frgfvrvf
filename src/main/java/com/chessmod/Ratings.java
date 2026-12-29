package com.chessmod;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Elo ratings saved inside the world folder. Everyone starts at 400. */
public final class Ratings {
    private static Path file(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("chessmod-ratings.properties");
    }

    private static Properties load(MinecraftServer server) {
        Properties p = new Properties();
        if (Files.exists(file(server))) {
            try (InputStream in = Files.newInputStream(file(server))) {
                p.load(in);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        return p;
    }

    public static int get(MinecraftServer server, UUID id) {
        return Integer.parseInt(load(server).getProperty(id.toString(), "400,0").split(",")[0]);
    }

    public static String record(MinecraftServer server, UUID id) {
        String[] v = load(server).getProperty(id.toString(), "400,0").split(",");
        return "Elo " + v[0] + " | games " + v[1] + " | " + (v.length > 4
                ? v[2] + " wins, " + v[3] + " losses, " + v[4] + " draws" : "no results yet");
    }

    /** score: 1 win, 0.5 draw, 0 loss. Returns the rating change. */
    public static int update(MinecraftServer server, UUID id, int opponent, double score) {
        Properties p = load(server);
        String[] v = p.getProperty(id.toString(), "400,0").split(",");
        int rating = Integer.parseInt(v[0]), games = Integer.parseInt(v[1]);
        double expected = 1 / (1 + Math.pow(10, (opponent - rating) / 400.0));
        int next = Math.max(100, (int) Math.round(rating + (games < 20 ? 64 : 32) * (score - expected)));
        int wins = v.length > 2 ? Integer.parseInt(v[2]) : 0;
        int losses = v.length > 3 ? Integer.parseInt(v[3]) : 0;
        int draws = v.length > 4 ? Integer.parseInt(v[4]) : 0;
        if (score == 1) wins++;
        else if (score == 0) losses++;
        else draws++;
        p.setProperty(id.toString(), next + "," + (games + 1) + "," + wins + "," + losses + "," + draws);
        try (OutputStream out = Files.newOutputStream(file(server))) {
            p.store(out, "chess elo");
        } catch (IOException e) {
            e.printStackTrace();
        }
        return next - rating;
    }
}
