"""Tests for tools/sync_addon_saves.py. Standard library only: no adb and no real game folders, only temp directories.

Run (-B keeps __pycache__ out of tools/):
  python -B -m unittest discover -s tools -p "test_sync_addon_saves.py" -v
"""
import contextlib
import io
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from shlex import quote

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import sync_addon_saves as sas  # noqa: E402
from sync_addon_saves import (CONFLICT, IN_SYNC, SKIP, TO_PC, TO_PHONE, AdbSide, Fingerprint, Key, LocalSide,  # noqa: E402
                              SideError, decide, parse_save)

T = 1_700_000_000
ACCOUNT = "123456#1"  # real account folders have characters that are not letters or digits
SPACED = "Space Addon"  # the phone really has an add-on folder with a space in its name


def put(root, account, rel, text, mtime):
    path = Path(root) / "WTF" / "Account" / account / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    os.utime(path, (mtime, mtime))
    return path


def addons(root, *names):
    for name in names:
        (Path(root) / "Interface" / "AddOns" / name).mkdir(parents=True, exist_ok=True)


def text_of(root, account, rel):
    return (Path(root) / "WTF" / "Account" / account / rel).read_text(encoding="utf-8")


def mtime_of(root, account, rel):
    return int((Path(root) / "WTF" / "Account" / account / rel).stat().st_mtime)


def snapshot(root):
    """Every folder and file under root, with content and modification time: the whole tree, to prove nothing moved."""
    state = {}
    for folder, dirs, files in os.walk(root):
        for name in dirs:
            state[os.path.relpath(os.path.join(folder, name), root)] = "dir"
        for name in files:
            path = os.path.join(folder, name)
            state[os.path.relpath(path, root)] = (Path(path).read_bytes(), os.stat(path).st_mtime_ns)
    return state


def fp(sha, mtime):
    return Fingerprint(sha, mtime)


class DecideTests(unittest.TestCase):
    def test_only_on_pc_copies_to_phone(self):
        self.assertEqual(decide(fp("a", T), None), TO_PHONE)

    def test_only_on_phone_copies_to_pc(self):
        self.assertEqual(decide(None, fp("a", T)), TO_PC)

    def test_same_content_is_in_sync_whatever_the_times(self):
        self.assertEqual(decide(fp("a", T), fp("a", T + 99)), IN_SYNC)
        self.assertEqual(decide(fp("a", T + 99), fp("a", T)), IN_SYNC)

    def test_newer_pc_wins(self):
        self.assertEqual(decide(fp("a", T + 1), fp("b", T)), TO_PHONE)

    def test_newer_phone_wins(self):
        self.assertEqual(decide(fp("a", T), fp("b", T + 1)), TO_PC)

    def test_same_time_different_content_is_a_conflict(self):
        self.assertEqual(decide(fp("a", T), fp("b", T)), CONFLICT)

    def test_times_are_compared_in_whole_seconds(self):
        self.assertEqual(decide(fp("a", T + 0.9), fp("b", T + 0.1)), CONFLICT)
        self.assertEqual(decide(fp("a", T + 1.0), fp("b", T + 0.9)), TO_PHONE)

    def test_to_phone_keeps_only_pc_to_phone_copies(self):
        self.assertEqual(decide(fp("a", T), None, TO_PHONE), TO_PHONE)
        self.assertEqual(decide(fp("a", T + 1), fp("b", T), TO_PHONE), TO_PHONE)
        self.assertEqual(decide(None, fp("a", T), TO_PHONE), SKIP)
        self.assertEqual(decide(fp("a", T), fp("b", T + 1), TO_PHONE), SKIP)

    def test_to_pc_keeps_only_phone_to_pc_copies(self):
        self.assertEqual(decide(None, fp("a", T), TO_PC), TO_PC)
        self.assertEqual(decide(fp("a", T), fp("b", T + 1), TO_PC), TO_PC)
        self.assertEqual(decide(fp("a", T), None, TO_PC), SKIP)
        self.assertEqual(decide(fp("a", T + 1), fp("b", T), TO_PC), SKIP)

    def test_direction_does_not_hide_in_sync_or_conflict(self):
        for direction in (TO_PHONE, TO_PC):
            self.assertEqual(decide(fp("a", T), fp("a", T + 5), direction), IN_SYNC)
            self.assertEqual(decide(fp("a", T), fp("b", T), direction), CONFLICT)


