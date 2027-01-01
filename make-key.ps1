# Makes the key that signs the release builds of the app, once. Run it in a terminal, in the folder of this project:
#   powershell -ExecutionPolicy Bypass -File make-key.ps1
# Without the key and its password, a new version can't be installed over an old one: keep a copy of both.
param([string]$Folder = "$PSScriptRoot\key")
$ErrorActionPreference = "Stop"
$key = Join-Path $Folder "buizenbak-release.p12"
$info = Join-Path $Folder "key.properties"
$keytool = "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe"

function Read-Password([string]$Question) {
    $typed = Read-Host $Question -AsSecureString
    (New-Object System.Net.NetworkCredential("", $typed)).Password
}

if (Test-Path $key) { Write-Host "There is a key already, nothing changed: $key"; exit 1 }
if (-not (Test-Path $keytool)) { Write-Host "Android Studio not found: $keytool"; exit 1 }
$password = Read-Password "Choose a password for the key (at least 8 characters)"
if ($password -cnotmatch '^[!-~]{8,}$') {
    Write-Host "Nothing made: use at least 8 characters, only letters without accents, digits and signs, no spaces"; exit 1
}
if ($password -cne (Read-Password "The same password again")) { Write-Host "Nothing made: the two passwords are not the same"; exit 1 }

New-Item -ItemType Directory -Force $Folder | Out-Null
$env:KEY_PASSWORD = $password       # not on the command line, where other programs can see it
try {
    & $keytool -genkeypair -storetype PKCS12 -keystore $key -alias buizenbak -keyalg RSA -keysize 4096 -validity 20000 `
        -dname "CN=Buizenbak" -storepass:env KEY_PASSWORD
    if ($LASTEXITCODE -ne 0) { Write-Host "Making the key failed"; exit 1 }
} finally {
    $env:KEY_PASSWORD = $null
}
[IO.File]::WriteAllText($info, "password=" + $password.Replace("\", "\\") + "`n")
Write-Host "`nReady. The key:          $key"
Write-Host "Its password, readable:  $info"
Write-Host "Keep a copy of both outside this computer, and never put them on GitHub. ""git clean -x"" deletes them."
