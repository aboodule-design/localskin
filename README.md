# Local Skin Changer (Fabric, Minecraft 1.21.11, client-side)

Change your skin on an **offline account**, fully **offline**. No network code at all.

## Features
- Pick any local `.png` skin (64x64, or old 64x32 which is upgraded automatically)
- **Classic / Slim / Auto-detect** arm model
- Rotatable skin preview + **Change Skin** button on the **main menu** and the **pause menu**
- **Saved per world**: singleplayer worlds are remembered by folder name, servers by address
- Optional **all-worlds default** skin (also what the main menu shows)
- Per-world choices: *This world*, *Use default skin*, or *Vanilla skin*
- Drag a `.png` onto the game window while the skin screen is open to import it

Client-side only: you see your new skin, other players still see your normal one.

## Where things are stored
- `.minecraft/config/localskin/skins/` : your skin PNGs
- `.minecraft/config/localskin/profiles.json` : which skin each world uses

## How to use
1. Main menu or pause menu -> **Change Skin**
2. Press **Open skins folder**, drop PNGs in, press **Reload** (or just drag a PNG onto the window)
3. Use **< >** to pick a skin, **Model** to switch Classic/Slim. Changes save instantly.
4. In a world, the top button switches between "This world" and "All worlds (default)".

## Building
Needs JDK 21.

**Option A - GitHub Actions (tiny download):** push this folder to a GitHub repo. The workflow in
`.github/workflows/build.yml` builds it. Open the **Actions** tab -> latest run -> download the
`localskin-mod` artifact. The jar inside goes in `.minecraft/mods/` together with **Fabric API 0.141.3+1.21.11**.

**Option B - locally:** install JDK 21 and Gradle 9.2.1, then in this folder run `gradle build`.
The jar is `build/libs/localskin-1.0.0.jar`. (First build downloads a few hundred MB.)

## Notes for fixing compile errors
This source was written against the Yarn 1.21.11 javadocs but could not be compiled where it was written.
If `gradle build` prints errors, the most likely spots are small name differences in:
- `LocalSkinManager.onJoin` (`client.getServer()`, `getSavePath`)
- `SkinScreen` (`drawTextWithShadow`, `Screen.init/close`)
- `LocalSkinClient` (`Screens.getButtons`, `PlayerSkinWidget` constructor)
Send the first error lines and they are quick to fix.
