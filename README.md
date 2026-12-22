<h1 align="center">
  <img src="./logo.png" alt="DivaMix+" width="440">
</h1>

DivaMix+ is an unofficial Android port of the US Switch release of Hatsune Miku: Project DIVA Mega Mix. It brings the game, touch controls and a Windows 98 style launcher together in one app.

**1.01** · Android arm64 · `xyz.divamix.meow`

This repository contains source code and launcher assets. The game, update, DLC, keys, generated runtime data, driver packages and APK are separate.

## Requirements

- Android 10 or later with a 64-bit ARM operating system and a working Vulkan driver.
- Your own US base game and 1.0.6 update. DLC is optional.
- At least 16 GB free after copying the base game and update. Leave extra space for DLC, song packs and converted videos.

### Which graphics settings should I use?

Look for the GPU in your device specifications and pick the closest row. The resolution and frame rate are starting settings for 3D songs. The FPS column shows the target you select in the game.

| Tier | GPU | Resolution | FPS target | Suggested settings |
| --- | --- | --- | --- | --- |
| Minimum preset | [Mali-G31](https://www.arm.com/products/silicon-ip-multimedia/gpu/mali-g31) (untested) | 0.3× (384 × 216) | 30 | Use 512 px shadows. Turn off depth of field and Future Tone effects. |
| Medium | Mali-G57 MC2 | 0.75× (960 × 540) | 30 | Leave Memory saver on Auto. Try 1× for a sharper image. |
| Recommended | Adreno 750 | 1× (1280 × 720) | 60 | Try 1.5× upscaling once a full song runs smoothly. |

The minimum preset is a suggestion for trying the game on an entry-level GPU. We haven't confirmed that DivaMix+ runs on the Mali-G31.

Choose a resolution in **Settings → Display** and set your FPS target under **Graphics, effects & speed → Speed**. If you're unsure where to start, try 0.5× (640 × 360) at 30 FPS. Play a full 3D song and raise the resolution one step at a time.

**1.5× (1920 × 1080)** and **2× (2560 × 1440)** upscale the final image. The 3D stage renders at up to 720p.

## Getting started

1. Open **Settings → ROM** and select the base and update. DLC is optional.
2. Press **Start** and choose your own `prod.keys` when prompted. Keep the app open during installation. Keep your keys private. DivaMix+ reads them for setup and does not copy them into the installed pack.
3. The app builds the game data, modules and manifest locally and prepares the shader cache. The game starts automatically when setup succeeds.
4. To add optional content after base installation, use **Settings → ROM → Add files** and review **Install selected DLC**. Start skips pending packs. Deselecting a pack disables it at the next launch and retains the installed copy for later use.

Once the game starts from the installed pack, it can reuse the local files. Keep a backup of your originals for reinstalls. **Settings → Logs** shows recent diagnostics. Review the report before sharing it.

## Controls and settings

Open **Settings → Touch Layout** or **Pause Menu → Gamepad → Edit layout** to move controls and adjust width, height and opacity independently. Use the selector for overlapping controls. **Test layout** previews both analog sticks and simultaneous touches. **Save** applies the changes. The default gamepad opacity is 50%. Each control's opacity is multiplied by that setting, so a control at 100% appears at 50% in the game. The editor footer shows the effective value.

Virtual gamepad is the default. For direct touch, choose **Settings → Game & Mods → Game → Input at launch** and enable **Customization → Game/Control Config → Arcade Mode → Tap Play** in the game. The small arrow brings back the menu buttons during a song.

- **Settings → Share & Import** saves or loads a `.mikusettings` profile. **Touch Layout** handles `.mikucontrols` layouts.
- **Display** includes single-screen, split controls and second-display layouts. On foldables, choose split controls to put the game and controls on separate halves of the inner screen.
- **Game & Mods** has separate Future Tone lighting and menu options. The menus use a separate save profile.
- **Settings → Credits** lists the people who helped test and develop DivaMix+.

### Transfer game progress

1. Return to the launcher and open **Settings → Share & Import**.
2. Choose a **Game save** by profile and date. The most recently saved profile appears first. Select **Export save** and keep the ZIP outside the app folder.
3. On the other device, select **Import save** and choose the ZIP. Check the profile name before confirming. The import takes effect immediately.

Each ZIP contains one profile. Base game, Future Tone UI and custom song profiles stay separate. Use the same song packs and UI mode on the other device. You can import the ZIP before starting the game there. This picker accepts backups made by DivaMix+.

If you replace an existing save, **Export previous save** lets you recover it. Export that copy before importing another ZIP for the same profile. To roll back, import the previous copy.

### Controller Settings

Open **Settings → Controller Settings** with your controller connected. Select a Switch action, then press the physical button you want to use. For example, select **ZL** and press **L1**. The editor moves L1 from its previous action. Hold a binding to clear it. **Restore default** brings back the 1.0 layout. Choose **Save** before launching the game. If several controllers are connected, tap the device name to switch between them.

### PV Freecam

Start a song in PV viewing mode. Open **Pause Menu → Gamepad**, scroll down to **PV Freecam**, turn it on and select **Resume**. Camera controls respond during playback. Characters continue following their choreography and can leave the frame. Switch Freecam off to return to the scripted shots.

| Control | Action |
| --- | --- |
| Left stick or D-pad | Move |
| Right stick | Look around |
| X / B | Move up / down |
| L / R | Widen / narrow the view |
| ZL + L / R | Roll |
| Hold ZR | Move faster |
| Y | Reset to the starting shot |

## Graphics options

The default resolution is 1× (1280 × 720). Choose 30 or 60 FPS. The game clock stays at 60 Hz. Moderate or higher Android thermal status triggers a temporary 30 FPS limit. The 720p cooling preset uses 30 FPS, FXAA, 512 px shadows and no depth of field.

**Memory saver** reduces the number of shaders compiled at once and allocates graphics memory as needed. Leave it on **Auto** to let DivaMix+ choose based on your device and available memory.

**Speed → Vulkan driver** defaults to Auto. It checks your GPU and Android version. Auto can select Turnip T31v2 on Adreno 6xx or Turnip 26 R8 on Adreno 7xx and 8xx. Other GPUs use the system driver by default.

### RAM limit

Open **Settings → Game & Mods → Speed → RAM limit (soft)**. Choose a soft target from **2 GB** to **12 GB**, or leave it on **Unlimited** for normal use. To try reducing memory pressure on a 6 GB phone, select **3 GB**, save and restart. A target enables memory saver, allocates smaller graphics blocks and periodically returns idle memory when the app approaches the target. Game data in use and graphics driver allocations can exceed it. The setting does not close the game at the threshold.

## Mods and custom songs

Import one unpacked replacement mod folder at a time under **Mods**. Supported roots include `rom`, `romfs/rom`, `rom_steam/rom` and `rom_steam_en/rom`. The importer reads a basic top-level `enabled` flag and quoted `include` list in `config.toml`. Use the arrows to change priority. Choose data mods with files compatible with the Switch game.

For a song pack, import the folder containing `config.toml` and `rom/mod_pv_db.txt`. Confirm conversion, enable the pack, save and start the game. Choose a difficulty supplied by the mod.

Enable one 3D stage pack at a time. The X Song Pack uses its original song numbers 800 through 831. Its first launch prepares three videos and merges the stage and motion data into a temporary overlay. The original files stay unchanged.

Supported videos convert to H.264 MP4 on first use. Choose **Run in background** and allow notifications to track progress, or **Cancel** to stop. Finished videos stay in app storage with the pack. Reimporting a pack or changing a source video can require another conversion.

SongLibrary builds temporary merged tables from the player's files. It assigns slots 833–998, skips occupied IDs and limits a configuration to 150 additional songs and 24 custom thumbnail sets. The first enabled folder wins duplicate IDs. Separate progress starts from a copy of the ordinary save and is keyed by the active song ID to slot mapping. Changing the song list may switch profiles. Return to the same mapping to resume its scores. Disabling song mods restores the ordinary profile. Scores do not sync across profiles.

## Building from source

### Standalone launcher

This builds the launcher for UI development. Playing the game requires the integrated runtime.

On Windows x64, run `powershell -NoProfile -ExecutionPolicy RemoteSigned -File .\tools\Build-Launcher.ps1` from this source directory and respond to the Android SDK license prompts. The script downloads Eclipse Temurin JDK 17, Gradle 8.9, and Google's Android SDK into the ignored `.toolchain` directory. It verifies the tool archives and builds the debug APK.

Open this directory in Android Studio, or use JDK 17, Android SDK Platform 35, and Gradle 8.9 with `gradle :app:assembleDebug`. The output path is `app/build/outputs/apk/debug/app-debug.apk`. Source sets contain only launcher code. Game data belongs on the player's device.

### Integrated Android app

The integrated build uses nx2android v0.5.0 with NDK r27c and .NET 10. Extract the upstream Windows x64 release so its executable is at `.toolchain/nx2android-v0.5.0/nx2android/nx2android.exe`. Run `tools/Setup-NxTrial.ps1` in PowerShell, then `tools/Build-NxTrial.ps1`. The latter reads the sibling `roms` directory and prepares the private data pack under `roms/nx2android-1.0.6`. The packager builds `DivaMixPlus-1.01.apk` in the workspace root. Keep the toolchain, keysets, private build outputs, data pack and logs out of the public repository.

The integrated build also uses local copies of `tetooo.mp4` and `mywishforfuture.mp4` beside the source directory. The optional driver files are listed in `trial/drivers.json`. The app uses the display and input classes in `app/src/main/java/org/nx2a` adapted from nx2android v0.5.0. See the [nxnative license](licenses/nxnative.txt).

## Source credits

The PC-side executable inspector is original code. Its format references are kinnay's NSO0 and NPDM documentation and Yann Collet's LZ4 block specification. [NSO0 layout](https://github.com/kinnay/Nintendo-File-Formats/blob/master/src/libs/switch/nso0.md) · [NPDM layout](https://nintendo-formats.com/libs/switch/npdm.html) · [LZ4 block format](https://github.com/lz4/lz4/blob/dev/doc/lz4_Block_format.md)

The relocation inspector follows the documented Switch runtime loader module layout. [Rtld format notes](https://switchbrew.org/wiki/Rtld)

| Project or component | Credit and use |
| --- | --- |
| Mega Mix launcher, NSP directory reader, touch editor, and ExeFS inspection script | Written for DivaMix+. See the upstream projects below for the native runtime and other contributions. |
| Persona 5 Royal for Android | Brandon (Brandon04Gonzalez) documented the game-specific ARM64 native execution approach that informed this project's design. Its MIT license credits Brandon and BelmanteGu. [Project](https://github.com/Brandon04Gonzalez/p5r-android) · [License](https://github.com/Brandon04Gonzalez/p5r-android/blob/main/LICENSE) · [Third-party notices](https://github.com/Brandon04Gonzalez/p5r-android/blob/main/THIRD_PARTY_NOTICES.md) |
| Persona 4 Golden for Android | nxdevxz and upstream contributors. Reference for validating executable revisions by build ID and preparing selected base/update files on-device. Its native runtime is not integrated in this build. [Project](https://github.com/nxdevxz/p4g-android) · [License](https://github.com/nxdevxz/p4g-android/blob/main/LICENSE) · [Third-party notices](https://github.com/nxdevxz/p4g-android/blob/main/THIRD_PARTY_NOTICES.md) |
| nx2android | shirai91 and contributors, building on seedds' nxnative. The integrated app uses the Windows x64 v0.5.0 porter and its Android-targeting NSO rewriter. The upstream download and all game-derived outputs are kept outside the project source. [Exact release](https://github.com/shirai91/nx2android/releases/tag/v0.5.0) · [Upstream license](https://github.com/shirai91/nx2android/blob/v0.5.0/nxnative/LICENSE) |
| MikuMikuSwitchPlugin | lsmsmx and contributors, based on exlaunch. [Supplied source at 83e344a](https://github.com/lsmsmx/MikuMikuSwitchPlugin/tree/83e344a4649703be7124151b0f9679ac53ac2dde/source/program). Adapted selected US 1.0.6 settings, offsets and file lookup behavior from `FTRestoration.cpp`, `overlays/ResScalerUI.cpp`, `overlays/PostProcessUI.cpp`, `patches.hpp` and `ModLoader.cpp` in `trial/plugin.inc`, `tools/diva_plugin.py`, PluginSettings, ModPacks and the Android settings UI. The Future Tone menu option was informed by forceFtUI in patches.hpp, Config.cpp and MemoryHooks.cpp. It uses two guarded mode checks and retains the Switch database. Shadow target selection follows FTRestoration.cpp. [Supplied GPL v2 license](licenses/MikuMikuSwitchPlugin.txt) also included in the APK. |
| Android song support | Adapted the supplied [MikuMikuSwitchPlugin source at 83e344a](https://github.com/lsmsmx/MikuMikuSwitchPlugin/tree/83e344a4649703be7124151b0f9679ac53ac2dde/source/program) by lsmsmx and contributors. DatabaseLoader.cpp and PvLoader.cpp informed SongLibrary. SpriteLoader.cpp and ThumbnailLoader.cpp informed SongSprites and the boot calls in trial/plugin.inc. UsmSupport.cpp informed SongVideo's USM packet reader. SongAvc uses Android MediaCodec. PluginSettings uses isolated native save profiles in place of the plugin's SaveDataSystem.cpp file format. Birdbrain is a local test fixture and is excluded from the APK. |
| nx2Arm | [zFitness/nx2Arm](https://github.com/zFitness/nx2Arm) reviewed for comparison. No code integrated. |
| Native host adaptations | The packaging script applies local changes to nx2android v0.5.0's [Android host](https://github.com/shirai91/nx2android/tree/v0.5.0/nxnative/dm/android). `tools/diva_controls.py` and `trial/controls.inc` adapt input, overlay geometry and menu rendering. `tools/diva_render.py` and `tools/mali_present.py` adapt Vulkan rendering and presentation. `tools/Package-NxTrial.py` also applies the query reset and movie playback fixes. The upstream nxnative license is included in the APK. |
| PV Freecam | Adapted the PV state checks and camera controls from [lsmsmx and contributors](https://github.com/lsmsmx/MikuMikuSwitchPlugin/blob/83e344a4649703be7124151b0f9679ac53ac2dde/source/program/freecam.cpp). |
| X Song Pack | Compatibility testing used a local copy of version 1.21 by CoolChar, Skyth, samyuu, korenkonder, Keikei14, jaykthx, empa_nadas and contributing charters. Players supply their own copy. |
| Touch menu controls | The game and scene IDs come from the supplied MikuMikuSwitchPlugin `DebugMode.hpp`, `overlays/StateSwitcher.cpp`, `freecam.cpp` and `overlays/PluginHelpUi.cpp`. DivaMix+ draws and dispatches the menu buttons through nx2android. The plugin's debug mouse code was reviewed. |
| High Frame Rate | [MM+ High Frame Rate 1.4.7](https://divamodarchive.com/post/809) by M&M, KingKrouch, Skyth, SonicFreak94 and Zolika1351 was a design reference. The Android implementation uses nx2android pacing. No Windows DLL or mod source is bundled. |
| Vulkan driver packs | User-provided ZIP metadata credits KIMCHI for Turnip 25.3 R4 and 26 R4–R8, Mr_Purple_666 for T31v2 and Hugo for the Qualcomm 840 package. Original ZIP metadata stays with each binary. [MaliSX2](https://github.com/bmdhacks/malisx2) is an optional external driver. No MaliSX2 code is bundled. |
| Adreno driver integration | [bylaws/libadrenotools 8fae8ce](https://github.com/bylaws/libadrenotools/tree/8fae8ce) and [liblinkernsbypass aa39758](https://github.com/bylaws/liblinkernsbypass/tree/aa39758) via nx2android 0.5.0. Both BSD-2-Clause notices are in the APK. `tools/diva_render.py` connects the host to the selected private driver folder. `DriverPack.java` implements local ZIP import. |
| Shader cache and private APK | DivaMix+ code builds a version 1 DMSV shader bundle on the phone from the porter's version 2 bundle and passes it to the native renderer. The cache uses the Zstandard decoder included with nx2android v0.5.0, with its license in the APK. The packaging script uses the upstream `apksign.py` and preserves the host's UI assets and font notices. [DMSV specification and reader](https://github.com/shirai91/nx2android/blob/v0.5.0/nxnative/dm/android/tools/dmsv.py) · [Bundled Zstandard license](https://github.com/shirai91/nx2android/blob/v0.5.0/nxnative/dm/third_party/zstd/LICENSE) |
| hactool | SciresM and contributors. The PC extractor is original Java code using the JDK crypto provider. hactool served as a format reference for NCA section fields, counters, and PartitionFS layout. [NCA layout](https://github.com/SciresM/hactool/blob/master/nca.h) · [PartitionFS layout](https://github.com/SciresM/hactool/blob/master/pfs0.h) |
| Android SDK and Android Gradle Plugin | Platform APIs and build tooling provided by Google and the Android Open Source Project. |
| Launcher design and artwork | Supplied DivaMix+ concept, background, APK icon, and button artwork. The home screen carries the supplied credit “ported by 4wu4”. |
| Settings and dialog icons | Selected PNGs from the supplied `win98-icons.zip` archive, including `world_star-0.png` for Credits and `directory_open_file_mydocs-1.png` for Share & Import. |
| MSW98UI Regular and Bold | Supplied font files. Regular font metadata credits Microsoft for the original, LR-Soft (2019) for conversion, and MARTYR X LTD (2022) for fixes and improvements. |

Hatsune Miku: Project DIVA Mega Mix and its assets belong to their respective rights holders. This is an unofficial fan project.

## A note from 4wu4

I used OpenAI Codex to help me work on the port, especially support for Snapdragon phones, foldables and the AYN Thor. I can't afford all those devices myself, so I rely on playtesters to tell me what works on theirs. Thank you to everyone who sent logs, screenshots and feedback.