class ParseSaveTests(unittest.TestCase):
    def test_account_wide_and_character_saves(self):
        self.assertEqual(parse_save("SavedVariables/RXPGuides.lua"), Key(None, None, "RXPGuides"))
        self.assertEqual(parse_save("91/Tarnn/SavedVariables/RXPGuides.lua"), Key("91", "Tarnn", "RXPGuides"))
        self.assertEqual(parse_save(f"SavedVariables/{SPACED}.lua"), Key(None, None, SPACED))

    def test_everything_else_is_out(self):
        for rel in ("config-cache.wtf", "bindings-cache.wtf", "macros-cache.txt", "91/Tarnn/layout-local.txt",
                    "91/Tarnn/AddOns.txt", "RXPGuides.lua", "91/Tarnn/RXPGuides.lua",
                    "SavedVariables/RXPGuides.lua.bak", "SavedVariables/RXPGuides.lua.before-sync",
                    "SavedVariables/RXPGuides.lua.sync-part", "SavedVariables/RXPGuides.lua.phone-before-pc-copy",
                    "SavedVariables/RXPGuides.txt", "SavedVariables/.lua", "SavedVariables/sub/RXPGuides.lua",
                    "91/Tarnn/SavedVariables/sub/RXPGuides.lua", "91/SavedVariables/RXPGuides.lua"):
            self.assertIsNone(parse_save(rel), rel)


