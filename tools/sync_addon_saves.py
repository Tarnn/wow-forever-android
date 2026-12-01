#!/usr/bin/env python3
"""Syncs WoW add-on saved progress between the PC's WoW install and the phone, both directions, over adb.

Add-ons keep their state in "SavedVariables" Lua files, one copy per device, so progress made on one device is missing
on the other (RestedXP Guides loses its place that way). This brings both sides up to date: newest file wins, the file
it replaces is kept, nothing else is touched.

In scope, and nothing else (no Config.wtf, bindings, macros, layout, cache or .bak files):
  WTF/Account/<account>/SavedVariables/<AddOn>.lua
  WTF/Account/<account>/<realm>/<character>/SavedVariables/<AddOn>.lua
  - only for an <account> folder that exists on both sides (one is never created),
  - only when <AddOn> is a folder in Interface/AddOns on both sides (never a Blizzard_ one),
  - a character's SavedVariables folder is created on the side that lacks it, so progress is there before first login.

Per file: only on one side -> copied over; same content -> nothing; different content -> the newer modification time
wins (whole seconds); different content with the same time -> reported as a conflict and skipped, and the exit code
is 1. The copy keeps the source's modification time. A file that gets replaced is first kept beside itself as
<AddOn>.lua.before-sync (one generation, replaced each time); WoW ignores that extension.

Usage:
  tools/sync_addon_saves.py --dry-run     print the plan, change nothing (do this first)
  tools/sync_addon_saves.py               sync both ways
  tools/sync_addon_saves.py --to-phone    only PC -> phone copies   (--to-pc: only phone -> PC)
  options: --pc DIR (default: $WOW_FOREVER_DIR, else the standard install), --phone DIR
           (default /storage/emulated/0/WoW Forever/_forever_), --adb PATH, --serial SERIAL

WoW writes these files when a character logs out or the game exits, so a copy made while it runs is overwritten.
Without --dry-run the tool refuses to run while the game is running on the phone or the PC. With --dry-run it runs
anyway and warns, because the files on that side may be out of date.
"""
import argparse
import csv
import hashlib
import os
import posixpath
import shutil
import subprocess
import sys
import tempfile
from collections import Counter, namedtuple
from pathlib import Path
from shlex import quote

PHONE_DEFAULT = "/storage/emulated/0/WoW Forever/_forever_"
BACKUP = ".before-sync"
PART = ".sync-part"
PHONE_GAME = "Wow-ARM64.exe"  # shows up in the phone's `ps -A -o ARGS` while the game runs

TO_PHONE = "PC -> phone"
TO_PC = "phone -> PC"
IN_SYNC = "in sync"
CONFLICT = "conflict"
SKIP = "skipped"  # a copy that --to-phone / --to-pc leaves out

Entry = namedtuple("Entry", "mtime size")  # a file as listed: modification time in whole seconds, bytes
Fingerprint = namedtuple("Fingerprint", "sha256 mtime")  # what decide() compares
Key = namedtuple("Key", "realm character addon")  # realm and character are None for an account-wide save


class SideError(Exception):
    """A side could not do what was asked (adb failed, no device, ...)."""


def decide(pc, phone, direction=None):
    """What to do with one save. pc and phone are None (file absent) or a Fingerprint.

    direction is None (both ways), TO_PHONE or TO_PC. Returns TO_PHONE, TO_PC, IN_SYNC, CONFLICT or SKIP.
    """
    if phone is None:
        wanted = TO_PHONE
    elif pc is None:
        wanted = TO_PC
    elif pc.sha256 == phone.sha256:
        return IN_SYNC
    elif int(pc.mtime) > int(phone.mtime):
        wanted = TO_PHONE
    elif int(pc.mtime) < int(phone.mtime):
        wanted = TO_PC
    else:
        return CONFLICT
    return wanted if direction in (None, wanted) else SKIP


def parse_save(rel):
    """Account-relative path -> Key if it is an add-on save file, else None. Matches <AddOn>.lua exactly, so
    .lua.bak, .lua.before-sync and .lua.sync-part files never count."""
    parts = rel.split("/")
    if len(parts) == 2 and parts[0] == "SavedVariables":
        realm = character = None
    elif len(parts) == 4 and parts[2] == "SavedVariables":
        realm, character = parts[0], parts[1]
    else:
        return None
    name = parts[-1]
    if not name.endswith(".lua") or name == ".lua":
        return None
    return Key(realm, character, name[:-4])


