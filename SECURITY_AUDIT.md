# Security audit (fork of jaredgei/wow-forever-android at v2.4.7)

Audited on 2026-11-29, at commit `9dd01a4` (release 2.4.7), before this fork's changes. The review was read-only and static: source review plus string, symbol and import analysis of every committed binary. No binary from the repository was run.

## Verdict

**No malicious code was found.** In particular, the review found no:
- keylogger
- crypto-miner, wallet stealer or clipboard hijacker
- credential exfiltration
- telemetry or analytics SDK
- hidden network endpoint
- obfuscated payload
- dynamic code loading

The Battle.net email and password only ever go to:
- the Android Keystore, encrypted with AES-256
- the local WoW client, through `login.txt`
- Blizzard's hosts, for the browser login

What was checked:

| Area | What was looked at |
| :--- | :--- |
| Credentials | `BattleNetSignIn`, `Crypto`, the browser-login WebView and its URL allowlist, `BgsClient` and its TLS checks, `SessionBridge`, the Windows helper in `tools/wow-session-bridge` |
| Network | Every outbound destination, the in-app updater, every runtime downloader, CI and release workflow, Gradle wrapper and dependencies |
| Input and privacy | Keyboard and IME handling, clipboard, microphone, background services, process execution, reflection, device identifiers, exported components |
| Native code | All 26 prebuilt `.so` files and the four `.tzst` archives (box64, wowbox64, PulseAudio, redirect libraries); strings, imports and disassembly of suspicious call sites |

These keyword searches came back clean across the whole repository and inside the unpacked archives:

```
stratum, xmrig, monero, randomx, nicehash, bip39, seed phrase, wallet addresses,
api.telegram.org, Discord webhooks, pastebin, ngrok, base64/XOR-hidden URLs
```

Every outbound host belongs to one of these:
- Blizzard: `*.battle.net`, `*.blizzard.com`, and the CDN hosts Blizzard's patch server lists
- GitHub, for the app updater
- GameNative's download server `downloads.gamenative.app` and its Cloudflare R2 fallback, both inherited unchanged from upstream GameNative. The fallback serves byte-identical files.

### Libraries and bundled components

No malicious package or library was found.
- **Gradle dependencies:**
  - All 186 runtime libraries in the release build resolve from Google's Maven repository or Maven Central.
  - They come from established publishers: AndroidX/Google, JetBrains, Square (OkHttp, Okio), Apache Commons, Dagger/Hilt, Timber, zstd-jni and compose-settings.
  - There are no look-alike package names and no other repositories, and `FAIL_ON_PROJECT_REPOS` is set.
  - `org.tukaani:xz` is the Java XZ library, not the C `xz-utils` that had the 2024 backdoor.
- **Build-time runtime bundles:** these are fetched by `tools/fetch_components.sh` and match `tools/components.sha256`. They were unpacked and scanned statically.
  - **Proton 11 ARM64EC:** about 2,200 Wine files carrying Wine's builtin marker. Its prefix has no autostart entries, a standard set of root certificates and a clean hosts file.
  - **DXVK 2.4.1:** only `dxgi.dll` and `d3d11.dll`, with no networking imports.
  - **Both Turnip drivers:** only the standard Vulkan driver entry points, with no networking.
  - The sweep found no mining, wallet or exfiltration indicators. Every install path stays inside its component.
  - Two oddities in the Proton prefix:
    - `notepad.exe` is the third-party AkelPad editor.
    - Windows drive `D:` maps to the phone's `Download` folder, as in upstream Winlator.

## Fixed in this fork

