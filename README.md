# WoW Forever for Galaxy Z Fold

Play **World of Warcraft: Forever** on a Samsung Galaxy Z Fold as a normal Android app. Tap the icon on the cover screen, unfold, and play on the big screen with the interface you know from a PC: your own action bars, bags and keybinds, worked by touch.

![WoW Forever on a Galaxy Z Fold 7: the standard interface, two on-screen sticks, and the Keyboard and Map buttons](screenshots/gameplay.jpg)

This fork is built for the Fold's two screens and thin body:
- you play on WoW's standard interface by touch, with two sticks for moving and looking;
- the game is shaped for the screen you play on;
- it restarts to fit when you fold or unfold;
- it can sit above the fold in tabletop mode;
- it backs off before the phone overheats.

The game itself is Blizzard's own **Windows ARM64** client, running natively on the phone's CPU. Wine translates the Windows calls, and DXVK plus a patched Turnip Vulkan driver render it on the Adreno GPU. Nothing is emulated as x86.

> **This fork is only for Galaxy Z Fold phones.** It's maintained separately from [jaredgei/wow-forever-android](https://github.com/jaredgei/wow-forever-android), which supports handhelds such as the AYN Thor and Retroid Pocket 6, and it won't be merged back. On a handheld, use the original.

> Unofficial community project. Not affiliated with or endorsed by Blizzard Entertainment. You need your own Battle.net account with WoW Forever access. This repo and its releases contain **no** Blizzard game files. See [`SECURITY_AUDIT.md`](SECURITY_AUDIT.md) for the audit of this codebase.

---

## What this fork does on a Fold

**The two screens**
- **Fit:** the game is shaped for the unfolded screen by default, even when you start it from the cover screen, so you can launch folded and unfold to play. You can also shape it for the cover screen, tabletop, or a 16:9 monitor.
- **Restart to fit:** the game can't change shape while it runs. After you fold or unfold, one tap restarts it shaped for the screen you're on, and you log straight back in.
- **Tabletop mode:** half-fold the phone like a small laptop and the game moves above the fold, leaving the bottom half to the on-screen controls.
- **Room for a PC layout on the inner screen:** WoW's UI is cramped on the near-square inner screen, so it gets a smaller scale there and a larger game window (Sharp UI), which keeps the bars, bags and chat of a layout made on a monitor from sitting on top of each other. A scale you pick yourself always wins.
- **Launcher:** it keeps a readable width on the wide inner screen.

**Heat, battery and smoothness**
- **Heat guard:** steps the frame rate down 60 → 45 → 30 as the phone heats up, before Samsung's throttling turns it into stutter, and back up as it cools.
- **In the background:** the game drops to 10 FPS while you're in another app (to read an authenticator code, say) and stays connected.
- **Game Booster and game modes:** One UI can recognise the app as a game, which unlocks the Game Booster panel. Tap **Enable Game Booster** on the launcher once, or update the app in-app. Android's battery game mode caps the game at 30 FPS.
- **Display and Wi-Fi:** low frame caps let the 120 Hz screen drop its refresh rate, and Wi-Fi is kept out of power-save while you play, for fewer lag spikes.
- **Battery saver and Sharp UI:** Battery saver is a one-tap low-power preset. Sharp UI, on by default, renders text and the UI at a higher resolution than the 3D world.

**Controls**
- **The standard interface, by touch:** WoW runs on its keyboard-and-mouse interface, so your action bars, micro menu and bags are the ones you know. A tap clicks where it lands, and a long press right-clicks there.
- **Two sticks and nothing else in the way:** the left stick moves, the right stick looks. Tap the right stick to jump and the left stick to toggle auto-run.
- **Keyboard and Map buttons:** always on screen, at the top.
- **Bluetooth controllers:** they survive reconnects and respond with less latency.
- **Blizzard's input rules:** the inherited "Sequence" binding mode, which fires several keys from one press, is hidden.

**Add-ons and upkeep**
- **Recommended add-ons:** one-tap installs and updates of Questie and RestedXP Guides, from their official releases with checksums verified.
- **Settings and storage:** back up and restore your WoW settings, use Blizzard's Reset UI, and see the game's storage use and clean it up.

**Security**
- **Updates:** the updater only installs this repository's releases, signed with your installed app's key.
- **Downloads:** runtime downloads are checked against pinned SHA-256 hashes.
- **Releases:** the release workflow's GitHub Actions are pinned to exact commits.

---

## Supported phones

