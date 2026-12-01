# Releasing WoW Forever for Galaxy Z Fold

For maintainers. Players don't need any of this: see the [README](README.md).

There are two ways to build a release. Both publish one file, `WoW-Forever.apk`, signed with the same release key.
- **On GitHub:** the **Release** workflow (`.github/workflows/release.yml`) builds, signs and publishes. It needs GitHub Actions and the key stored as repository secrets.
- **Without GitHub Actions:** `tools/release_local.sh` runs the same build on a computer, and you publish the APK by hand. The key can stay on your own computer. See [Releasing without GitHub Actions](#releasing-without-github-actions).

Before installing, the in-app updater checks this repository's latest release, then verifies the downloaded APK's package name, SHA-256 and signing certificate. Keep the release key: it signs every future update.

## One-time setup

On your own computer. The key and its passwords never go in the repo, an issue, a chat or a commit.

1. Install a JDK, which provides `keytool`, and create the release key:

   ```bash
   keytool -genkeypair -v -storetype JKS -keystore wowforever-release.jks -alias wowforever \
       -keyalg RSA -keysize 4096 -validity 10000
   ```

   - `-storetype JKS` matters: a modern JDK otherwise makes a PKCS12 store, which ignores a separate key password.
   - Use long, randomly generated, letters-and-digits-only passwords for the store and the key. The workflow writes them into a Java properties file, which changes characters such as `\`.
   - Fill in the name fields however you like. They aren't secret, and they are public: they're printed in the certificate, and the release workflow prints the certificate into its run log. Leave your real name and address out if you don't want them there.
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

## Each release, on GitHub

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

## How the release workflow protects the signing key

- It only runs when started by hand. Run it from `main`, and give write access to the repository only to maintainers you trust: anyone with write access can reach the signing secrets through Actions.
- Its actions are pinned to commit SHAs, and it removes the signing files from the runner after the build.
- GitHub tries to redact configured secrets from logs, but that's best effort. Keep secret values out of workflow output.
- Keep the keystore outside the checkout. Git ignores new `*.jks` files and `app/keystores/` in ordinary staging, but that can be overridden.

## Releasing without GitHub Actions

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
