package com.chessmod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class ChessClient implements ClientModInitializer {
    static boolean locked = false;
    static int[] style = Style.defaults();
    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("chessmod-style3.txt");

    @Override
    public void onInitializeClient() {
        load();
        PayloadTypeRegistry.playS2C().register(LockPayload.TYPE, LockPayload.CODEC);
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("chessmod", "chess"));
        // Rebind under Options > Controls > Key Binds > Chess
        KeyMapping open = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.chessmod.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, category));
        KeyMapping view = KeyBindingHelper.registerKeyBinding(
                new KeyMapping("key.chessmod.view", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, category));

        ClientPlayNetworking.registerGlobalReceiver(LockPayload.TYPE, (payload, context) -> locked = payload.locked());
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> locked = false);

        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            while (open.consumeClick()) client.setScreen(new ChessScreen());
            while (view.consumeClick()) if (locked) send("chess view");
            if (locked) hold(client);
        });
    }

    /** First person only, no walking, clicks go to the chess board. */
    private static void hold(Minecraft client) {
        Options o = client.options;
        o.setCameraType(CameraType.FIRST_PERSON);
        boolean clicked = false;
        while (o.keyAttack.consumeClick()) clicked = true;
        while (o.keyUse.consumeClick()) clicked = true;
        for (KeyMapping k : new KeyMapping[]{o.keyTogglePerspective, o.keyInventory, o.keyDrop, o.keySwapOffhand, o.keyPickItem}) {
            while (k.consumeClick()) { /* swallow */ }
        }
        for (KeyMapping k : new KeyMapping[]{o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keyShift,
                o.keySprint, o.keyAttack, o.keyUse}) {
            k.setDown(false);
        }
        if (clicked && client.screen == null) send("chess click");
    }

    static void send(String command) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.player.connection.sendCommand(command);
    }

    /** True when the world or server we are on actually has the mod. */
    static boolean serverHasMod() {
        Minecraft client = Minecraft.getInstance();
        return client.player != null && client.player.connection.getCommands().getRoot().getChild("chess") != null;
    }

    static void sendStyle() {
        send("chess style " + Style.write(style));
    }

    static void save() {
        try {
            Files.writeString(CONFIG, Style.write(style));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void load() {
        try {
            if (Files.exists(CONFIG)) style = Style.read(Files.readString(CONFIG));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