| Phone | Status |
| :--- | :--- |
| **Galaxy Z Fold 7** (Snapdragon 8 Elite for Galaxy / Adreno 830) | The target device, and the one this fork is played and tested on. It uses the Adreno 8xx profile: Turnip v32 and a 720p pixel budget. |
| Galaxy Z Fold 8 | The original project checked that controls keep working when it's folded and unfolded mid-game. |
| Galaxy Z Fold 6 (Snapdragon 8 Gen 3 for Galaxy / Adreno 750) | Expected to work, with the Adreno 750 profile (900p). |
| Galaxy Z Fold 5 (Snapdragon 8 Gen 2 for Galaxy / Adreno 740) | Expected to work, with the Adreno 740 profile (1080p). Try 900p if it runs hot. |
| Other Snapdragon 8-series foldables (OnePlus Open, Honor Magic V5…) | May work. The Fold features use Android's standard fold reporting. Untested. |

**Not supported:**
- **Older Folds:** the Galaxy Z Fold 4 and earlier (Adreno 730 and below) are too slow.
- **Other GPUs:**
  - Foldables with an Exynos, Tensor (Pixel Fold) or MediaTek chip have no Turnip driver.
  - The Adreno 850 has no driver that renders WoW correctly yet.

**Requirements:**
- Android 10 or newer.
- About **60 GB** free internal storage for the game data, plus about 4 GB for the app and its Windows environment. Folds have no microSD slot, so the game lives on internal storage. The launcher's **Storage** panel shows how much is left.
- Wi-Fi. A computer is optional: it only speeds up the first install, by copying the game data over instead of streaming it.

---

## Installation

### 1. Install the app

Download `WoW-Forever.apk` from this repository's [latest release](https://github.com/Tarnn/wow-forever-android-fold/releases/latest) (or build it, below) and install it. The package name is `app.wowforever`.
- This fork's builds are signed with their own key, so they can't install over the original project's app. Uninstall that first. That also forgets its saved login.
- The in-app updater only offers this repository's releases. It only installs one with the same signing key as the app you have, and that matches the checksum GitHub publishes.

Releases built by this repository's release workflow have a build provenance attestation: a signed record that the workflow built that exact file, and from which commit. To check a download, run `gh attestation verify WoW-Forever.apk --repo Tarnn/wow-forever-android-fold` with the [GitHub CLI](https://cli.github.com). A release built without GitHub Actions has none; its release notes say so.

### 2. Install the game

1. Open **WoW Forever** and grant **All files access** when asked; the app needs it to read and write the game folder.
2. The launcher shows **Install World of Warcraft** and the install location, `/storage/emulated/0/WoW Forever/` by default. Tap **Change Install Location** to use another folder.
3. Tap **Download & Install**.

The app downloads the Windows ARM64 client and the game's archive indexes (about 250 MB) from Blizzard's CDN, checking every hash. The rest of the game data streams from Blizzard's CDN as you play and stays on the phone. Expect longer loading screens the first time you visit a zone. The data grows to about 50 GB once you've been everywhere.

#### Optional: copy the game from a computer instead

If you have WoW Forever installed through Battle.net on a Mac or PC, copying its data skips the streaming. Copy two things from the install root (on a Mac, `/Applications/World of Warcraft/`) into a `WoW Forever` folder at the root of the phone's storage, where the launcher finds it automatically. Any other folder works too: tap **Locate Existing Files** and pick it.

```
WoW Forever/
├── .build.info                   <- from the install root
└── Data/                         <- the whole Data folder
```

- `Data/` is the same on every platform, so a Mac, Windows or ARM install all work.
- `.build.info` is a hidden file. Copy it too, or the game fails with *"CAS system was unable to initialize"*.
- You don't need `Wow-ARM64.exe`: the app downloads the matching Windows ARM64 client from Blizzard's CDN when you press Play.

To get the files onto the phone, either:
- **USB file transfer:** connect the Fold in File Transfer mode and copy the files to `/storage/emulated/0/WoW Forever/`. Make sure your file manager shows hidden files, so `.build.info` comes along.
- **ADB:** with ADB installed and this repo checked out, run:

  ```bash
  WOW_SRC="/Applications/World of Warcraft" tools/sync_wow_to_device.sh
  ```

#### Upgrading from the WoW Forever beta

Blizzard replaced the beta (`wow_classic_beta`, in `_classic_beta_/`) with the full release (`wowf`, in `_forever_/`). Both use the same game data. When the launcher finds a beta install it shows **WoW Forever Has Launched**. Tap **Upgrade Now**, and the app:
- downloads the full-release ARM64 client (about 100 MB);
- adds a `wowf` entry to `.build.info`;
- carries over your settings.

`Data/` is reused, and `_classic_beta_/` can be deleted afterwards.

### 3. First launch