| Issue | Risk | Fix |
| :--- | :--- | :--- |
| The in-app updater offered the **original author's** releases (`jaredgei/...`) and installed the first `.apk` it found, checking only its size. | A fork user would be prompted with someone else's builds. A compromised upstream account could push an APK. | The repository is now `BuildConfig.UPDATE_REPO` (`Tarnn/wow-forever-android-fold`). An APK is installed only if its package name is this app's and it is signed with the installed app's key, rotation included. It must also match the SHA-256 GitHub publishes for the asset. See `AppUpdater.kt`. |
| GameNative runtime downloads were checked only against `Content-Length`. These are the whole Linux root filesystem `imagefs_bionic.txz` (183 MB) and the container files, and they run as this app. | Whoever controlled `downloads.gamenative.app` or the R2 bucket could ship arbitrary code. | SHA-256 is pinned for the root filesystem and all five container files (`Net.PINNED_SHA256`). A mismatch is refused, with a clear error. |
| Tar extraction had no path-traversal guard. | A malicious archive could write outside its destination. | Entries containing a `..` segment are skipped (`TarCompressorUtils.escapesDestination`). |
| The on-screen keyboard bridge logged typed characters at debug and verbose level. Release builds drop those levels, but a warning-level line also carried the character. | Typed passwords and chat could end up in logcat on debug builds. | These log lines no longer contain the text, characters or key codes (`IMEInputReceiver.kt`). |
| WinHandler's UDP port 7947 was bound to every network interface. | Devices on the same Wi-Fi could send it spoofed requests. | It is now bound to `127.0.0.1` only (`WinHandler.java`). |
| The release workflow used GitHub Actions by floating tag. Checkout also left the job's token in `.git/config` while the build ran third-party Gradle plugins. | This public repo's signing secrets are in that job. | The actions are pinned to commit SHAs, and checkout uses `persist-credentials: false` (`release.yml`). |
| The Gradle wrapper had no distribution checksum. | A swapped Gradle download would go unnoticed. | `distributionSha256Sum` is now set, and was verified against services.gradle.org. The committed `gradle-wrapper.jar` also matches Gradle 8.12.1's official checksum. |

## Remaining risks (not fixed, by design or needing your decision)

1. **Plaintext password on shared storage.** This is the most important one.
   - Password login writes your Battle.net email and password in plain text to `<game folder>/_forever_/login.txt`. That folder defaults to `/storage/emulated/0/WoW Forever`, where any app with "All files access" can read it.
   - The file is deleted as soon as WoW reads it, or after 10 minutes at most. It is also deleted on exit, abort and resume.
   - This is how the WoW client's own auto-login works, so it can't be avoided in that mode.
   - **Browser login** (on the launcher) avoids it entirely: it uses a one-time session from Battle.net instead of your password.
2. **Other GameNative downloads are still unpinned.** Drivers, DXVK and Windows-component archives listed in `assets/*_download.json` are not pinned. The WoW setup uses its bundled Proton, DXVK and Turnip and doesn't normally fetch these. If one is fetched, the log says it was installed unverified. Files cached before this change are not re-checked.
3. **The prebuilt native libraries can't be checked against their source.**
   - The `.so` files in `jniLibs/` are committed prebuilt. Gradle has no native build step, so the C sources in `app/src/main/cpp` are not what ships.
   - Static analysis found nothing suspicious, and each library looks consistent with its stated origin (GameNative, Winlator, PulseAudio 13, NDK libc++, box64 0.4.2).
   - Static analysis can't rule out well-hidden logic, especially in the closed-source Winlator prebuilts (`libvortekrenderer.so`, `libwinlator_11.so`).
   - The git history is squashed, so there's no provenance record for these files.
4. **Build-time components** (Proton, DXVK, Turnip) are downloaded by `tools/fetch_components.sh` from the original author's `components-v1` release and a third-party repository (`arusiasotto/wow-forever-a840`). They are SHA-256-pinned in `tools/components.sha256`, so integrity is fine. Mirroring them to this fork's own release would protect availability.
5. **Minor:**
   - `Crypto.kt` uses AES-CBC without authentication. GCM would be better, but the key never leaves the Keystore.
   - The Battle.net email is stored unencrypted in app-private prefs.
   - GitHub Actions in `release.yml` are pinned by tag, not commit SHA.
   - `WowMachineIdentity` presents a random Windows PC identity to Battle.net. It collects no real device IDs, but it is a grey area under Blizzard's terms.
6. **Not this app's code, but worth knowing.** Using a third-party launcher for WoW is unofficial and not endorsed by Blizzard.

## Releasing this fork

To publish signed releases that the in-app updater will offer:
1. Add `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` as Actions secrets on this repository.
2. Run the **Release** workflow by hand.

Builds signed with a different key than the one you have installed can't update it. Switching from the original project's APK to this fork's means uninstalling first, which also forgets the saved login.