def save_path(key):
    folder = "SavedVariables" if key.realm is None else f"{key.realm}/{key.character}/SavedVariables"
    return f"{folder}/{key.addon}.lua"


def sha256_file(path):
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def running_images(tasklist_csv):
    """Lower-case process names out of `tasklist /FO CSV /NH` output."""
    return {row[0].lower() for row in csv.reader(tasklist_csv.splitlines()) if row}


def phone_game_running(ps_output):
    return any(PHONE_GAME in line for line in ps_output.splitlines())


def _raise(error):
    raise error


class LocalSide:
    """A WoW folder on this machine: the PC's game folder (the tests also use one for the 'phone')."""

    name = "PC"

    def __init__(self, root):
        self.root = Path(root)

    def _account(self, account):
        return self.root / "WTF" / "Account" / account

    def _folders(self, path):
        return {e.name for e in os.scandir(path) if e.is_dir()} if path.is_dir() else set()

    def accounts(self):
        return self._folders(self.root / "WTF" / "Account")

    def addons(self):
        return self._folders(self.root / "Interface" / "AddOns")

    def lua_files(self, account):
        """{path relative to the account folder, with /: Entry} of every .lua file under it."""
        base = self._account(account)
        found = {}
        for folder, _, names in os.walk(base, onerror=_raise):
            for name in names:
                if name.endswith(".lua"):
                    path = Path(folder) / name
                    info = path.stat()
                    found[path.relative_to(base).as_posix()] = Entry(int(info.st_mtime), info.st_size)
        return found

    def sha256s(self, account, rels):
        return {rel: sha256_file(self._account(account) / rel) for rel in rels}

    def fetch(self, account, rel, local):
        shutil.copyfile(self._account(account) / rel, local)

    def store(self, account, rel, local, mtime):
        """Installs local as the save, keeping the file it replaces as <name>.before-sync."""
        dest = self._account(account) / rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        part = dest.with_name(dest.name + PART)  # same folder, so os.replace is a rename and never half a file
        try:
            shutil.copyfile(local, part)
            os.utime(part, (mtime, mtime))
            if dest.exists():
                shutil.copy2(dest, dest.with_name(dest.name + BACKUP))
            os.replace(part, dest)
        except OSError:
            part.unlink(missing_ok=True)
            raise

    def game_running(self):
        if sys.platform == "win32":
            exes = {p.name.lower() for p in self.root.glob("*.exe")}
            done = subprocess.run(["tasklist", "/FO", "CSV", "/NH"], capture_output=True, text=True)
            if done.returncode:
                raise SideError("could not run tasklist to see whether WoW is running on the PC")
            return bool(exes & running_images(done.stdout))
        try:  # best effort: a game started from this folder has the folder in its command line
            return subprocess.run(["pgrep", "-f", str(self.root)], capture_output=True).returncode == 0
        except FileNotFoundError:
            return False