1. Set up your Battle.net login on the setup screen (see [Signing in](#signing-in)).
2. Open the app unfolded once: that's how it learns the inner screen's size for **Fit**.
3. Press **Play**. The first launch installs the Windows environment, which takes a few minutes and needs an internet connection.

After that the app boots straight into the game whenever you open it. To get back to the setup screen, press Back (or the back gesture) on the loading splash.

---

## Playing on a Fold

### Playing by touch

WoW runs on its standard keyboard-and-mouse interface, the same one as on a PC, and the screen is the mouse. Your action bars, bags, micro menu and key bindings are your own; the app doesn't change any of them.

| On the screen | What WoW gets |
| :--- | :--- |
| **Tap** | A left click where you tap: press an action button, target a mob, pick a menu item. |
| **Long press** (hold still for about a third of a second) | A right click there: loot, skin, talk to an NPC, attack. It lands while your finger is still down. |
| **Tap with two fingers** | A right click midway between the two fingers. |
| **Drag** | A left-button drag, which turns the camera around your character. |
| **Pinch** | The mouse wheel, which zooms the camera. |
| **Tap with three fingers** | Opens the Android keyboard. |

On top of the game there are only these controls:

- **Left stick:** moves your character. A quick tap on it toggles auto-run.
  - The tap presses `\`. Bind **Toggle Autorun** to `\` in WoW's key bindings for it to work (WoW's own default for it is Num Lock).
- **Right stick:** turns the camera. A quick tap on it jumps (it presses Space).
- **Keyboard** and **Map** buttons, at the top: the Android keyboard for chat, and WoW's world map (it presses M).

Everything else you touch goes to the game. The sticks are a gamepad as far as WoW is concerned, but the game stays on its standard interface: this fork doesn't use WoW's controller interface.

Skinning takes two right clicks, as on a PC: one to loot the corpse, one to skin it.

### Screens and Fit

The game's screen size is fixed once WoW starts. A game started on the 2520x1080 cover screen would keep that tall, narrow shape after unfolding and fill only a strip of the near-square 2184x1968 inner screen, and the other way round. **Fit**, on the setup screen, picks the shape:

| Fit | The game is shaped for |
| :--- | :--- |
| **Unfolded** (default) | the inner screen, even when you start it from the cover screen |
| **Folded** | the cover screen |
| **This screen** | whichever screen you start it on |
| **Tabletop** | the half above the fold, about 1968x1092 (close to 16:9) on a Fold 7 |
| **Monitor (16:9)** | an external display or Samsung DeX |

- Fit only changes the shape of the game's picture, never how many pixels the GPU renders. That comes from **Resolution**.
- The app learns each screen's size the first time it's open on that screen. Until then, Fit uses the screen you start on.
- If you start the game on a screen its Fit doesn't match, the app says so. Unfold the phone to fill the screen, or change Fit.

### Restart to fit

After you fold or unfold mid-game, the app offers **Restart to fit** if the game's shape no longer matches the screen. It's also in the in-game menu (press Back). It closes WoW and starts it again, shaped for the screen you're on:
- **Password login:** you're signed straight back in.
- **Browser login:** the sign-in page opens again.

The game can't simply resize while it runs: Wine's virtual desktop and the app's X server have a fixed screen size. That's why this is a restart.

To keep playing on the cover screen when you fold the phone, allow WoW Forever under **Settings → Display → Continue apps on cover screen**. Otherwise One UI asks you to swipe up first. The game keeps running in the background either way.

### Tabletop mode

Turn on **Tabletop** under **More options**, and set **Fit** to **Tabletop** for the best shape. While the phone is unfolded the game may then rotate. The inner screen has to be in portrait for the fold to run across it, so auto-rotate has to be on.

Half-fold the phone and stand it like a laptop:
- The game moves above the fold, and the bottom half goes black.
- The on-screen controls stay where they are.
- A touch below the fold only reaches the on-screen controls.

Lay the phone flat and the game fills the screen again.

### Controls

- **Touch:** see [Playing by touch](#playing-by-touch). The in-game menu's on-screen controls editor moves and resizes the sticks, and the bottom half of the screen is the natural place for them in tabletop mode.
- **Bluetooth controllers:** they're picked up again after a reconnect, and their input reaches the game with less buffering. The on-screen sticks hide while one is connected. The game stays on its standard interface, so what a controller's buttons do is up to WoW's key bindings.
- **In-game menu:** press Back (or the back gesture) to open the quick menu: the performance overlay, screen effects, **Restart to fit** and **Exit**. Its **Controller** tab has the keyboard, the on-screen controls editor and Touchscreen Mode.
- **Keyboard:** the **Keyboard** button at the top of the screen opens the Android keyboard. Symbols like `@` work, and so does pasting.
- **Binding modes:** the binding editor no longer offers the "Sequence" mode inherited from GameNative. It fired several keys from one press, which breaks Blizzard's one-press, one-action rule.

### Signing in

- **Password login (Battle.net auto-login):** enter your email and password under **Password login** on the setup screen. They're stored encrypted with the Android Keystore.
  - At launch the app writes `_forever_/login.txt`, which the WoW client reads to sign in by itself.
  - The file holds the password in plain text in shared storage. It's deleted as soon as WoW has read it, or after 10 minutes at most.
  - **Forget Login** clears everything.
- **Browser login:** for accounts that keep getting BLZ51914400 with the saved login. Turn **Browser login** on and press **Play**.
  - Battle.net's own sign-in page opens, where you can confirm the device.
  - The game then starts with a one-time session from Battle.net instead of your password, and no password file is written.
  - Details are in [tools/wow-session-bridge](tools/wow-session-bridge/ANDROID_TESTING.md).
- **Authenticator codes:** these are entered by hand. The game keeps running while you switch to your authenticator app.
- **PC identity:** each install shows Battle.net its own Windows PC identity, generated once and kept across updates. Reinstalling creates a new one, so Battle.net may treat it as a new device.

---

## The setup screen

- **Region:** Americas, Europe, Korea or Taiwan.
  - The game logs straight into that region.
  - It's also installed and updated to that region's build, which can differ right after a patch.
  - New installs guess from the phone's country.
- **Resolution:** the pixel budget: 720p, 900p or 1080p. It's reshaped for **Fit**.
  - A Fold 7 defaults to 720p, which runs much smoother on the Adreno 8xx driver.
  - A Fold 6 defaults to 900p, and a Fold 5 to 1080p.
- **UI scale:** on the near-square inner screen the launcher sets WoW's UI scale to 0.64, the smallest WoW's own slider goes. Together with Sharp UI's larger window, that gives the interface about the width it has on a 16:9 monitor, so the action bars, micro menu, bags and chat of a layout made on a PC don't overlap. On wider screens it leaves the scale to WoW. Once you pick your own scale in-game, the launcher leaves it alone.
- **More options:** these apply at the next launch.
  - **Heat guard** (on by default): see [Heat, battery and smoothness](#heat-battery-and-smoothness).
  - **Sharp UI** (on by default): sizes the game window from the next larger resolution (720p to 900p, 900p to 1080p), for sharper text and UI and more room for the interface. The 3D world still renders at your **Resolution**, and FSR upscales it. It costs a little more GPU time. On Adreno 8xx it never goes above 900p, since the bundled driver is known to crash at 1080p. With it off, the inner screen's window may be too small for WoW to take the launcher's UI scale, and a PC layout's bars and bags can overlap.
  - **Battery saver** (off by default): caps the game at 30 FPS and mixes 32 sound channels at 48 kHz. Turning it off puts back WoW's defaults, unless you've changed those settings in-game since.
  - **Tabletop:** see [Tabletop mode](#tabletop-mode).
- **Add-on:** install an add-on from a `.zip` you've downloaded. It goes into `_forever_/Interface/AddOns`, replacing any older copy. If the zip turns out to be bad, the copy you already have stays as it was.
- **Recommended add-ons:** one-tap install and update of [Questie](https://github.com/Questie/Questie) (quests and objectives on the map) and [RestedXP Guides](https://github.com/RestedXP/RXPGuides) (step-by-step leveling routes). Both officially support WoW Forever.
  - Each comes from its official GitHub release, and is installed only if it matches the SHA-256 GitHub publishes for it. The app doesn't include them.
  - Questie is large (about 90 MB to download) and rebuilds its quest database at login, so logins take longer.
  - RestedXP's free guides cover about levels 1–20. It sells further guides on its own site.
- **WoW settings:** looks after `_forever_/WTF`, where WoW keeps Config.wtf, keybindings, macros and add-on settings.
  - **Back up settings** saves it as a `.zip` wherever you pick, such as a cloud drive, so it outlives a reinstall. Your password is never in it.
  - **Restore settings** puts a backup back, after asking. Your current settings stay until the restore has finished.
  - **Reset UI** is [Blizzard's fix](https://us.support.blizzard.com/en/article/7549) for a broken UI or add-on errors. It renames `Cache`, `Interface` and `WTF` to `CacheOld`, `InterfaceOld` and `WTFOld`, and WoW starts without add-ons and with default settings. Rename a folder back to undo it.
- **Storage:** shows how big the game data has grown and how much space is left, and warns below 5 GB free.
  - It can clear `_forever_/Cache`, `Errors` and `Logs`, which WoW refills by itself.
  - It sets the screenshot quality (Default 3, High 8 or Max 10). Screenshots are saved in `_forever_/Screenshots`.
- **Enable Game Booster** (Samsung, sideloaded APK only): reinstalls the app through itself once, so One UI shows the Game Booster panel in-game. See [Heat, battery and smoothness](#heat-battery-and-smoothness).

---

## Heat, battery and smoothness

The Fold is thin, and WoW keeps its GPU busy. The app works with the phone's heat and power management rather than against it.

- **Heat guard** (on by default):
  - It watches Android's thermal status and its 10-second heat forecast.
  - It caps the game at 45 FPS as the phone warms up, and at 30 FPS when it's hot. A steady 30 is smoother than a throttled 60.
  - It lifts the cap step by step as the phone cools, with a short notice each time.
  - It never raises a lower cap you set yourself.
- **In the background:** while you're in another app or the screen is off, the game runs at 10 FPS and stays connected to the server.
- **Game Booster:** once One UI recognises the app as a game, the Game Booster panel works in-game.
  - One UI only takes that from the app that installed WoW Forever. A sideloaded APK was installed by Android's package installer, so the launcher shows **Enable Game Booster**.
  - That button reinstalls the same version through the app itself, after you confirm. Your game files, settings and saved login stay. The app closes when it's done; open it again.
  - An in-app update does the same, and the button disappears once it's no longer needed.
  - On chargers that support it, Game Booster's **Pause USB Power Delivery** powers the phone straight from the charger during long sessions, which keeps the battery cool.
  - Android's **battery game mode** caps the game at 30 FPS.
- **Refresh rate:** with a heat, battery or background cap, the 120 Hz screen is allowed to drop to a matching refresh rate.
- **Wi-Fi:** stays in low-latency mode while the game runs, for fewer lag spikes.

---

## Updating the game

The launcher checks Blizzard's patch service on startup, so you don't need a computer to keep the game up to date. When a patch is out:
1. Auto-launch stops at an update card showing the new build. There's also a *Launch Anyway (Outdated)* option.
2. **UPDATE TO {version}** downloads:
   - the new ARM64 client files and configs;
   - the new archive indexes;
   - an updated `.build.info`.

   The client files and configs are checked against Blizzard's hashes.
3. The game then boots. New game data streams in as you play.

Good to know:
- **The update is a tap, not automatic.** Until you tap it, the game is a build behind. *Launch Anyway* only helps for as long as the realms still accept the old build; after that you get *No realms available*.
- **If the check can't run** (no connection, or Blizzard changed its patch service), the launcher says so under **Client Build** and still lets you play. Tap **Refresh** to try again.
- **If an update fails partway**, tap **Update** again before you play. Files that already downloaded are kept, and only the rest are fetched.
- **Your settings survive a patch.** The launcher puts back the few it depends on at every launch: the standard interface, gamepad input for the sticks, the renderer, the region and the window size.
- **Add-ons may show as out of date** after a patch until their authors update them. **Recommended add-ons** updates the ones it installed.

### What a patch can break

Most patches only need the update above. Three things are outside what the app can fix by itself, and need a new release of this app:
- **The Windows layer is fixed inside the APK.** Wine (Proton), DXVK and the Turnip driver don't update with the game. If Blizzard ships a client they can't run, the game goes black or drops back to the launcher; look in `_forever_/Errors/`.
- **Sign-in relies on behaviour Blizzard doesn't document.** Password login uses the client's own `login.txt` auto-login, and browser login uses a reverse-engineered Battle.net handoff. If either stops working, the game's own login screen still does: type your details there with the **Keyboard** button.
- **Blizzard could stop shipping the Windows ARM64 client.** The app would then say there are no ARM64 client files in the build.

The app's own updater offers new releases of this fork on the setup screen.

---

## Troubleshooting

| Symptom | Fix |
| :--- | :--- |
| Tapping the left stick doesn't start auto-run | The tap presses `\`. Bind **Toggle Autorun** to `\` in WoW's key bindings. |
| A long press doesn't loot or skin | Keep your finger still until the click lands, about a third of a second. Moving it turns the press into a camera drag. |
| Action bars, bags or chat overlap on the inner screen | Keep **Sharp UI** on under **More options**, and let the launcher set the UI scale: reset WoW's own UI scale slider if you've moved it. |
| Black bars after folding or unfolding | Tap **Restart to fit**, or set **Fit** to the screen you play on. |
| The game doesn't continue on the cover screen | Allow WoW Forever under **Settings → Display → Continue apps on cover screen**. |
| Tabletop mode doesn't kick in | Turn on auto-rotate. Turn the unfolded phone so the fold runs across the screen, and half-fold it. |
| *CAS system was unable to initialize: no active install info entries* | `.build.info` or `_forever_/.flavor.info` is missing. |
| *No realms available* / no servers listed | The client is out of date. Tap **Update** on the setup screen, or restart the app with Wi-Fi on. |
| Broken UI or add-on errors after a patch | **WoW settings → Reset UI**, then restore your settings from a backup if you want them back. Reset UI also clears your key bindings on the phone, so bind **Toggle Autorun** to `\` again if the left stick's tap stops working. |
| The sticks do nothing | Close the game and press **Play** again: the launcher turns WoW's gamepad input back on at every launch. A Config.wtf restored from a PC has it off. |
| Keyboard doesn't appear | Force-stop Gboard (Settings → Apps → Gboard → Force stop) and open **Keyboard** again. |
| Returns to the launcher after "Launching Game…" | Look in `_forever_/Errors/` on the phone. |
| Running low on space | **Storage** shows what's using it and can clear WoW's caches and logs. |
| No Game Booster panel in-game | Tap **Enable Game Booster** on the launcher, or update the app in-app. |

---

## Building from source

Requirements: JDK 17 and the Android SDK, with build-tools and platform-tools.

```bash
tools/fetch_components.sh           # Wine/Proton, DXVK and Turnip archives (~130 MB, not in git)
./gradlew assembleModernRelease     # app/build/outputs/apk/modern/release/app-modern-release.apk
./gradlew assembleModernDebug       # unminified debug build, faster to iterate on
```

Release builds are signed with `app/keystores/keystore.properties` when it exists (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`); otherwise they fall back to the debug key. Builds signed with different keys can't update each other, so switching between them means uninstalling first.

`fetch_components.sh` downloads the four runtime archives and checks them against `tools/components.sha256`.
- Three come from the original project's `components-v1` release.
- The Adreno 8xx driver comes from [arusiasotto/wow-forever-a840](https://github.com/arusiasotto/wow-forever-a840).
- If you already have them, pass a folder instead: `tools/fetch_components.sh /path/to/components`.

### Publishing a release (maintainers)

There are two ways to build a release. Both publish one file, `WoW-Forever.apk`, signed with the same release key.
- **On GitHub:** the **Release** workflow (`.github/workflows/release.yml`) builds, signs and publishes. It needs GitHub Actions and the key stored as repository secrets.
- **Without GitHub Actions:** `tools/release_local.sh` runs the same build on a computer, and you publish the APK by hand. The key can stay on your own computer. See [Releasing without GitHub Actions](#releasing-without-github-actions).

Before installing, the in-app updater checks this repository's latest release, then verifies the downloaded APK's package name, SHA-256 and signing certificate. Keep the release key: it signs every future update.

**One-time setup, on your own computer.** The key and its passwords never go in the repo, an issue, a chat or a commit.

1. Install a JDK, which provides `keytool`, and create the release key:

   ```bash
   keytool -genkeypair -v -storetype JKS -keystore wowforever-release.jks -alias wowforever \
       -keyalg RSA -keysize 4096 -validity 10000
   ```

   - `-storetype JKS` matters: a modern JDK otherwise makes a PKCS12 store, which ignores a separate key password.
   - Use long, randomly generated, letters-and-digits-only passwords for the store and the key. The workflow writes them into a Java properties file, which changes characters such as `\`.
   - Fill in the name fields however you like. They're printed in the certificate but aren't secret.
   - `keytool` may warn that JKS is a proprietary format. That's expected.
2. Base64-encode the keystore for GitHub. Skip this step and the next if you release without GitHub Actions. On macOS, `base64 -i wowforever-release.jks | pbcopy` copies it to the clipboard; on Linux, run `base64 -w0 wowforever-release.jks`.
3. On GitHub, open the repo's **Settings → Secrets and variables → Actions** and add four repository secrets:

   | Secret | Value |
   | :--- | :--- |
   | `RELEASE_KEYSTORE_BASE64` | the base64 text from step 2 |
   | `RELEASE_STORE_PASSWORD` | the store password |
   | `RELEASE_KEY_ALIAS` | `wowforever` (the `-alias` above) |
   | `RELEASE_KEY_PASSWORD` | the key password |

4. Back up `wowforever-release.jks` and both passwords somewhere safe, such as a password manager. Losing them means no one can ever update their install again. Everyone would have to uninstall, which also forgets their saved login.
5. If the **Actions** tab asks, enable workflows for this repository.

**Each release, on GitHub:**

1. Set `versionCode` (one higher) and `versionName` in `app/build.gradle.kts`, and merge to `main`.
2. Open **Actions → Release → Run workflow** and fill in:
   - **branch:** `main`
   - **tag:** `v` plus the versionName, e.g. `v2.5.0`. The workflow checks they match.
   - **title:** optional.
   - **notes:** Markdown; the app shows them in its update dialog.
3. Leave **Pre-release** ticked until you've tested the APK on your Fold. The in-app updater and the README's latest-release link skip pre-releases.
   - Once testing passes, edit the existing release on GitHub: clear **Pre-release** and set it as the latest release.
   - From a checkout of this repo the equivalent is `gh release edit v2.5.0 --prerelease=false --latest`, with your tag.
   - Don't run the workflow again for the same tag: publishing fails because the release already exists. Editing it also keeps the exact APK you tested.
4. The workflow takes about 10 minutes:
   - it fetches and checks the runtime components;
   - it builds the browser-login helper from source;
   - it builds and signs the APK, then confirms it isn't debug-signed;
   - it deletes the key from the runner and attests the build's provenance;
   - it publishes `WoW-Forever.apk`.

**How the release workflow protects the signing key:**
- It only runs when started by hand. Run it from `main`, and give write access to the repository only to maintainers you trust: anyone with write access can reach the signing secrets through Actions.
- Its actions are pinned to commit SHAs, and it removes the signing files from the runner after the build.
- GitHub tries to redact configured secrets from logs, but that's best effort. Keep secret values out of workflow output.
- Keep the keystore outside the checkout. Git ignores new `*.jks` files and `app/keystores/` in ordinary staging, but that can be overridden.

#### Releasing without GitHub Actions

The build and the signing can happen on different machines, so the release key only ever needs to be on your own computer.

1. **Build.** From a clean checkout of `main`, with `versionCode` and `versionName` already bumped:

   ```bash
   tools/release_local.sh --unsigned
   ```

   - It runs the workflow's build steps: it fetches and checks the runtime components, builds the browser-login helper from source, and builds the APK.
   - The result is `build/release/WoW-Forever-unsigned.apk`. Android refuses to install an unsigned APK, so it's harmless until it's signed.
   - It needs JDK 17, the Android SDK, `python3`, `zstd` and `curl`. The helper's compiler downloads by itself on x86-64 Linux; the script says what to install elsewhere.
2. **Sign, on the computer that holds the key.** This needs only a JDK and `apksigner`, which is in the Android SDK's build-tools. Without Android Studio, download and unzip just the build-tools: [Windows](https://dl.google.com/android/repository/build-tools_r35_windows.zip), [macOS](https://dl.google.com/android/repository/build-tools_r35_macosx.zip) or [Linux](https://dl.google.com/android/repository/build-tools_r35_linux.zip). `apksigner.jar` is in the unzipped folder's `lib`.

   ```bash
   java -jar lib/apksigner.jar sign --ks wowforever-release.jks --ks-key-alias wowforever \
       --out WoW-Forever.apk WoW-Forever-unsigned.apk
   java -jar lib/apksigner.jar verify --print-certs WoW-Forever.apk
   ```

   - In Windows PowerShell or Command Prompt, write each command on one line, without the `\`.
   - `apksigner` asks for the store and key passwords. Don't put them on the command line.
   - `verify` prints the certificate that signed the APK. Its name fields should be the ones you gave `keytool`.
3. **Publish.** On GitHub, open **Releases → Draft a new release**.
   - **Tag:** `v` plus the versionName, e.g. `v2.5.0`, created on `main`.
   - **File:** attach `WoW-Forever.apk` and nothing else. The updater installs the first `.apk` it finds, so never attach the unsigned one.
   - **Notes:** Markdown; the app shows them in its update dialog.
   - Tick **Set as a pre-release** until you've tested the APK on your Fold, then edit the release: clear it and set the release as latest.

If the computer that holds the key also has the build tools, it can do both at once. Put the keystore at `app/keystores/release.jks`, and write `app/keystores/keystore.properties` with these four lines:

```properties
storeFile=keystores/release.jks
storePassword=<the store password>
keyAlias=wowforever
keyPassword=<the key password>
```

Then `tools/release_local.sh`, without `--unsigned`, builds `build/release/WoW-Forever.apk` already signed, and refuses a debug-signed result. Git ignores everything in `app/keystores/`.

A release built this way has no build-provenance attestation, which only the workflow can make. The updater's own checks don't depend on it.

---

## Credits and how it works

This project packages other people's work into a single-purpose app. None of it would exist without:

- **[jaredgei/wow-forever-android](https://github.com/jaredgei/wow-forever-android)**, the original WoW Forever launcher this fork is based on (v2.4.7), and everyone who tested it.
- **[GameNative](https://github.com/utkarshdalal/GameNative)** by Utkarsh Dalal and contributors (GPL-3.0).
  - The Android app, the Wine container management and the X server are all GameNative, based on v1.2.1.
  - Some of this fork's controller fixes are ported from later GameNative releases.
  - GameNative in turn builds on **[Pluvia](https://github.com/oxters168/Pluvia)**, **[Winlator](https://github.com/brunodev85/winlator)**, **[Winlator Cmod](https://github.com/coffincolors/winlator)** and the **[Bionic Vulkan wrapper](https://github.com/leegao/bionic-vulkan-wrapper)**.
- **Other WoW Forever forks:** the Samsung Game Booster fix (jaredgei/wow-forever-android#114) and the on-screen quick-tap fix from [majnhlee/wow-forever-android](https://github.com/majnhlee/wow-forever-android).
- **The WoW Forever RP6 community bundle**, which first got the beta running on a Retroid Pocket 6 in GameNative and supplied the custom runtime components:
  - **Proton 11 ARM64EC**, built from [The412Banner/proton-wine](https://github.com/The412Banner/proton-wine/tree/e5fa703ed7f7329e20d7ede481ab185cf8b1a8b2) with an ARM64 copied-syscall fix and an NLS fallback allocation patch.
  - **DXVK 2.4.1 (aarch64)**, built from [doitsujin/dxvk](https://github.com/doitsujin/dxvk/tree/0cf05780abd7250c2cd713b7749cf32180157cf5).
  - **Mesa Turnip (Adreno 740)**, built from Mesa [`fe067b17d9`](https://github.com/mirror/mesa/tree/fe067b17d9) with a patch limiting barycentric waits to the current block.
  - **Mesa Turnip (Adreno 8xx / Snapdragon 8 Elite)**, the driver the Fold 7 uses. Built by **[arusiasotto](https://github.com/arusiasotto/wow-forever-a840)** from **[whitebelyash/mesa-unified](https://github.com/whitebelyash/mesa-unified)** (`turnip/gen8` v32), with the barycentric scheduler fix and ICD exports.
- **[Wine](https://www.winehq.org/)**, **[Proton](https://github.com/ValveSoftware/Proton)**, **[DXVK](https://github.com/doitsujin/dxvk)**, **[Mesa](https://mesa3d.org/)**, **[FEX-Emu](https://github.com/FEX-Emu/FEX)**, **[box64](https://github.com/ptitSeb/box64)** and **[PulseAudio](https://www.freedesktop.org/wiki/Software/PulseAudio/)**.
- **Add-ons:** [Questie](https://github.com/Questie/Questie) and [RestedXP Guides](https://github.com/RestedXP/RXPGuides), which the app installs from their own releases.
- **Blizzard Entertainment** for World of Warcraft and its Windows ARM64 client. The app icon and splash art come from Blizzard's official [WoW Forever page](https://worldofwarcraft.blizzard.com/en-us/forever). Blizzard owns them and the World of Warcraft marks.

Full third-party license details are in [`THIRD_PARTY_NOTICES`](THIRD_PARTY_NOTICES).

### What this fork changes from the original launcher

Everything in [What this fork does on a Fold](#what-this-fork-does-on-a-fold). The biggest difference in play: the original runs WoW on its controller interface behind a full on-screen gamepad, and this fork runs it on the standard interface by touch, with two sticks.

It also has fixes to the launch flow:
- **First boot:** an app kill during first boot no longer blocks every later launch.
- **Failed launches:** a failed launch resets the launcher instead of hanging, and removes the password file.
- **Auto-login:** switching apps during first-time setup no longer breaks auto-login.
- **Downloads:** large client downloads no longer fail on slow connections.

It also includes the security fixes listed in [`SECURITY_AUDIT.md`](SECURITY_AUDIT.md).

### What the original launcher changed from GameNative

GameNative is a general game library with several stores, mod management, VR support and per-game container settings. The original launcher turned it into a launcher for one pre-configured container:

- **Standalone identity:** package `app.wowforever`, WoW name, icons and splash screen.
- **Direct launch:** the app opens to a WoW splash screen (`ui/screen/wow/WoWForeverScreen.kt`) and boots straight into the game once it's set up.
- **Pre-configured container:**
  - bionic, with Proton 11 ARM64EC;
  - Turnip through the Vulkan wrapper, and DXVK 2.4.1 aarch64;
  - WINEESYNC off and all 8 cores;
  - `G:` mapped to the game folder.
- **Native ARM64 launch:** ARM64 executables launch directly instead of through GameNative's x86-64 `winhandler.exe`, so the game never goes through FEX.
- **Game file setup:**
  - It installs the client from Blizzard's CDN or upgrades a beta install in place.
  - It writes `_forever_/.flavor.info` and a basic `WTF/Config.wtf` if they're missing.
  - It forces `gxApi "D3D11"`.
- **Package-name fixes:**
  - Several paths were hard-coded to `app.gamenative`, including the gamepad shared-memory files, which is why controllers didn't work.
  - Non-numeric container IDs no longer crash the ID parser.
- **Keyboard fixes:** shifted symbols (`@`) reach the game, and the keyboard always goes through the IME receiver.
- **Battle.net sign-in:** password login through WoW's own `login.txt` (`ui/screen/wow/BattleNetSignIn.kt`), and browser login.
- **In-app game updater:** a live version check and CDN downloads, with atomic `.build.info` updates.
- **Removed:** every store backend, the library, login, settings and download screens, mod management, the VR build, analytics, Play Integrity, the Room database and extra bundled runtimes. That's about 135k lines of code and half the APK size.
- **Tooling:** `tools/download_wow_arm64.py`, `tools/sync_wow_to_device.sh` and `tools/fetch_components.sh`.

## License

GPL-3.0, the same as GameNative. See [`LICENSE`](LICENSE). The bundled runtime components carry their own licenses (LGPL, MIT and others). See `THIRD_PARTY_NOTICES` and the notices inside each component archive.