class TwoFolders(unittest.TestCase):
    """A 'PC' and a 'phone' folder, both read through LocalSide, with the same add-ons and one shared account."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.pc_dir, self.phone_dir = os.path.join(self.tmp, "pc"), os.path.join(self.tmp, "phone")
        for root in (self.pc_dir, self.phone_dir):
            addons(root, "Alpha", SPACED, "Blizzard_Skip")
            (Path(root) / "WTF" / "Account" / ACCOUNT).mkdir(parents=True)
        self.pc, self.phone = LocalSide(self.pc_dir), LocalSide(self.phone_dir)

    def planned(self, direction=None):
        return {(k.realm, k.character, k.addon): action for _, _, k, action, _ in sas.plan(self.pc, self.phone, direction)}

    def run_sync(self, **kwargs):
        lines = []
        code = sas.sync(self.pc, self.phone, say=lines.append, **kwargs)
        return code, lines


class ScopeTests(TwoFolders):
    def test_addon_missing_on_one_side_is_out(self):
        addons(self.pc_dir, "OnlyOnPc")
        put(self.pc_dir, ACCOUNT, "SavedVariables/OnlyOnPc.lua", "x", T)
        put(self.phone_dir, ACCOUNT, "SavedVariables/OnlyOnPhone.lua", "x", T)  # a save with no add-on folder at all
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "x", T)
        self.assertEqual(self.planned(), {(None, None, "Alpha"): TO_PHONE})

    def test_account_on_one_side_only_is_out_and_never_created(self):
        put(self.pc_dir, "pc-only", "SavedVariables/Alpha.lua", "x", T)
        put(self.phone_dir, "phone-only", "SavedVariables/Alpha.lua", "x", T)
        self.assertEqual(self.planned(), {})
        self.run_sync()
        self.assertFalse((Path(self.phone_dir) / "WTF" / "Account" / "pc-only").exists())
        self.assertFalse((Path(self.pc_dir) / "WTF" / "Account" / "phone-only").exists())

    def test_blizzard_addons_are_out(self):
        put(self.pc_dir, ACCOUNT, "SavedVariables/Blizzard_Skip.lua", "x", T)
        put(self.pc_dir, ACCOUNT, "91/Chr/SavedVariables/Blizzard_Skip.lua", "x", T)
        self.assertEqual(self.planned(), {})

    def test_files_that_are_not_addon_saves_are_out(self):
        for rel in ("config-cache.wtf", "bindings-cache.wtf", "macros-cache.txt", "91/Chr/layout-local.txt",
                    "91/Chr/cache.md5", "Alpha.lua", "91/Chr/Alpha.lua", "SavedVariables/Alpha.txt",
                    "91/Chr/SavedVariables/sub/Alpha.lua"):
            put(self.pc_dir, ACCOUNT, rel, "x", T)
        self.assertEqual(self.planned(), {})

    def test_bak_and_our_own_extra_files_are_out(self):
        for suffix in (".bak", ".before-sync", ".sync-part", ".phone-before-pc-copy"):
            put(self.pc_dir, ACCOUNT, f"SavedVariables/Alpha.lua{suffix}", "x", T)
            put(self.pc_dir, ACCOUNT, f"91/Chr/SavedVariables/Alpha.lua{suffix}", "x", T)
        self.assertEqual(self.planned(), {})
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "x", T)
        self.assertEqual(self.planned(), {(None, None, "Alpha"): TO_PHONE})

    def test_addon_folder_with_a_space_is_in(self):
        put(self.pc_dir, ACCOUNT, f"91/Chr/SavedVariables/{SPACED}.lua", "x", T)
        self.assertEqual(self.planned(), {("91", "Chr", SPACED): TO_PHONE})

    def test_account_wide_and_character_saves_of_one_addon_are_separate(self):
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "x", T)
        put(self.pc_dir, ACCOUNT, "91/Chr/SavedVariables/Alpha.lua", "x", T)
        self.assertEqual(set(self.planned()), {(None, None, "Alpha"), ("91", "Chr", "Alpha")})


class OutputTests(TwoFolders):
    def test_one_common_account_is_not_mentioned(self):
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "x", T)
        put(self.pc_dir, ACCOUNT, "91/Chr/SavedVariables/Alpha.lua", "x", T)
        _, lines = self.run_sync(dry_run=True)
        self.assertEqual(lines[0], "Alpha (account-wide): PC -> phone")
        self.assertEqual(lines[1], "Alpha (character 91/Chr): PC -> phone")
        self.assertNotIn(ACCOUNT, "\n".join(lines))
        self.assertNotIn("account 1", "\n".join(lines))

    def test_several_common_accounts_are_numbered_in_sorted_order(self):
        for root in (self.pc_dir, self.phone_dir):
            (Path(root) / "WTF" / "Account" / "000000#2").mkdir()
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "x", T)
        put(self.pc_dir, "000000#2", "SavedVariables/Alpha.lua", "x", T)
        _, lines = self.run_sync(dry_run=True)
        self.assertEqual(lines[0], "Alpha (account 1, account-wide): PC -> phone")  # "000000#2" sorts first
        self.assertEqual(lines[1], "Alpha (account 2, account-wide): PC -> phone")
        everything = "\n".join(lines)
        self.assertNotIn(ACCOUNT, everything)
        self.assertNotIn("000000#2", everything)

    def test_direction_skips_are_listed_and_counted(self):
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "x", T)
        put(self.phone_dir, ACCOUNT, f"SavedVariables/{SPACED}.lua", "y", T)
        _, lines = self.run_sync(direction=TO_PHONE, dry_run=True)
        self.assertEqual(lines[0], "Alpha (account-wide): PC -> phone")
        self.assertEqual(lines[1], f"{SPACED} (account-wide): phone -> PC skipped (--to-phone)")
        self.assertEqual(lines[-1], "dry run, nothing changed: 1 PC -> phone, 0 phone -> PC, 0 in sync, 0 conflicts, 1 skipped")

    def test_no_common_account_says_so(self):
        shutil.rmtree(Path(self.phone_dir) / "WTF")
        code, lines = self.run_sync()
        self.assertEqual(code, 0)
        self.assertIn("nothing to sync", lines[0])

    def test_errors_do_not_print_the_account_name(self):
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "x", T)

        class Failing(LocalSide):
            def store(self, account, rel, local, mtime):
                raise OSError(f"cannot write C:\\games\\{account}\\{rel}")

        with self.assertRaises(SystemExit) as caught:
            sas.sync(self.pc, Failing(self.phone_dir), say=lambda line: None)
        self.assertNotIn(ACCOUNT, str(caught.exception))
        self.assertIn("<account>", str(caught.exception))


class SyncTests(TwoFolders):
    """The whole sync between two temp folders, in both directions."""

    def setUp(self):
        super().setUp()
        # account-wide: PC newer, differing -> phone gets the PC copy, the old phone file is kept
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "pc-alpha", T + 100)
        put(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua", "phone-alpha", T)
        # character A: phone newer, differing, add-on with a space -> PC gets the phone copy
        put(self.pc_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua", "pc-space", T)
        put(self.phone_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua", "phone-space", T + 50)
        # character B only on the PC: its folder must be created on the phone
        put(self.pc_dir, ACCOUNT, "91/ChrB/SavedVariables/Alpha.lua", "pc-b", T)
        # character C: same content, different times -> in sync, untouched
        put(self.pc_dir, ACCOUNT, "91/ChrC/SavedVariables/Alpha.lua", "same", T)
        put(self.phone_dir, ACCOUNT, "91/ChrC/SavedVariables/Alpha.lua", "same", T + 7)
        # character D: same time, different content -> conflict, untouched
        put(self.pc_dir, ACCOUNT, "91/ChrD/SavedVariables/Alpha.lua", "pc-d", T)
        put(self.phone_dir, ACCOUNT, "91/ChrD/SavedVariables/Alpha.lua", "phone-d", T)
        # character E only on the phone: the PC gets its folder
        put(self.phone_dir, ACCOUNT, f"91/ChrE/SavedVariables/{SPACED}.lua", "phone-e", T)
        # out of scope, must stay exactly as it is
        put(self.pc_dir, ACCOUNT, "SavedVariables/Blizzard_Skip.lua", "pc-blizzard", T + 100)
        put(self.phone_dir, ACCOUNT, "SavedVariables/Blizzard_Skip.lua", "phone-blizzard", T)
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua.bak", "old-bak", T)
        put(self.pc_dir, ACCOUNT, "config-cache.wtf", "pc-config", T + 100)
        put(self.phone_dir, ACCOUNT, "config-cache.wtf", "phone-config", T)

    def test_both_directions_copy_content_and_keep_the_old_file(self):
        code, lines = self.run_sync()
        self.assertEqual(code, 1)  # the conflict
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua"), "pc-alpha")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua.before-sync"), "phone-alpha")
        sp = f"91/ChrA/SavedVariables/{SPACED}.lua"
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, sp), "phone-space")
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, sp + ".before-sync"), "pc-space")
        self.assertEqual(lines[-1], "done: 2 PC -> phone, 2 phone -> PC, 1 in sync, 1 conflicts, 0 skipped")

    def test_missing_character_folders_are_created_with_the_save(self):
        self.run_sync()
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "91/ChrB/SavedVariables/Alpha.lua"), "pc-b")
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, f"91/ChrE/SavedVariables/{SPACED}.lua"), "phone-e")
        # nothing was overwritten there, so there is nothing to keep
        self.assertFalse((Path(self.phone_dir) / "WTF/Account" / ACCOUNT / "91/ChrB/SavedVariables/Alpha.lua.before-sync").exists())

    def test_in_sync_and_conflict_files_are_left_alone(self):
        self.run_sync()
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, "91/ChrC/SavedVariables/Alpha.lua"), "same")
        self.assertEqual(mtime_of(self.phone_dir, ACCOUNT, "91/ChrC/SavedVariables/Alpha.lua"), T + 7)
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, "91/ChrD/SavedVariables/Alpha.lua"), "pc-d")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "91/ChrD/SavedVariables/Alpha.lua"), "phone-d")
        for side in (self.pc_dir, self.phone_dir):
            for sub in ("91/ChrC", "91/ChrD"):
                self.assertFalse((Path(side) / "WTF/Account" / ACCOUNT / sub / "SavedVariables/Alpha.lua.before-sync").exists())

    def test_nothing_out_of_scope_is_touched(self):
        self.run_sync()
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, "SavedVariables/Blizzard_Skip.lua"), "pc-blizzard")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Blizzard_Skip.lua"), "phone-blizzard")
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua.bak"), "old-bak")
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, "config-cache.wtf"), "pc-config")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "config-cache.wtf"), "phone-config")

    def test_a_copy_keeps_the_sources_modification_time(self):
        self.run_sync()
        self.assertEqual(mtime_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua"), T + 100)
        self.assertEqual(mtime_of(self.pc_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua"), T + 50)

    def test_no_temporary_files_are_left_behind(self):
        self.run_sync()
        for root in (self.pc_dir, self.phone_dir):
            leftovers = [n for _, _, names in os.walk(root) for n in names if n.endswith(".sync-part")]
            self.assertEqual(leftovers, [])

    def test_a_second_run_has_nothing_left_to_copy(self):
        self.run_sync()
        self.assertEqual({a for a in self.planned().values()}, {IN_SYNC, CONFLICT})
        before = (snapshot(self.pc_dir), snapshot(self.phone_dir))
        code, lines = self.run_sync()
        self.assertEqual(code, 1)  # the conflict is still there
        self.assertEqual((snapshot(self.pc_dir), snapshot(self.phone_dir)), before)
        self.assertEqual(lines[-1], "done: 0 PC -> phone, 0 phone -> PC, 5 in sync, 1 conflicts, 0 skipped")

    def test_the_backup_is_one_generation(self):
        self.run_sync()  # phone Alpha: "phone-alpha" kept, now holds "pc-alpha"
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "pc-alpha-2", T + 200)
        self.run_sync()
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua"), "pc-alpha-2")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua.before-sync"), "pc-alpha")

    def test_to_phone_only_copies_to_the_phone(self):
        before_pc = snapshot(self.pc_dir)
        self.run_sync(direction=TO_PHONE)
        self.assertEqual(snapshot(self.pc_dir), before_pc)
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua"), "pc-alpha")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua"), "phone-space")
        self.assertTrue((Path(self.phone_dir) / "WTF/Account" / ACCOUNT / "91/ChrB/SavedVariables/Alpha.lua").exists())

    def test_to_pc_only_copies_to_the_pc(self):
        before_phone = snapshot(self.phone_dir)
        self.run_sync(direction=TO_PC)
        self.assertEqual(snapshot(self.phone_dir), before_phone)
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua"), "phone-space")
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua"), "pc-alpha")
        self.assertTrue((Path(self.pc_dir) / "WTF/Account" / ACCOUNT / f"91/ChrE/SavedVariables/{SPACED}.lua").exists())

    def test_dry_run_changes_nothing_on_either_side(self):
        before = (snapshot(self.pc_dir), snapshot(self.phone_dir))
        code, lines = self.run_sync(dry_run=True)
        self.assertEqual((snapshot(self.pc_dir), snapshot(self.phone_dir)), before)  # folders, files, contents, times
        self.assertEqual(code, 1)
        self.assertIn("Alpha (account-wide): PC -> phone", lines)
        self.assertIn("Alpha (character 91/ChrB): PC -> phone", lines)
        self.assertEqual(lines[-1], "dry run, nothing changed: 2 PC -> phone, 2 phone -> PC, 1 in sync, 1 conflicts, 0 skipped")


class GameRunningTests(unittest.TestCase):
    class Stub:
        def __init__(self, name, running):
            self.name, self.running = name, running

        def game_running(self):
            return self.running

    def check(self, pc_running, phone_running, dry_run):
        lines = []
        sas.check_game_closed(self.Stub("PC", pc_running), self.Stub("phone", phone_running), dry_run, say=lines.append)
        return lines

    def test_nothing_running_is_fine(self):
        self.assertEqual(self.check(False, False, False), [])

    def test_phone_running_refuses(self):
        with self.assertRaises(SystemExit) as caught:
            self.check(False, True, False)
        self.assertIn("Close the game on the phone first.", str(caught.exception))

    def test_pc_running_refuses(self):
        with self.assertRaises(SystemExit) as caught:
            self.check(True, False, False)
        self.assertIn("Close the game on the PC first.", str(caught.exception))

    def test_dry_run_warns_and_goes_on(self):
        lines = self.check(True, True, True)
        self.assertEqual(len(lines), 2)
        self.assertTrue(all(line.startswith("warning:") and "out of date" in line for line in lines))

    def test_tasklist_names_are_matched_whole(self):
        out = '"System","4","Services","0","144 K"\r\n"Wow.exe","1234","Console","1","900,000 K"\r\n'
        self.assertEqual(sas.running_images(out), {"system", "wow.exe"})
        self.assertTrue({"wow.exe", "blizzarderror.exe"} & sas.running_images(out))
        self.assertFalse({"wow.exe"} & sas.running_images('"Wow.exe.bak","1","Console","1","1 K"\r\n'))

    def test_phone_game_is_found_in_the_process_arguments(self):
        running = "ARGS\n/system/bin/sh\nbox64 wine C:\\WoW\\Wow-ARM64.exe -launcher\nps -A -o ARGS\n"
        self.assertTrue(sas.phone_game_running(running))
        self.assertFalse(sas.phone_game_running("ARGS\n/system/bin/sh\nps -A -o ARGS\n"))


class FindAdbTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.exe = "adb.exe" if os.name == "nt" else "adb"

    def sdk(self, name):
        path = Path(self.tmp) / name / "platform-tools" / self.exe
        path.parent.mkdir(parents=True)
        path.write_text("")
        return str(Path(self.tmp) / name), str(path)

    def test_explicit_path_wins(self):
        _, exe = self.sdk("sdk")
        self.assertEqual(sas.find_adb(exe, {}, lambda name: "/on/path/adb"), exe)

    def test_path_comes_before_the_sdk(self):
        home, _ = self.sdk("sdk")
        self.assertEqual(sas.find_adb(None, {"ANDROID_HOME": home}, lambda name: "/on/path/adb"), "/on/path/adb")

    def test_android_home_then_sdk_root_then_local_app_data(self):
        home, home_exe = self.sdk("home")
        root, root_exe = self.sdk("root")
        local = Path(self.tmp) / "local"
        local_exe = local / "Android" / "Sdk" / "platform-tools" / self.exe
        local_exe.parent.mkdir(parents=True)
        local_exe.write_text("")
        nowhere = lambda name: None  # noqa: E731
        self.assertEqual(sas.find_adb(None, {"ANDROID_HOME": home, "ANDROID_SDK_ROOT": root}, nowhere), home_exe)
        self.assertEqual(sas.find_adb(None, {"ANDROID_SDK_ROOT": root}, nowhere), root_exe)
        self.assertEqual(sas.find_adb(None, {"LOCALAPPDATA": str(local)}, nowhere), str(local_exe))

    def test_missing_adb_is_a_clear_error(self):
        with self.assertRaises(SystemExit) as caught:
            sas.find_adb(None, {}, lambda name: None)
        self.assertIn("adb not found", str(caught.exception))
        with self.assertRaises(SystemExit) as caught:
            sas.find_adb(os.path.join(self.tmp, "nope"), {}, lambda name: None)
        self.assertIn("is not a file", str(caught.exception))


class MainTests(unittest.TestCase):
    def test_to_phone_and_to_pc_exclude_each_other(self):
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit) as caught:
            sas.main(["--to-phone", "--to-pc"])
        self.assertEqual(caught.exception.code, 2)

    def test_default_pc_dir_prefers_the_environment(self):
        self.assertEqual(sas.default_pc_dir({"WOW_FOREVER_DIR": "X:/wow"}), "X:/wow")


def _unix_tools_work():
    """AdbSide runs find, stat -c and sha256sum on the phone; here sh stands in for the phone's shell."""
    sh = shutil.which("sh")
    if not sh:
        return None
    with tempfile.TemporaryDirectory() as tmp:
        Path(tmp, "f.lua").write_text("x")
        probe = f"cd {quote(Path(tmp).as_posix())} && find . -type f -name '*.lua' -exec stat -c '%Y %s %n' {{}} + && sha256sum ./f.lua"
        done = subprocess.run([sh, "-c", probe], capture_output=True, text=True)
    return sh if done.returncode == 0 and "./f.lua" in done.stdout else None


