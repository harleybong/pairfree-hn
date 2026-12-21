; Sonin's Windows installer (was PairFree-HN; exe, AppId, mutex, Run entry and settings folder keep their old names so an upgrade keeps everything) (Inno Setup 6, free). Built by desktop/build-windows.ps1 and by .github/workflows/windows.yml,
; which pass the version from android/app/build.gradle.kts as /DMyAppVersion; the fallback below is only for a local run of
; ISCC on this file by hand.
;
; A per-user install (PrivilegesRequired=lowest): no administrator, the program goes to the user's own Programs folder, and
; the optional "start with Windows" entry is the current user's Run key, the same entry the program's own Settings toggle
; reads and writes (desktop/windows/.../AutoStart.kt). The settings file lives in %APPDATA%\PairFree, never beside the
; program, so an installed copy keeps its settings (desktop/app/.../Main.kt).

#define MyAppName "Sonin"
#define MyAppExeName "PairFree.exe"
#ifndef MyAppVersion
  #define MyAppVersion "2.0.0"
#endif
#define MyAppPublisher "Sonin"
#define MyAppURL "https://github.com/harleybong/pairfree-hn"

[Setup]
AppId={{24E15281-BE47-42A6-B6DA-EECE6288F6F2}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
AppPublisherURL={#MyAppURL}
AppSupportURL={#MyAppURL}
AppUpdatesURL={#MyAppURL}
DefaultDirName={autopf}\PairFree-HN
DefaultGroupName={#MyAppName}
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
OutputDir=..\dist
OutputBaseFilename=pairfreehn-v{#MyAppVersion}-setup
Compression=lzma
SolidCompression=yes
WizardStyle=modern
SetupIconFile=..\app\PairFree.ico
UninstallDisplayIcon={app}\{#MyAppExeName}
MinVersion=10.0
; The running copy holds this mutex (AppWindow.kt). Without it, installing over a copy left in the tray
; replaced the file but the old process kept showing the old interface, and the post-install launch only
; brought that old window to the front. Setup now asks to close Sonin first.
AppMutex=Local\PairFree-single-instance
CloseApplications=yes
RestartApplications=no

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"
Name: "portuguese"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl"
Name: "spanish"; MessagesFile: "compiler:Languages\Spanish.isl"

[CustomMessages]
english.StartWithWindows=Start with Windows
portuguese.StartWithWindows=Iniciar junto com o Windows
spanish.StartWithWindows=Iniciar con Windows

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked
Name: "startup"; Description: "{cm:StartWithWindows}"; Flags: unchecked

[Files]
Source: "..\dist\PairFree.exe"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"
Name: "{group}\Sonin - Fones e Bluetooth"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=earbuds"
Name: "{group}\Sonin - Perfis dos fones"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=profiles"
Name: "{group}\Sonin - Automação dos fones"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=automation"
Name: "{group}\Sonin - Ajustes"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=settings"
Name: "{group}\Sonin - Earbuds and Bluetooth"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=earbuds"
Name: "{group}\Sonin - Earbud profiles"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=profiles"
Name: "{group}\Sonin - Earbud automation"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=automation"
Name: "{group}\Sonin - Settings"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=settings"
Name: "{group}\Sonin - Auriculares y Bluetooth"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=earbuds"
Name: "{group}\Sonin - Perfiles de auriculares"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=profiles"
Name: "{group}\Sonin - Automatización de auriculares"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=automation"
Name: "{group}\Sonin - Ajustes de Sonin"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=settings"
Name: "{userdesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Registry]
; The Run entry, in quotes so a path with spaces still starts; removed again on uninstall.
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "PairFree"; ValueData: """{app}\{#MyAppExeName}"""; Flags: uninsdeletevalue; Tasks: startup

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:LaunchProgram,{#StringChange(MyAppName, '&', '&&')}}"; Flags: nowait postinstall skipifsilent
