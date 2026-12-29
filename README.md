# Floating Chess 3.1

| Download from Actions | Where it goes |
|---|---|
| paper-plugin-1.21.11 | your Paper 1.21.11 server's `plugins` folder |
| mod-1.21.11 | your `mods` folder, if you join with Minecraft 1.21.11 |
| mod-26.2 | your `mods` folder, if you play 26.2 (single player, or joining through ViaVersion) |

The mods need Fabric Loader and the Fabric API for the same game version. Use only one chess mod jar.
The 1.21.11 mod works only with the server plugin. The 26.2 mod also runs single player.
Without a mod, players can still use `/chess ai easy`, left-click to move and `/chess view`.

## Update your GitHub repository
Upload `src`, `paper`, `client-1.21.11`, `gradle.properties` and `README.md`, then replace the text of
`.github/workflows/build.yml` with the new one. If a run is red, send Claude the lines starting with `error:`.

## Playing
- Stand on flat open ground, face where you want the board. K opens the menu, V toggles the top view.
- Click a piece, then a marked square. Click your selected piece again to reach a movable one behind it.
- Commands: /chess ai easy|medium|hard, challenge NAME, accept, decline, view, hint, resign, rating.
- Paper ratings are saved in plugins/FloatingChess/ratings.yml. Bot ratings are approximate.