SH = _unix_tools_work()


def finished(code=0, out="", err=""):
    return subprocess.CompletedProcess([], code, out, err)


class EmulatedPhone(AdbSide):
    """AdbSide with adb replaced by the local shell and file copies: tests the commands it builds, not a real phone."""

    def __init__(self, root):
        super().__init__("adb", Path(root).as_posix())

    def _run(self, *args):
        verb, rest = args[0], args[1:]
        if verb == "get-state":
            return finished(out="device\n")
        if verb == "shell":
            return subprocess.run([SH, "-c", rest[0]], capture_output=True, encoding="utf-8", errors="replace")
        if verb == "push":
            local, remote = rest
            if not Path(remote).parent.is_dir():
                return finished(1, err="adb: error: failed to copy: No such file or directory")
            self.deliver(local, remote)
            return finished(out="1 file pushed")
        if verb == "pull":
            shutil.copyfile(rest[0], rest[1])
            return finished(out="1 file pulled")
        raise AssertionError(args)

    def deliver(self, local, remote):
        shutil.copyfile(local, remote)
        os.utime(remote, (os.stat(local).st_mtime, os.stat(local).st_mtime))  # what adb push does


class CorruptingPhone(EmulatedPhone):
    def deliver(self, local, remote):
        Path(remote).write_text("garbage", encoding="utf-8")