class AdbSide:
    """The WoW folder on the phone, reached through adb."""

    name = "phone"

    def __init__(self, adb, root, serial=None):
        self.adb = [adb] + (["-s", serial] if serial else [])
        self.root = root.rstrip("/")

    def _run(self, *args):
        try:
            return subprocess.run(self.adb + list(args), capture_output=True, encoding="utf-8", errors="replace",
                                  stdin=subprocess.DEVNULL)
        except FileNotFoundError:
            raise SideError(f"cannot run adb ({self.adb[0]})") from None

    def _call(self, *args):
        done = self._run(*args)
        if done.returncode:
            raise SideError(f"adb {args[0]} failed: {(done.stderr or done.stdout).strip()}")
        return done.stdout.replace("\r", "")

    def _sh(self, command):
        # adb joins its arguments and runs them through the phone's sh, so every path in a command is quoted.
        return self._call("shell", command)

    def _account(self, account):
        return f"{self.root}/WTF/Account/{account}"

    def check(self):
        state = self._run("get-state")
        if state.returncode or state.stdout.strip() != "device":
            reason = (state.stderr or state.stdout).strip()
            raise SideError(f"no phone answered over adb ({reason}). Check `adb devices`; with several, use --serial")
        if self._run("shell", f"test -d {quote(self.root)}").returncode:
            raise SideError(f"the phone has no game folder at {self.root}")

    def _folders(self, path):
        out = self._sh(f"[ ! -d {quote(path)} ] || find {quote(path)} -mindepth 1 -maxdepth 1 -type d")
        return {posixpath.basename(line) for line in out.splitlines() if line}

    def accounts(self):
        return self._folders(f"{self.root}/WTF/Account")

    def addons(self):
        return self._folders(f"{self.root}/Interface/AddOns")

    def lua_files(self, account):
        out = self._sh(f"cd {quote(self._account(account))} && "
                       f"find . -type f -name '*.lua' -exec stat -c '%Y %s %n' {{}} +")
        found = {}
        for line in out.splitlines():
            if line:
                mtime, size, name = line.split(" ", 2)  # the name may hold spaces
                found[name.removeprefix("./")] = Entry(int(mtime), int(size))
        return found

    def sha256s(self, account, rels):
        sums = {}
        for start in range(0, len(rels), 40):  # keep each command line short
            files = " ".join(quote("./" + rel) for rel in rels[start:start + 40])
            out = self._sh(f"cd {quote(self._account(account))} && sha256sum {files}")
            for line in out.splitlines():
                if line:
                    sums[line[66:].removeprefix("./")] = line[:64]  # "<64 hex>  <name>"
        return sums

    def fetch(self, account, rel, local):
        self._call("pull", f"{self._account(account)}/{rel}", str(local))  # pull/push paths are not shell-parsed

    def store(self, account, rel, local, mtime):
        """Installs local as the save, keeping the file it replaces as <name>.before-sync."""
        dest = f"{self._account(account)}/{rel}"
        part = dest + PART
        digest = sha256_file(local)
        os.utime(local, (mtime, mtime))  # adb push sends the local file's modification time along
        self._sh(f"mkdir -p {quote(posixpath.dirname(dest))}")
        try:
            self._call("push", str(local), part)
            # The old file stays in place until the final rename, and nothing is installed unless the push arrived intact.
            self._sh(f'[ "$(sha256sum {quote(part)} | cut -c1-64)" = {digest} ] && '
                     f"{{ [ ! -e {quote(dest)} ] || cp -f {quote(dest)} {quote(dest + BACKUP)}; }} && "
                     f"mv -f {quote(part)} {quote(dest)}")
        except SideError as error:
            self._run("shell", f"rm -f {quote(part)}")
            raise SideError(f"the copy to the phone failed or did not arrive intact; nothing was replaced ({error})") from None

    def game_running(self):
        # Match in Python: a grep on the phone would find its own command line.
        return phone_game_running(self._sh("ps -A -o ARGS"))


def saves_of(side, account, addons):
    """{Key: Entry} of the in-scope saves of one account: <AddOn>.lua in a SavedVariables folder, for a shared add-on."""
    saves = {}
    for rel, entry in side.lua_files(account).items():
        key = parse_save(rel)
        if key and key.addon in addons:
            saves[key] = entry
    return saves


def describe(key, number):
    where = "account-wide" if key.realm is None else f"character {key.realm}/{key.character}"
    return f"{key.addon} ({f'account {number}, ' if number else ''}{where})"


def verdict(action, direction):
    if action == CONFLICT:
        return "CONFLICT, skipped (same modification time, different content)"
    if action == SKIP:
        other = TO_PC if direction == TO_PHONE else TO_PHONE
        return f"{other} skipped ({'--to-phone' if direction == TO_PHONE else '--to-pc'})"
    return action


def plan(pc, phone, direction=None):
    """[(account, label, key, action, source modification time)] for every in-scope save, in a stable order."""
    addons = {a for a in pc.addons() & phone.addons() if not a.startswith("Blizzard_")}
    accounts = sorted(pc.accounts() & phone.accounts())
    items = []
    for index, account in enumerate(accounts, 1):
        mine, theirs = saves_of(pc, account, addons), saves_of(phone, account, addons)
        both = [save_path(k) for k in mine.keys() & theirs.keys()]
        pc_sums, phone_sums = pc.sha256s(account, both), phone.sha256s(account, both)
        for key in sorted(mine.keys() | theirs.keys(), key=lambda k: (k.realm or "", k.character or "", k.addon)):
            rel = save_path(key)
            here = Fingerprint(pc_sums.get(rel), mine[key].mtime) if key in mine else None
            there = Fingerprint(phone_sums.get(rel), theirs[key].mtime) if key in theirs else None
            action = decide(here, there, direction)
            source = here if action == TO_PHONE else there  # whose modification time a copy carries over
            label = describe(key, index if len(accounts) > 1 else None)
            items.append((account, label, key, action, source and source.mtime))
    return items


