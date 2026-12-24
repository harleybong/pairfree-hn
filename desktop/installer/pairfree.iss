; Sonin's Windows installer (was PairFree-HN; the AppId and the single-instance mutex keep their old values so an upgrade over an old install keeps everything, while the exe, folder, shortcuts, Run entry and settings migrate to the Sonin name) (Inno Setup 6, free). Built by desktop/build-windows.ps1 and by .github/workflows/windows.yml,
; which pass the version from android/app/build.gradle.kts as /DMyAppVersion; the fallback below is only for a local run of
; ISCC on this file by hand.
;
; A per-user install (PrivilegesRequired=lowest): no administrator, the program goes to the user's own Programs folder, and
; the optional "start with Windows" entry is the current user's Run key, the same entry the program's own Settings toggle
; reads and writes (desktop/windows/.../AutoStart.kt). The settings file lives in %APPDATA%\Sonin, never beside the
; program, so an installed copy keeps its settings (desktop/app/.../Main.kt).

#define MyAppName "Sonin"
#define MyAppExeName "Sonin.exe"
#ifndef MyAppVersion
  #define MyAppVersion "3.0.1"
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
DefaultDirName={autopf}\Sonin
DefaultGroupName={#MyAppName}
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
OutputDir=..\dist
OutputBaseFilename=sonin-v{#MyAppVersion}-setup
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
Source: "..\dist\Sonin.exe"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
; The AppUserModelID is Sonin's toast identity: Windows reads the toast's name and icon from this shortcut.
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; AppUserModelID: "HarleyNascimento.Sonin"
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
Root: HKCU; Subkey: "Software\Microsoft\Windows\CurrentVersion\Run"; ValueType: string; ValueName: "Sonin"; ValueData: """{app}\{#MyAppExeName}"""; Flags: uninsdeletevalue; Tasks: startup

[InstallDelete]
; The pre-rename program and shortcuts, so an upgrade leaves only Sonin visible.
Type: files; Name: "{app}\PairFree.exe"
Type: files; Name: "{group}\PairFree.lnk"
Type: files; Name: "{group}\PairFree-HN.lnk"

[Code]
{ A pre-rename start-with-Windows entry keeps working under the new name: when the legacy Run value exists,
  the Sonin value takes over pointing at the installed Sonin.exe and the legacy value goes, whether or not the
  startup task was ticked this time. Uninstall removes both values. }
procedure MigrateDesktopShortcut(const DesktopDir: String);
var
  OldLink: String;
begin
  OldLink := '';
  if FileExists(DesktopDir + '\PairFree-HN.lnk') then
    OldLink := DesktopDir + '\PairFree-HN.lnk'
  else if FileExists(DesktopDir + '\PairFree.lnk') then
    OldLink := DesktopDir + '\PairFree.lnk';
  if OldLink <> '' then
  begin
    if not FileExists(DesktopDir + '\Sonin.lnk') then
      try
        CreateShellLink(DesktopDir + '\Sonin.lnk', 'Sonin',
          ExpandConstant('{app}\{#MyAppExeName}'), '', ExpandConstant('{app}'),
          ExpandConstant('{app}\{#MyAppExeName}'), 0, SW_SHOWNORMAL);
      except
      end;
    if FileExists(DesktopDir + '\Sonin.lnk') then
    begin
      DeleteFile(DesktopDir + '\PairFree-HN.lnk');
      DeleteFile(DesktopDir + '\PairFree.lnk');
    end;
  end;
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  Legacy: String;
begin
  if CurStep = ssPostInstall then
  begin
    MigrateDesktopShortcut(ExpandConstant('{userdesktop}'));
    MigrateDesktopShortcut(ExpandConstant('{commondesktop}'));
    if RegQueryStringValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'PairFree', Legacy) then
    begin
      RegWriteStringValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'Sonin',
        '"' + ExpandConstant('{app}') + '\{#MyAppExeName}"');
      RegDeleteValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'PairFree');
    end;
  end;
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
begin
  if CurUninstallStep = usPostUninstall then
  begin
    RegDeleteValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'Sonin');
    RegDeleteValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Run', 'PairFree');
  end;
end;

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:LaunchProgram,{#StringChange(MyAppName, '&', '&&')}}"; Flags: nowait postinstall skipifsilent
