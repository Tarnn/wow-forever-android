#!/usr/bin/env bash
# Builds the release APK on your own machine, with the same steps as .github/workflows/release.yml, for when
# GitHub Actions can't be used.
#
#   tools/release_local.sh              signs with app/keystores/keystore.properties (see RELEASING.md)
#   tools/release_local.sh --unsigned   builds an unsigned APK to sign somewhere else with apksigner
#
# The APK lands in build/release/. Nothing is published: the script ends by printing how to.
#
# Needs: JDK 17, the Android SDK (ANDROID_HOME, or sdk.dir in local.properties), python3, zstd, curl. The
# browser-login helper is an ARM64 Windows program built with llvm-mingw: on x86-64 Linux the pinned toolchain is
# downloaded by itself; elsewhere put aarch64-w64-mingw32-clang on PATH or set LLVM_MINGW_CLANG to it.
set -euo pipefail

REPO_DIR="$(cd "$(dirname "$0")/.." && pwd)"
cd "$REPO_DIR"

LLVM_MINGW=llvm-mingw-20261104-ucrt-ubuntu-22.04-x86_64
LLVM_MINGW_SHA256=919380403de87dca3c581c2053230cd298af5e891286628ba0613b7fed370926
OUT_DIR="$REPO_DIR/build/release"
KEYSTORE_PROPERTIES=app/keystores/keystore.properties

unsigned=false
case "${1:-}" in
    "") ;;
    --unsigned) unsigned=true ;;
    *) echo "usage: tools/release_local.sh [--unsigned]" >&2; exit 2 ;;
esac

die() { echo "error: $*" >&2; exit 1; }
# macOS has shasum but no sha256sum.
sha256() { if command -v sha256sum > /dev/null; then sha256sum "$@"; else shasum -a 256 "$@"; fi; }

if [ "$unsigned" = true ]; then
    # Gradle signs with keystore.properties whenever it exists, which would quietly make this build a signed one.
    [ ! -e "$KEYSTORE_PROPERTIES" ] || die "$KEYSTORE_PROPERTIES exists: run without --unsigned, or move it away"
else
    [ -e "$KEYSTORE_PROPERTIES" ] || die "$KEYSTORE_PROPERTIES is missing: create it (see RELEASING.md), or pass --unsigned"
fi
for tool in java python3 zstd curl; do
    command -v "$tool" > /dev/null || die "$tool is not installed"
done

if [ ! -e local.properties ]; then
    [ -n "${ANDROID_HOME:-}" ] || die "set ANDROID_HOME, or write sdk.dir=<Android SDK path> to local.properties"
    echo "sdk.dir=$ANDROID_HOME" > local.properties
fi
sdk_dir=$(sed -n 's/^sdk\.dir=//p' local.properties)

version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
echo "== Building WoW Forever $version from $(git rev-parse --short HEAD)"
[ -z "$(git status --porcelain)" ] || echo "warning: the working tree has uncommitted changes; a release should be built from a clean commit" >&2

echo "== Bundled components"
components=app/src/main/assets/bundled_components
components_cache="$REPO_DIR/build/components"
proton=proton-11.0-90624-arm64ec.wcp
# The trim below rewrites Proton in place, and fetch_components.sh checks the hash of the file as downloaded. So each
# run starts again from the downloaded file, which is kept in a cache to save fetching 120 MB every time.
mkdir -p "$components_cache"
rm -f "$components/$proton"
tools/fetch_components.sh "$components_cache"
[ -s "$components_cache/$proton" ] || cp "$components/$proton" "$components_cache/$proton"
# The ARM64 client never uses Proton's 32-bit Windows half, which is also what antivirus engines flag (#89).
python3 tools/trim_proton_i386.py "$components/$proton"

echo "== Browser-login helper"
clang="${LLVM_MINGW_CLANG:-}"
if [ -z "$clang" ] && command -v aarch64-w64-mingw32-clang > /dev/null; then
    clang=aarch64-w64-mingw32-clang
fi
if [ -z "$clang" ]; then
    [ "$(uname -s)-$(uname -m)" = "Linux-x86_64" ] ||
        die "install llvm-mingw (https://github.com/mstorsjo/llvm-mingw/releases) and set LLVM_MINGW_CLANG to its aarch64-w64-mingw32-clang"
    cache="$REPO_DIR/build/llvm-mingw"
    if [ ! -x "$cache/$LLVM_MINGW/bin/aarch64-w64-mingw32-clang" ]; then
        mkdir -p "$cache"
        curl -fL --retry 3 -o "$cache/llvm-mingw.tar.xz" \
            "https://github.com/mstorsjo/llvm-mingw/releases/download/20261104/$LLVM_MINGW.tar.xz"
        echo "$LLVM_MINGW_SHA256  $cache/llvm-mingw.tar.xz" | sha256 -c -
        tar -xJf "$cache/llvm-mingw.tar.xz" -C "$cache"
        rm "$cache/llvm-mingw.tar.xz"
    fi
    clang="$cache/$LLVM_MINGW/bin/aarch64-w64-mingw32-clang"
fi
sh tools/wow-session-bridge/build.sh "$clang" app/src/main/assets/wow-session-bridge.exe

echo "== APK"
mkdir -p "$OUT_DIR"
apk_dir=app/build/outputs/apk/modern/release
# A leftover APK from another kind of build must not be mistaken for this one's.
rm -f "$apk_dir"/*.apk
if [ "$unsigned" = true ]; then
    ./gradlew --no-daemon :app:assembleModernRelease -PunsignedRelease=true
    apk="$OUT_DIR/WoW-Forever-unsigned.apk"
    cp "$apk_dir/app-modern-release-unsigned.apk" "$apk"
else
    ./gradlew --no-daemon :app:assembleModernRelease
    apk="$OUT_DIR/WoW-Forever.apk"
    cp "$apk_dir/app-modern-release.apk" "$apk"
    apksigner=$(ls "$sdk_dir"/build-tools/*/apksigner 2> /dev/null | sort -V | tail -n 1)
    [ -n "$apksigner" ] || die "no apksigner under $sdk_dir/build-tools, so the signature wasn't checked"
    "$apksigner" verify --print-certs "$apk" | tee "$OUT_DIR/certs.txt"
    if grep -q "CN=Android Debug" "$OUT_DIR/certs.txt"; then die "the APK is debug-signed"; fi
fi

echo
echo "Built $apk"
sha256 "$apk"
echo
if [ "$unsigned" = true ]; then
    cat <<NEXT
Next, on the computer that holds the release key:
  apksigner sign --ks wowforever-release.jks --ks-key-alias wowforever --out WoW-Forever.apk WoW-Forever-unsigned.apk
  apksigner verify --print-certs WoW-Forever.apk
Then publish WoW-Forever.apk as the only file of the GitHub release v$version.
NEXT
else
    cat <<NEXT
Next, publish it (a pre-release until it's tested on a phone):
  gh release create v$version "$apk" --target "\$(git rev-parse HEAD)" --title "WoW Forever for Galaxy Z Fold v$version" --notes-file <notes.md> --prerelease
NEXT
fi
