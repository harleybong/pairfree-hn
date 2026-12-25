"""Platform and installer invariants of the desktop apps (Sonin 3.0.4 round).

These are source checks for behaviour that only a real Windows or Linux
desktop can exercise end to end: the tray coming back after Explorer
restarts, the single-instance mutex being taken before any migration, the
860x720 client area, the installer's scope and autostart ownership rules.
They pin the mechanisms so a later edit cannot quietly drop one.
"""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def read(relative):
    return (ROOT / relative).read_text(encoding="utf-8")


class VersionTest(unittest.TestCase):
    def test_every_version_place_agrees(self):
        gradle = read("android/app/build.gradle.kts")
        version = re.search(r'versionName = "(\d+\.\d+\.\d+)"', gradle).group(1)
        x, y, z = (int(part) for part in version.split("."))
        self.assertIn(f"versionCode = {x * 1_000_000 + y * 1_000 + z}", gradle)
        self.assertIn(f'APP_VERSION = "{version}"', read("desktop/shell/src/commonMain/kotlin/AppVersion.kt"))
        self.assertIn(f'#define MyAppVersion "{version}"', read("desktop/installer/pairfree.iss"))
        self.assertIn(f'Version="{version}.0"', read("desktop/store/AppxManifest.xml"))
        self.assertIn(f"Sonin {version} becomes {version}.0", read("desktop/store/AppxManifest.xml"))
        self.assertIn(f"({version} becomes {version}.0)", read("desktop/store/build-msix.ps1"))
        self.assertIn(f"Latest release: v{version}", read("README.md"))
        script = read("tools/install_linux.sh")
        self.assertIn(f"RELEASE_VERSION={version}", script)
        self.assertIn(f"/pairfree-hn/v{version}/tools/install_linux.sh", script)


class WindowsPlatformTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.window = read("desktop/windows/src/mingwX64Main/kotlin/AppWindow.kt")
        cls.main = read("desktop/app/src/mingwX64Main/kotlin/Main.kt")
        cls.update = read("desktop/windows/src/mingwX64Main/kotlin/SelfUpdate.kt")
        cls.autostart = read("desktop/windows/src/mingwX64Main/kotlin/AutoStart.kt")
        cls.channel = read("desktop/windows/src/mingwX64Main/kotlin/InstallChannelWindows.kt")

    def test_tray_returns_after_explorer_restart_and_add_is_checked(self):
        self.assertIn('"TaskbarCreated"', self.window)
        self.assertIn("ensureTray()", self.window)
        self.assertIn("trayCall(NIM_ADD.convert(), tip)", self.window)
        self.assertIn("State.trayAdded = trayCall(NIM_MODIFY.convert(), tip) || trayCall(NIM_ADD.convert(), tip)", self.window)

    def test_mutex_before_migration_and_section_is_forwarded(self):
        self.assertLess(self.main.index("acquireSingleInstance"), self.main.index("migrateProgramName"))
        self.assertLess(self.main.index("acquireSingleInstance"), self.main.index("afterUpdateCleanUp"))
        self.assertIn("sectionCode(section).toULong()", self.window)
        self.assertIn("app?.openSection(it)", self.window)

    def test_client_area_860x720_and_position_clamped_and_kept(self):
        self.assertIn("rect.right = (860 * scale).toInt()", self.window)
        self.assertIn("rect.bottom = (720 * scale).toInt()", self.window)
        self.assertIn("AdjustWindowRectExForDpi", self.window)
        self.assertIn("clampedPosition(saved[0], saved[1], ww, wh)", self.window)
        self.assertIn("GetWindowPlacement", self.window)
        # Hiding and quitting both save the place first.
        self.assertIn("private fun hideToTray(window: HWND?) {\n    saveBounds(window)", self.window)
        self.assertIn("WM_QUIT_APP -> { saveBounds(window)", self.window)

    def test_tray_click_brings_to_front_and_menu_ampersand_escaped(self):
        self.assertIn("WM_LBUTTONUP.toUInt(), WM_LBUTTONDBLCLK.toUInt() -> showWindow(window)", self.window)
        self.assertIn('text.replace("&", "&&")', self.window)

    def test_system_language_by_prefix(self):
        language = read("desktop/windows/src/mingwX64Main/kotlin/SystemLanguage.kt")
        self.assertIn("GetUserDefaultLocaleName", language)
        self.assertIn("substringBefore('-')", language)
        # The host hands the tag to the shared UI, so reselecting "same as the
        # computer" reads it again instead of falling back to English.
        self.assertIn("override fun systemLanguageTag()", self.window)

    def test_update_progress_cancel_write_and_start_failure(self):
        self.assertIn("onProgress", self.update)
        self.assertIn("isCancelled", self.update)
        self.assertIn('reason(language, "write")', self.update)
        self.assertIn('reason(language, "start")', self.update)
        self.assertNotIn("/SUPPRESSMSGBOXES /", self.update.split("ShellExecuteW(")[-1])

    def test_scope_marker_tied_to_folder(self):
        self.assertIn('"InstallDir"', self.channel)
        self.assertIn("sameFolder(dir, programPath", self.channel)

    def test_autostart_startup_approved_and_all_users(self):
        self.assertIn("StartupApproved", self.autostart)
        self.assertIn("approvedOff", self.autostart)
        self.assertIn("GITHUB_ALL_USERS", self.autostart)


class LinuxPlatformTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.window = read("desktop/linux/src/linuxX64Main/kotlin/AppWindow.kt")
        cls.main = read("desktop/app/src/linuxX64Main/kotlin/Main.kt")
        cls.update = read("desktop/linux/src/linuxX64Main/kotlin/SelfUpdate.kt")

    def test_window_860_and_start_and_minimize_and_close_question(self):
        self.assertIn("gtk_window_set_default_size(window.reinterpret(), 860, 720)", self.window)
        self.assertIn("startsInTray()", self.window)
        self.assertIn("gtk_window_minimize", self.window)
        self.assertIn("GDK_TOPLEVEL_STATE_MINIMIZED", self.window)
        self.assertIn("askCloseAction()", self.window)
        self.assertIn("closeQuestion", self.window)

    def test_second_start_forwards_section_without_migrating(self):
        self.assertIn("G_APPLICATION_HANDLES_COMMAND_LINE", self.window)
        self.assertIn("g_application_get_is_remote", self.window)
        self.assertIn("settingsProvider", self.main)
        self.assertIn("onPrimaryStart", self.main)

    def test_system_language_by_prefix(self):
        language = read("desktop/linux/src/linuxX64Main/kotlin/SystemLanguage.kt")
        for name in ("LANGUAGE", "LC_ALL", "LC_MESSAGES", "LANG"):
            self.assertIn(f'env("{name}")', language)
        self.assertIn("substringBefore('-')", language)
        self.assertIn("override fun systemLanguageTag()", self.window)

    def test_update_progress_and_cancel(self):
        self.assertIn("runCancellable", self.update)
        self.assertIn("expectedSize", self.update)
        self.assertIn('reason(language, "cancelled")', self.update)


class InstallerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.iss = read("desktop/installer/pairfree.iss")

    def test_function_shortcuts_only_chosen_language(self):
        icons = [line for line in self.iss.splitlines() if line.startswith("Name:") and "Sonin - " in line]
        self.assertEqual(len(icons), 12)
        for language in ("portuguese", "english", "spanish"):
            self.assertEqual(sum(f"Languages: {language}" in line for line in icons), 4, language)

    def test_legacy_folder_and_group_migrate(self):
        self.assertIn("LegacyAppDir", self.iss)
        self.assertIn("CleanLegacyAppDir", self.iss)
        self.assertIn(r"{autoprograms}\PairFree-HN\*.lnk", self.iss)
        self.assertIn('Type: dirifempty; Name: "{autoprograms}\\PairFree-HN"', self.iss)

    def test_autostart_single_source_and_owner_checked(self):
        self.assertIn("procedure ApplyAutoStart", self.iss)
        self.assertIn("RunValueIsOurs", self.iss)
        self.assertIn("StartupApproved", self.iss)
        # The Run entry is written in code only, not also by [Registry].
        registry = self.iss.split("[Registry]")[1].split("[InstallDelete]")[0]
        self.assertNotIn("CurrentVersion\\Run", registry)
        self.assertNotIn("Flags: uninsdeletevalue", registry)

    def test_uninstaller_checks_owner(self):
        uninstall = self.iss.split("procedure CurUninstallStepChanged")[1]
        self.assertIn("RunValueIsOurs(HKA, 'Sonin', AppDir)", uninstall)
        self.assertIn("SamePath(MarkerDir, AppDir)", uninstall)

    def test_silent_blocked_update_says_why_and_relaunches(self):
        initialize = self.iss.split("function InitializeSetup")[1].split("procedure InitializeWizard")[0]
        self.assertIn("MsgBox(ExpandConstant('{cm:ScopeSwitchBlocked}')", initialize)
        self.assertNotIn("if not WizardSilent then", initialize)
        self.assertIn("RelaunchExisting", initialize)


if __name__ == "__main__":
    unittest.main()