@unittest.skipUnless(SH, "needs sh with GNU-style find, stat -c and sha256sum")
class AdbSideTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.pc_dir = os.path.join(self.tmp, "pc")
        self.phone_dir = os.path.join(self.tmp, "WoW Forever", "_forever_")  # a space in the path, like the real one
        for root in (self.pc_dir, self.phone_dir):
            addons(root, "Alpha", SPACED)
            (Path(root) / "WTF" / "Account" / ACCOUNT).mkdir(parents=True)
        self.pc, self.phone = LocalSide(self.pc_dir), EmulatedPhone(self.phone_dir)

    def test_the_phone_is_listed_and_hashed(self):
        put(self.phone_dir, ACCOUNT, f"91/Chr/SavedVariables/{SPACED}.lua", "hello", T)
        put(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua", "x", T + 5)
        self.phone.check()
        self.assertEqual(self.phone.accounts(), {ACCOUNT})
        self.assertEqual(self.phone.addons(), {"Alpha", SPACED})
        files = self.phone.lua_files(ACCOUNT)
        self.assertEqual(files[f"91/Chr/SavedVariables/{SPACED}.lua"], sas.Entry(T, 5))
        self.assertEqual(files["SavedVariables/Alpha.lua"], sas.Entry(T + 5, 1))
        sums = self.phone.sha256s(ACCOUNT, [f"91/Chr/SavedVariables/{SPACED}.lua", "SavedVariables/Alpha.lua"])
        self.assertEqual(sums[f"91/Chr/SavedVariables/{SPACED}.lua"], sas.sha256_file(
            Path(self.phone_dir) / "WTF/Account" / ACCOUNT / f"91/Chr/SavedVariables/{SPACED}.lua"))

    def test_a_missing_game_folder_is_reported(self):
        with self.assertRaises(SideError) as caught:
            EmulatedPhone(os.path.join(self.tmp, "nope")).check()
        self.assertIn("no game folder", str(caught.exception))

    def test_end_to_end_through_adb_commands(self):
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "pc-alpha", T + 100)
        put(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua", "phone-alpha", T)
        put(self.pc_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua", "pc-space", T)
        put(self.phone_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua", "phone-space", T + 50)
        put(self.pc_dir, ACCOUNT, "91/ChrB/SavedVariables/Alpha.lua", "pc-b", T)  # folder missing on the phone
        put(self.phone_dir, ACCOUNT, "91/ChrC/SavedVariables/Alpha.lua", "phone-c", T)  # folder missing on the PC
        put(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua.bak", "bak", T)
        lines = []
        self.assertEqual(sas.sync(self.pc, self.phone, say=lines.append), 0)
        self.assertEqual(lines[-1], "done: 2 PC -> phone, 2 phone -> PC, 0 in sync, 0 conflicts, 0 skipped")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua"), "pc-alpha")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua.before-sync"), "phone-alpha")
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua"), "phone-space")
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua.before-sync"), "pc-space")
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "91/ChrB/SavedVariables/Alpha.lua"), "pc-b")
        self.assertEqual(text_of(self.pc_dir, ACCOUNT, "91/ChrC/SavedVariables/Alpha.lua"), "phone-c")
        self.assertEqual(mtime_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua"), T + 100)
        self.assertEqual(mtime_of(self.pc_dir, ACCOUNT, f"91/ChrA/SavedVariables/{SPACED}.lua"), T + 50)
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua.bak"), "bak")
        self.assertEqual([n for _, _, names in os.walk(self.phone_dir) for n in names if n.endswith(".sync-part")], [])
        lines.clear()  # and now everything agrees
        self.assertEqual(sas.sync(self.pc, self.phone, say=lines.append), 0)
        self.assertEqual(lines[-1], "done: 0 PC -> phone, 0 phone -> PC, 4 in sync, 0 conflicts, 0 skipped")

    def test_dry_run_through_adb_changes_nothing(self):
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "pc-alpha", T + 100)
        put(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua", "phone-alpha", T)
        put(self.pc_dir, ACCOUNT, "91/ChrB/SavedVariables/Alpha.lua", "pc-b", T)
        before = (snapshot(self.pc_dir), snapshot(self.phone_dir))
        sas.sync(self.pc, self.phone, dry_run=True, say=lambda line: None)
        self.assertEqual((snapshot(self.pc_dir), snapshot(self.phone_dir)), before)

    def test_a_push_that_arrives_damaged_installs_nothing(self):
        put(self.pc_dir, ACCOUNT, "SavedVariables/Alpha.lua", "pc-alpha", T + 100)
        put(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua", "phone-alpha", T)
        with self.assertRaises(SystemExit) as caught:
            sas.sync(self.pc, CorruptingPhone(self.phone_dir), say=lambda line: None)
        self.assertIn("nothing was replaced", str(caught.exception))
        self.assertNotIn(ACCOUNT, str(caught.exception))
        self.assertEqual(text_of(self.phone_dir, ACCOUNT, "SavedVariables/Alpha.lua"), "phone-alpha")
        self.assertFalse((Path(self.phone_dir) / "WTF/Account" / ACCOUNT / "SavedVariables/Alpha.lua.before-sync").exists())
        self.assertFalse((Path(self.phone_dir) / "WTF/Account" / ACCOUNT / "SavedVariables/Alpha.lua.sync-part").exists())


if __name__ == "__main__":
    unittest.main()
