; Sonin's Windows installer (was PairFree-HN; the AppId and the single-instance mutex keep their old values so an upgrade over an old install keeps everything, while the exe, folder, shortcuts, Run entry and settings migrate to the Sonin name) (Inno Setup 6, free). Built by desktop/build-windows.ps1 and by .github/workflows/windows.yml,
; which pass the version from android/app/build.gradle.kts as /DMyAppVersion; the fallback below is only for a local run of
; ISCC on this file by hand.
;
; The installer asks whether Sonin is only for the current user or for all users, in the chosen
; language (Portuguese, English or Spanish). PrivilegesRequiredOverridesAllowed=dialog commandline is Inno Setup's
; scope choice; UsePreviousPrivileges and UsePreviousAppDir make an update keep the scope and folder
; already installed instead of silently switching or duplicating the install. The choice is real:
; {autopf}, {group} and {autodesktop} resolve to the current user's folders or the common folders,
; the optional start-with-Windows entry and the InstallScope marker are written under HKA (HKCU for
; only-me, HKLM for all users), and the uninstaller is registered for that same scope. Settings stay
; per Windows user in %APPDATA%\Sonin even for an all-users program install.

#define MyAppName "Sonin"
#define MyAppExeName "Sonin.exe"
#ifndef MyAppVersion
  #define MyAppVersion "3.3.2"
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
PrivilegesRequiredOverridesAllowed=dialog commandline
UsePreviousPrivileges=yes
UsePreviousAppDir=yes
UsePreviousGroup=yes
UsePreviousTasks=yes
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..\dist
OutputBaseFilename=sonin-v{#MyAppVersion}-setup
Compression=lzma
SolidCompression=yes
WizardStyle=modern
SetupIconFile=..\app\PairFree.ico
UninstallDisplayIcon={app}\{#MyAppExeName}
MinVersion=10.0
; The running copy holds the Local\PairFree-single-instance mutex (AppWindow.kt). There is deliberately
; no AppMutex prompt: PrepareToInstall closes the running copy itself, tray copy included, by posting
; its quit message and waiting for the mutex to go, so installing over a copy left in the tray never
; replaces the file under a process that keeps showing the old interface. CloseApplications stays as
; the Restart Manager fallback for anything else holding a file; the app ends for real on
; WM_QUERYENDSESSION instead of hiding to the tray.
CloseApplications=yes
RestartApplications=no

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"
Name: "portuguese"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl"
Name: "spanish"; MessagesFile: "compiler:Languages\Spanish.isl"

[Messages]
english.PrivilegesRequiredOverrideTitle=Select Setup Install Mode
english.PrivilegesRequiredOverrideInstruction=Select install mode
english.PrivilegesRequiredOverrideText1=%1 can be installed for all users (requires administrative privileges), or for the current user only.
english.PrivilegesRequiredOverrideText2=%1 can be installed for the current user only, or for all users (requires administrative privileges).
english.PrivilegesRequiredOverrideAllUsers=Install for &all users
english.PrivilegesRequiredOverrideAllUsersRecommended=Install for &all users (recommended)
english.PrivilegesRequiredOverrideCurrentUser=Install for the &current user only
english.PrivilegesRequiredOverrideCurrentUserRecommended=Install for the &current user only (recommended)
portuguese.PrivilegesRequiredOverrideTitle=Selecionar o modo de instalação
portuguese.PrivilegesRequiredOverrideInstruction=Selecione o modo de instalação
portuguese.PrivilegesRequiredOverrideText1=%1 pode ser instalado para todos os usuários (requer privilégios de administrador) ou só para o usuário atual.
portuguese.PrivilegesRequiredOverrideText2=%1 pode ser instalado só para o usuário atual ou para todos os usuários (requer privilégios de administrador).
portuguese.PrivilegesRequiredOverrideAllUsers=Instalar para &todos os usuários
portuguese.PrivilegesRequiredOverrideAllUsersRecommended=Instalar para &todos os usuários (recomendado)
portuguese.PrivilegesRequiredOverrideCurrentUser=Instalar só para o usuário &atual
portuguese.PrivilegesRequiredOverrideCurrentUserRecommended=Instalar só para o usuário &atual (recomendado)
spanish.PrivilegesRequiredOverrideTitle=Seleccionar el modo de instalación
spanish.PrivilegesRequiredOverrideInstruction=Seleccione el modo de instalación
spanish.PrivilegesRequiredOverrideText1=%1 puede instalarse para todos los usuarios (requiere privilegios de administrador) o solo para el usuario actual.
spanish.PrivilegesRequiredOverrideText2=%1 puede instalarse solo para el usuario actual o para todos los usuarios (requiere privilegios de administrador).
spanish.PrivilegesRequiredOverrideAllUsers=Instalar para &todos los usuarios
spanish.PrivilegesRequiredOverrideAllUsersRecommended=Instalar para &todos los usuarios (recomendado)
spanish.PrivilegesRequiredOverrideCurrentUser=Instalar solo para el usuario &actual
spanish.PrivilegesRequiredOverrideCurrentUserRecommended=Instalar solo para el usuario &actual (recomendado)

[CustomMessages]
english.StartWithWindows=Start with Windows
portuguese.StartWithWindows=Iniciar junto com o Windows
spanish.StartWithWindows=Iniciar con Windows
english.ScopeSwitchBlocked=Sonin is already installed for the other scope (current user or all users). Uninstall the existing copy before installing in this scope; your settings are kept.
portuguese.ScopeSwitchBlocked=O Sonin já está instalado para o outro escopo (usuário atual ou todos os usuários). Desinstale a cópia existente antes de instalar neste escopo; suas configurações são mantidas.
spanish.ScopeSwitchBlocked=Sonin ya está instalado para el otro alcance (usuario actual o todos los usuarios). Desinstala la copia existente antes de instalar en este alcance; tus ajustes se conservan.
english.CloseRunningFailed=Sonin is running and did not close. Close it from its tray icon and run Setup again; nothing was installed.
portuguese.CloseRunningFailed=O Sonin está aberto e não fechou. Feche pelo ícone da bandeja e execute o instalador de novo; nada foi instalado.
spanish.CloseRunningFailed=Sonin está abierto y no se cerró. Ciérralo desde su icono de la bandeja y ejecuta el instalador otra vez; no se instaló nada.

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked
Name: "startup"; Description: "{cm:StartWithWindows}"; Flags: unchecked

[Files]
Source: "..\dist\Sonin.exe"; DestDir: "{app}"; Flags: ignoreversion

[Icons]
; The AppUserModelID is Sonin's toast identity: Windows reads the toast's name and icon from this shortcut.
Name: "{autoprograms}\{#MyAppName}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; AppUserModelID: "HarleyNascimento.Sonin"
Name: "{autoprograms}\{#MyAppName}\Sonin - Fones e Bluetooth"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=earbuds"; Languages: portuguese
Name: "{autoprograms}\{#MyAppName}\Sonin - Perfis dos fones"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=profiles"; Languages: portuguese
Name: "{autoprograms}\{#MyAppName}\Sonin - Automação dos fones"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=automation"; Languages: portuguese
Name: "{autoprograms}\{#MyAppName}\Sonin - Ajustes"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=settings"; Languages: portuguese
Name: "{autoprograms}\{#MyAppName}\Sonin - Earbuds and Bluetooth"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=earbuds"; Languages: english
Name: "{autoprograms}\{#MyAppName}\Sonin - Earbud profiles"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=profiles"; Languages: english
Name: "{autoprograms}\{#MyAppName}\Sonin - Earbud automation"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=automation"; Languages: english
Name: "{autoprograms}\{#MyAppName}\Sonin - Settings"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=settings"; Languages: english
Name: "{autoprograms}\{#MyAppName}\Sonin - Auriculares y Bluetooth"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=earbuds"; Languages: spanish
Name: "{autoprograms}\{#MyAppName}\Sonin - Perfiles de auriculares"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=profiles"; Languages: spanish
Name: "{autoprograms}\{#MyAppName}\Sonin - Automatización de auriculares"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=automation"; Languages: spanish
Name: "{autoprograms}\{#MyAppName}\Sonin - Ajustes de Sonin"; Filename: "{app}\{#MyAppExeName}"; Parameters: "--tab=settings"; Languages: spanish
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; AppUserModelID: "HarleyNascimento.Sonin"; Tasks: desktopicon

[Registry]
; HKA is HKCU for an only-me install and HKLM for an all-users install. The marker lets the program
; respect the installed scope during its own update check; the Run entry follows the same scope.
; No uninsdeletevalue here: the uninstaller removes the marker and the Run entry only when they
; belong to the copy being uninstalled (its folder), never another copy's.
Root: HKA; Subkey: "Software\Sonin"; ValueType: string; ValueName: "InstallScope"; ValueData: "{code:GetInstallScope}"
Root: HKA; Subkey: "Software\Sonin"; ValueType: string; ValueName: "InstallDir"; ValueData: "{app}"

[InstallDelete]
; The pre-rename program and shortcuts, so an upgrade leaves only Sonin visible.
Type: files; Name: "{app}\PairFree.exe"
Type: files; Name: "{autoprograms}\{#MyAppName}\PairFree.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\PairFree-HN.lnk"
; The pre-rename Start Menu group, whole: the Sonin group replaces it.
Type: files; Name: "{autoprograms}\PairFree-HN\*.lnk"
Type: files; Name: "{autoprograms}\PairFree\*.lnk"
Type: dirifempty; Name: "{autoprograms}\PairFree-HN"
Type: dirifempty; Name: "{autoprograms}\PairFree"
; Function shortcuts of every language from an older install: only the chosen language's four
; are written back by [Icons], never all twelve again.
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Fones e Bluetooth.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Perfis dos fones.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Automação dos fones.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Ajustes.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Earbuds and Bluetooth.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Earbud profiles.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Earbud automation.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Settings.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Auriculares y Bluetooth.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Perfiles de auriculares.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Automatización de auriculares.lnk"
Type: files; Name: "{autoprograms}\{#MyAppName}\Sonin - Ajustes de Sonin.lnk"

[Code]
const
  UninstallKey = 'Software\Microsoft\Windows\CurrentVersion\Uninstall\' +
    '{24E15281-BE47-42A6-B6DA-EECE6288F6F2}_is1';
  RunKey = 'Software\Microsoft\Windows\CurrentVersion\Run';
  ApprovedKey = 'Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run';

var
  { The folder the previous install is in, when it is a pre-rename folder to migrate away from. }
  LegacyAppDir: String;

function FindWindowW(lpClassName: String; lpWindowName: Integer): Integer;
  external 'FindWindowW@user32.dll stdcall';
function PostMessageW(hWnd: Integer; Msg: Cardinal; wParam: Integer; lParam: Integer): Boolean;
  external 'PostMessageW@user32.dll stdcall';

{ Closes the running copy for real, tray copy included: its own quit message (WM_QUIT_APP in
  AppWindow.kt), then a wait for the single-instance mutex to go. True when no copy is running.
  The close button's tray choice cannot turn this into hiding, and no prompt is left for the user
  to hunt for a tray icon. }
function CloseRunningCopy: Boolean;
var
  Window: Integer;
  Waited: Integer;
begin
  Result := True;
  if not CheckForMutexes('Local\PairFree-single-instance') then
    Exit;
  Window := FindWindowW('PairFreeWindow', 0);
  if Window <> 0 then
    PostMessageW(Window, $8003, 0, 0);
  Waited := 0;
  while CheckForMutexes('Local\PairFree-single-instance') and (Waited < 40) do
  begin
    Sleep(250);
    Waited := Waited + 1;
  end;
  Result := not CheckForMutexes('Local\PairFree-single-instance');
end;

{ Before any file is copied, the running copy goes. When it will not close, Setup stops with the
  reason in the chosen language instead of installing under it. }
function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  Result := '';
  if not CloseRunningCopy then
    Result := ExpandConstant('{cm:CloseRunningFailed}');
end;

function InitializeUninstall: Boolean;
begin
  Result := CloseRunningCopy;
  if not Result then
    MsgBox(ExpandConstant('{cm:CloseRunningFailed}'), mbError, MB_OK);
end;

{ Where a relaunched copy opens: back where the user left it, as the update asked. }
function RelaunchParam: String;
begin
  Result := '--restarted';
  if Pos('/SONINRELAUNCHTRAY', Uppercase(GetCmdTail)) > 0 then
    Result := Result + ' --tray'
  else if Pos('/SONINRELAUNCHMINIMIZED', Uppercase(GetCmdTail)) > 0 then
    Result := Result + ' --minimized'
  else if Pos('/SONINRELAUNCHSHOW', Uppercase(GetCmdTail)) > 0 then
    Result := Result + ' --show';
end;

function SamePath(const A, B: String): Boolean;
begin
  Result := CompareText(RemoveBackslashUnlessRoot(A), RemoveBackslashUnlessRoot(B)) = 0;
end;

{ True when the Run value [ValueName] in [Root] starts the copy in [AppDir], under either name.
  Another copy's entry (a portable one, the other scope) is never touched. }
function RunValueIsOurs(const Root: Integer; const ValueName, AppDir: String): Boolean;
var
  Value: String;
begin
  Result := False;
  if RegQueryStringValue(Root, RunKey, ValueName, Value) then
  begin
    Value := Trim(Value);
    if (Length(Value) > 1) and (Value[1] = '"') then
      Value := Copy(Value, 2, Pos('"', Copy(Value, 2, Length(Value))) - 1);
    Result := SamePath(Value, AppDir + '\{#MyAppExeName}')
      or SamePath(Value, AppDir + '\PairFree.exe');
  end;
end;

{ The folder the existing install of this scope is in, from its uninstall entry or scope marker. }
function PreviousAppDir: String;
var
  Value: String;
begin
  Result := '';
  if RegQueryStringValue(HKA, UninstallKey, 'InstallLocation', Value) then
    Result := Value
  else if RegQueryStringValue(HKA, 'Software\Sonin', 'InstallDir', Value) then
    Result := Value;
end;

{ Starts the copy already installed, so a blocked silent update leaves Sonin running as it was. }
procedure RelaunchExisting;
var
  Dir: String;
  ResultCode: Integer;
begin
  if Pos('/SONINRELAUNCH', Uppercase(GetCmdTail)) = 0 then
    Exit;
  Dir := '';
  if not RegQueryStringValue(HKCU, UninstallKey, 'InstallLocation', Dir) then
    RegQueryStringValue(HKLM, UninstallKey, 'InstallLocation', Dir);
  if (Dir <> '') and FileExists(Dir + '\{#MyAppExeName}') then
    ExecAsOriginalUser(Dir + '\{#MyAppExeName}', RelaunchParam, '',
      SW_SHOWNORMAL, ewNoWait, ResultCode);
end;

function InitializeSetup: Boolean;
var
  PerUser, AllUsers: Boolean;
  Waited: Integer;
  Previous: String;
  Base: String;
begin
  Result := True;
  PerUser := RegKeyExists(HKCU, UninstallKey);
  AllUsers := RegKeyExists(HKLM, UninstallKey) or RegKeyExists(HKLM32, UninstallKey);
  if (PerUser and AllUsers) or (IsAdminInstallMode and PerUser and not AllUsers)
     or ((not IsAdminInstallMode) and AllUsers and not PerUser) then
  begin
    { Even a silent update says why it was blocked: the app launches it without
      /SUPPRESSMSGBOXES for exactly this, and the running copy comes back. }
    MsgBox(ExpandConstant('{cm:ScopeSwitchBlocked}'), mbError, MB_OK);
    RelaunchExisting;
    Result := False;
    Exit;
  end;
  { An upgrade over a pre-rename folder migrates to the Sonin folder beside it instead of
    keeping the old name forever through UsePreviousAppDir. }
  LegacyAppDir := '';
  Previous := PreviousAppDir;
  if Previous <> '' then
  begin
    Base := ExtractFileName(RemoveBackslashUnlessRoot(Previous));
    if (CompareText(Base, 'PairFree-HN') = 0) or (CompareText(Base, 'PairFree') = 0) then
      LegacyAppDir := RemoveBackslashUnlessRoot(Previous);
  end;
  if WizardSilent and (Pos('/SONINRELAUNCH', Uppercase(GetCmdTail)) > 0) then
  begin
    Waited := 0;
    while CheckForMutexes('Local\PairFree-single-instance') and (Waited < 40) do
    begin
      Sleep(250);
      Waited := Waited + 1;
    end;
  end;
end;

procedure InitializeWizard;
begin
  if LegacyAppDir <> '' then
  begin
    WizardForm.DirEdit.Text := ExtractFileDir(LegacyAppDir) + '\{#MyAppName}';
    if (CompareText(WizardForm.GroupEdit.Text, 'PairFree-HN') = 0)
       or (CompareText(WizardForm.GroupEdit.Text, 'PairFree') = 0) then
      WizardForm.GroupEdit.Text := '{#MyAppName}';
  end;
end;

function GetInstallScope(Param: String): String;
begin
  if IsAdminInstallMode then
    Result := 'all'
  else
    Result := 'user';
end;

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

{ Start-with-Windows: the installer only ever turns it on or keeps it as it is, never off. An
  entry switched on in the app is the user's choice and survives every install, silent or through
  the wizard with the task unticked; turning it off is done in the app or in Windows' own Startup
  settings, whose StartupApproved switch is preserved exactly, including across the pre-rename
  migration. Another copy's entry is left alone. }
procedure ApplyAutoStart;
var
  AppDir: String;
  LegacyOurs, SoninOurs: Boolean;
  Approved: AnsiString;
begin
  AppDir := ExpandConstant('{app}');
  LegacyOurs := RunValueIsOurs(HKA, 'PairFree', AppDir)
    or ((LegacyAppDir <> '') and RunValueIsOurs(HKA, 'PairFree', LegacyAppDir));
  SoninOurs := RunValueIsOurs(HKA, 'Sonin', AppDir)
    or ((LegacyAppDir <> '') and RunValueIsOurs(HKA, 'Sonin', LegacyAppDir));
  if IsTaskSelected('startup') then
  begin
    { Ticked here: on, and Windows' own switch on with it. }
    RegWriteStringValue(HKA, RunKey, 'Sonin', '"' + AppDir + '\{#MyAppExeName}"');
    if LegacyOurs then
      RegDeleteValue(HKA, RunKey, 'PairFree');
    RegDeleteValue(HKA, ApprovedKey, 'Sonin');
    RegDeleteValue(HKA, ApprovedKey, 'PairFree');
  end
  else if LegacyOurs then
  begin
    { The pre-rename entry keeps working under the Sonin name, with its StartupApproved state
      carried over instead of silently switched back on. }
    RegWriteStringValue(HKA, RunKey, 'Sonin', '"' + AppDir + '\{#MyAppExeName}"');
    if RegQueryBinaryValue(HKA, ApprovedKey, 'PairFree', Approved) then
      RegWriteBinaryValue(HKA, ApprovedKey, 'Sonin', Approved);
    RegDeleteValue(HKA, RunKey, 'PairFree');
    RegDeleteValue(HKA, ApprovedKey, 'PairFree');
  end
  else if SoninOurs then
  begin
    { Already on, switched on in the app or by an earlier install: only the path is refreshed
      for a folder that moved. The entry and its StartupApproved state stay as the user left them. }
    RegWriteStringValue(HKA, RunKey, 'Sonin', '"' + AppDir + '\{#MyAppExeName}"');
  end;
end;

{ The pre-rename folder an upgrade migrated away from: its program and uninstaller go, and the
  folder itself when nothing else is in it. Anything else the user kept there stays. }
procedure CleanLegacyAppDir;
begin
  if (LegacyAppDir = '') or SamePath(LegacyAppDir, ExpandConstant('{app}')) then
    Exit;
  DeleteFile(LegacyAppDir + '\PairFree.exe');
  DeleteFile(LegacyAppDir + '\{#MyAppExeName}');
  DeleteFile(LegacyAppDir + '\unins000.exe');
  DeleteFile(LegacyAppDir + '\unins000.dat');
  DeleteFile(LegacyAppDir + '\unins000.msg');
  RemoveDir(LegacyAppDir);
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  ResultCode: Integer;
begin
  if CurStep = ssPostInstall then
  begin
    MigrateDesktopShortcut(ExpandConstant('{autodesktop}'));
    ApplyAutoStart;
    CleanLegacyAppDir;
  end;
  if (CurStep = ssDone) and WizardSilent
     and (Pos('/SONINRELAUNCH', Uppercase(GetCmdTail)) > 0) then
    ExecAsOriginalUser(ExpandConstant('{app}\{#MyAppExeName}'), RelaunchParam, '',
      SW_SHOWNORMAL, ewNoWait, ResultCode);
end;

procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
var
  AppDir, MarkerDir: String;
begin
  if CurUninstallStep = usPostUninstall then
  begin
    AppDir := ExpandConstant('{app}');
    { Only this copy's entries go: a Run value or scope marker pointing at another copy
      (portable, or the other scope) belongs to that copy and stays. }
    if RunValueIsOurs(HKA, 'Sonin', AppDir) then
    begin
      RegDeleteValue(HKA, RunKey, 'Sonin');
      RegDeleteValue(HKA, ApprovedKey, 'Sonin');
    end;
    if RunValueIsOurs(HKA, 'PairFree', AppDir) then
    begin
      RegDeleteValue(HKA, RunKey, 'PairFree');
      RegDeleteValue(HKA, ApprovedKey, 'PairFree');
    end;
    if RegQueryStringValue(HKA, 'Software\Sonin', 'InstallDir', MarkerDir)
       and SamePath(MarkerDir, AppDir) then
    begin
      RegDeleteValue(HKA, 'Software\Sonin', 'InstallScope');
      RegDeleteValue(HKA, 'Software\Sonin', 'InstallDir');
    end;
  end;
end;

[Run]
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:LaunchProgram,{#StringChange(MyAppName, '&', '&&')}}"; Flags: nowait postinstall skipifsilent runasoriginaluser