def sync(pc, phone, direction=None, dry_run=False, say=print):
    """Prints the plan and, unless dry_run, carries it out. Returns the exit code: 1 when any save is in conflict."""
    names = []
    try:
        names = sorted(pc.accounts() & phone.accounts())
        items = plan(pc, phone, direction)
        if not names:
            say("note: no account folder exists on both sides, so there is nothing to sync")
        for account, label, key, action, mtime in items:
            say(f"{label}: {verdict(action, direction)}")
            if action in (TO_PHONE, TO_PC) and not dry_run:
                src, dst = (pc, phone) if action == TO_PHONE else (phone, pc)
                with tempfile.TemporaryDirectory() as tmp:
                    local = Path(tmp) / "save.lua"
                    src.fetch(account, save_path(key), local)
                    dst.store(account, save_path(key), local, mtime)
    except (OSError, SideError) as error:
        message = str(error)
        for name in sorted(names, key=len, reverse=True):  # account folder names are private: never print them
            message = message.replace(name, "<account>")
        sys.exit(f"error: {message}")
    counts = Counter(action for _, _, _, action, _ in items)
    say(f"{'dry run, nothing changed' if dry_run else 'done'}: {counts[TO_PHONE]} PC -> phone, {counts[TO_PC]} phone -> PC, "
        f"{counts[IN_SYNC]} in sync, {counts[CONFLICT]} conflicts, {counts[SKIP]} skipped")
    return 1 if counts[CONFLICT] else 0


def check_game_closed(pc, phone, dry_run, say=print):
    """Refuses to go on while WoW runs on either side (it would overwrite the copies); with dry_run only warns."""
    for side in (phone, pc):
        if side.game_running():
            if not dry_run:
                sys.exit(f"error: Close the game on the {side.name} first.")
            say(f"warning: the game is running on the {side.name}, so the files there may be out of date.")


def find_adb(explicit=None, environ=os.environ, which=shutil.which):
    if explicit:
        if not os.path.isfile(explicit):
            sys.exit(f"error: --adb {explicit} is not a file")
        return explicit
    found = which("adb")
    if found:
        return found
    exe = "adb.exe" if os.name == "nt" else "adb"
    local = environ.get("LOCALAPPDATA")
    for sdk in (environ.get("ANDROID_HOME"), environ.get("ANDROID_SDK_ROOT"), local and os.path.join(local, "Android", "Sdk")):
        if sdk and os.path.isfile(os.path.join(sdk, "platform-tools", exe)):
            return os.path.join(sdk, "platform-tools", exe)
    sys.exit("error: adb not found. Install the Android platform-tools, or pass --adb PATH")


def default_pc_dir(environ=os.environ):
    if environ.get("WOW_FOREVER_DIR"):
        return environ["WOW_FOREVER_DIR"]
    if sys.platform == "win32":
        return "C:/Program Files (x86)/World of Warcraft/_forever_"
    if sys.platform == "darwin":
        return "/Applications/World of Warcraft/_forever_"
    sys.exit("error: set WOW_FOREVER_DIR or pass --pc")


def main(argv=None):
    parser = argparse.ArgumentParser(description="Sync WoW add-on saves (SavedVariables) between the PC and the phone.")
    parser.add_argument("--dry-run", action="store_true", help="print the plan and change nothing")
    way = parser.add_mutually_exclusive_group()
    way.add_argument("--to-phone", dest="direction", action="store_const", const=TO_PHONE, help="only PC -> phone")
    way.add_argument("--to-pc", dest="direction", action="store_const", const=TO_PC, help="only phone -> PC")
    parser.add_argument("--pc", help="PC game folder (default: $WOW_FOREVER_DIR, else the standard install)")
    parser.add_argument("--phone", default=PHONE_DEFAULT, help="game folder on the phone (default: %(default)s)")
    parser.add_argument("--adb", help="path to adb (default: PATH, then the Android SDK)")
    parser.add_argument("--serial", help="adb serial of the phone, when several devices are connected")
    args = parser.parse_args(argv)

    pc_dir = args.pc or default_pc_dir()
    if not os.path.isdir(pc_dir):
        sys.exit(f"error: PC game folder {pc_dir} not found; pass --pc")
    pc, phone = LocalSide(pc_dir), AdbSide(find_adb(args.adb), args.phone, args.serial)
    try:
        phone.check()
        check_game_closed(pc, phone, args.dry_run)
    except SideError as error:
        sys.exit(f"error: {error}")
    return sync(pc, phone, args.direction, args.dry_run)


if __name__ == "__main__":
    sys.exit(main())
