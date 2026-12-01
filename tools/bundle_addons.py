#!/usr/bin/env python3
"""Bundles WoW add-ons into the APK, so the app installs them into the game's AddOns folder at launch.

Each add-on folder becomes app/src/main/assets/bundled_addons/<Folder>.zip, which BundledAddons.kt installs with the
same code as the launcher's Add-on button. The zips are git-ignored, and a build made without running this script
bundles nothing.

addons/ comes with RestedXP Guides (CC BY-NC-SA 4.0, its LICENSE is in its folder). Anything else you put in addons/
is git-ignored: an add-on of your own never ends up in the repo.

Usage:
  tools/bundle_addons.py                      bundle every add-on folder under addons/
  tools/bundle_addons.py <folder> [<folder>]  bundle these add-on folders, e.g. straight from a WoW install:
      tools/bundle_addons.py "C:/Program Files (x86)/World of Warcraft/_forever_/Interface/AddOns/RXPGuides"
  tools/bundle_addons.py --none               remove the bundles again

Run it before building. Bundles that aren't named this time are removed, so the APK holds exactly what was asked for.
Only bundle add-ons whose licenses let you share them if the APK is going to anyone else.
"""
import os
import sys
import zipfile

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(REPO, "app", "src", "main", "assets", "bundled_addons")
DEFAULT_SOURCE = os.path.join(REPO, "addons")


def addon_folders(args):
    if args == ["--none"]:
        return []
    if args:
        return [os.path.abspath(a) for a in args]
    if not os.path.isdir(DEFAULT_SOURCE):
        return []
    return sorted(
        os.path.join(DEFAULT_SOURCE, name)
        for name in os.listdir(DEFAULT_SOURCE)
        if os.path.isdir(os.path.join(DEFAULT_SOURCE, name))
    )


def bundle(folder):
    name = os.path.basename(os.path.normpath(folder))
    if not os.path.isdir(folder):
        sys.exit(f"error: {folder} is not a folder")
    # WoW loads an add-on by the .toc named after its folder, and the app finds add-ons in a zip by their .toc.
    if not any(f.lower().endswith(".toc") for f in os.listdir(folder)):
        sys.exit(f"error: {folder} has no .toc file, so it isn't an add-on folder")
    target = os.path.join(OUT, name + ".zip")
    files = 0
    with zipfile.ZipFile(target + ".part", "w", zipfile.ZIP_DEFLATED, compresslevel=6) as archive:
        for root, dirs, names in os.walk(folder):
            dirs.sort()
            for file_name in sorted(names):
                path = os.path.join(root, file_name)
                # Forward slashes whatever the OS: the app reads the zip on Android.
                inside = name + "/" + os.path.relpath(path, folder).replace(os.sep, "/")
                archive.write(path, inside)
                files += 1
    os.replace(target + ".part", target)
    print(f"bundled {name}: {files} files, {os.path.getsize(target) / 1e6:.1f} MB")
    return name + ".zip"


def main():
    folders = addon_folders(sys.argv[1:])
    os.makedirs(OUT, exist_ok=True)
    wanted = {bundle(folder) for folder in folders}
    for existing in os.listdir(OUT):
        if existing not in wanted:
            os.remove(os.path.join(OUT, existing))
            print(f"removed {existing}")
    if not wanted:
        print("no add-ons bundled")


if __name__ == "__main__":
    main()
