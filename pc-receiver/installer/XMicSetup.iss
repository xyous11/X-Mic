#define MyAppName "X Mic"
#define MyAppVersion "1.4.0"
#define MyAppPublisher "Xyous (IG: @dwv4.life | Discord: @xyous)"
#define MyAppURL "https://github.com/xyous11/X-Mic"
#define MyAppExeName "XMic.Receiver.exe"

[Setup]
AppId={{8D6E4A2B-9A14-4C9E-B2D7-5C6A9E44F110}
AppName={#MyAppName}
AppVersion={#MyAppVersion}
AppPublisher={#MyAppPublisher}
AppPublisherURL={#MyAppURL}
AppSupportURL={#MyAppURL}
DefaultDirName={autopf}\{#MyAppName}
DirExistsWarning=no
DefaultGroupName={#MyAppName}
LicenseFile=..\..\LICENSE
OutputDir=..\..\dist\windows-setup
OutputBaseFilename=XMic-Setup-v1.4.0
SetupIconFile=..\XMic.Receiver\Assets\xmic.ico
UninstallDisplayIcon={app}\{#MyAppExeName}
Compression=lzma
SolidCompression=yes
WizardStyle=modern
PrivilegesRequired=admin
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"
Name: "installdriver"; Description: "Install Virtual Microphone Driver (keeps your speakers as default output)"; GroupDescription: "Audio Driver:"

[Files]
Source: "..\..\dist\windows-v2\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"
Name: "{group}\Uninstall {#MyAppName}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#MyAppName}"; Filename: "{app}\{#MyAppExeName}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#MyAppExeName}"; Parameters: "--install-driver"; WorkingDir: "{app}"; Tasks: installdriver; StatusMsg: "Installing Virtual Microphone Driver and preserving speaker output..."; Flags: waituntilterminated
Filename: "{app}\{#MyAppExeName}"; Description: "{cm:LaunchProgram,{#StringChange(MyAppName, '&', '&&')}}"; WorkingDir: "{app}"; Flags: nowait postinstall skipifsilent runasoriginaluser

[UninstallRun]
Filename: "{app}\{#MyAppExeName}"; Parameters: "--uninstall-driver"; RunOnceId: "UninstallXMicDriver"; Flags: waituntilterminated

[UninstallDelete]
Type: filesandordirs; Name: "{app}"
