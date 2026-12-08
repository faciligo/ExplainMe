<#
  Compile dans Docker (aucune installation d'Android Studio nécessaire).

  Usage :  .\build.ps1                  -> APK de debug dans .\out\
           .\build.ps1 bundleRelease    -> bundle .aab signé, pour le Play Store
           .\build.ps1 test             -> lance les tests unitaires
#>
param([string]$Task = "assembleDebug")

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot

if ($Task -eq "bundleRelease" -and -not (Test-Path "$root\keystore.properties")) {
    throw "keystore.properties absent : la clé de publication est introuvable, le bundle serait signé avec la clé de debug."
}

docker build -f "$root\Dockerfile.build" -t explainme-build "$root"
if ($LASTEXITCODE -ne 0) { throw "Construction de l'image échouée" }

docker run --rm `
  -v "${root}:/project" `
  -v "expliquemoi-gradle-cache:/gradle-cache" `
  explainme-build gradle --no-daemon $Task
if ($LASTEXITCODE -ne 0) { throw "Gradle a échoué" }

New-Item -ItemType Directory -Force -Path "$root\out" | Out-Null

if ($Task -eq "assembleDebug") {
    Copy-Item "$root\app\build\outputs\apk\debug\app-debug.apk" "$root\out\ExplainMe-debug.apk" -Force
    Write-Host "APK prêt : $root\out\ExplainMe-debug.apk"
}

if ($Task -eq "bundleRelease") {
    Copy-Item "$root\app\build\outputs\bundle\release\app-release.aab" "$root\out\ExplainMe-release.aab" -Force
    Write-Host "Bundle prêt : $root\out\ExplainMe-release.aab"
    Write-Host "Vérifie que gradle.properties ne contient plus les identifiants AdMob de test." -ForegroundColor Yellow
}
