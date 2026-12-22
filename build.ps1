<#
.SYNOPSIS
    Baut Lichtblick ueber apk-builder und haengt die native Bruecke an.
.DESCRIPTION
    Aufbau wie sorgen-kompass\build.ps1. apps\Lichtblick unter apk-builder wird
    bei jedem Lauf per -Force neu aus dem Template erzeugt, die Patches laufen
    deshalb jedes Mal erneut. Throw-Guards: Aendert sich das Template, bricht
    der Build laut ab, statt still eine APK ohne Bruecke zu bauen.

    - android-src\*.java (LichtBridge, ReminderScheduler, ReminderReceiver,
      BootReceiver, VoiceBridge, ThorstenVoice, KrokoListener, HealthOsBridge)
      werden mit dem echten Paketnamen kopiert.
    - Manifest: <queries> fuer RECOGNIZE_SPEECH (Diktat), POST_NOTIFICATIONS
      und RECEIVE_BOOT_COMPLETED (Erinnerungen), die beiden Receiver.
    - MainActivity: Bruecke "LbAndroid", onActivityResult, onNewIntent
      (Tipp auf eine Erinnerung bei laufender App).
    - Mikrofon (RECORD_AUDIO) seit 1.1 fuer den Sprechmodus, Abfrage beim ersten Einsatz.
      Keine Internet- oder Kamera-Berechtigung.
    - Seit 1.7: USE_BIOMETRIC (Sperre), onPause/onResume an LichtBridge
      (Sperre nach Hintergrund). Ordner fuer die automatische Sicherung und
      Drucken laufen ohne zusaetzliche Berechtigung (Storage Access Framework,
      PrintManager).

    Mit -Release landet die signierte APK zusaetzlich als
    dist\lichtblick-<Version>.apk (aeltere dist-APKs werden entfernt).
.EXAMPLE
    .\build.ps1 -VersionName 1.8 -VersionCode 11 -Release
#>
[CmdletBinding()]
param(
    [string]$VersionName = '1.8',
    [int]$VersionCode = 11,
    [switch]$Release,
    [switch]$Install
)

$ErrorActionPreference = 'Stop'

# javac lehnt eine UTF-8-BOM ab; PS 5.1 schreibt mit -Encoding utf8 immer eine.
$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)
function Write-TextNoBom {
    param([string]$Path, [string]$Content)
    [System.IO.File]::WriteAllText($Path, $Content, $Utf8NoBom)
}
function Replace-Once {
    param([string]$Text, [string]$Needle, [string]$Replacement, [string]$What)
    $idx = $Text.IndexOf($Needle)
    if ($idx -lt 0) {
        throw "Patchziel '$What' nicht gefunden - hat sich das apk-builder-Template geaendert?"
    }
    return $Text.Substring(0, $idx) + $Replacement + $Text.Substring($idx + $Needle.Length)
}

$ProjectRoot = $PSScriptRoot
$ApkBuilder  = "D:\claude code projects\apk-builder"
$PackageId   = "com.daniel.lichtblick"
$AppName     = "Lichtblick"
$appDir      = Join-Path $ApkBuilder "apps\$AppName"

& "$ApkBuilder\new-app.ps1" -Name $AppName -PackageId $PackageId `
    -WebRoot (Join-Path $ProjectRoot 'web') `
    -Icon (Join-Path $ProjectRoot 'icon.xml') `
    -IconBackground "#16131C" -Portrait `
    -VersionName $VersionName -VersionCode $VersionCode -Force

$mainDir = Join-Path $appDir 'app\src\main'
$javaDir = Join-Path $mainDir ("java\" + $PackageId.Replace('.', '\'))

# --- AndroidManifest.xml -----------------------------------------------------
$manifestPath = Join-Path $mainDir 'AndroidManifest.xml'
$manifest = [System.IO.File]::ReadAllText($manifestPath)
$manifest = Replace-Once $manifest '<uses-permission android:name="android.permission.VIBRATE" />' @'
<uses-permission android:name="android.permission.VIBRATE" />
    <!-- Erinnerungen: Laufzeit-Dialog erst beim Einschalten (LichtBridge). -->
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
    <!-- Sprechmodus: Zuhoeren ohne Google-Dialog (VoiceBridge). Dialog erst beim ersten Einsatz. -->
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <!-- Sperre (seit 1.7): BiometricPrompt, normale Berechtigung ohne Dialog. -->
    <uses-permission android:name="android.permission.USE_BIOMETRIC" />
'@.TrimEnd() 'VIBRATE-Berechtigung'
# Ab targetSdk 30 sieht eine App den Sprachdienst nur, wenn sie ihn in <queries> nennt.
$manifest = Replace-Once $manifest '    <application' @'
    <queries>
        <intent>
            <action android:name="android.speech.action.RECOGNIZE_SPEECH" />
        </intent>
        <intent>
            <action android:name="android.speech.RecognitionService" />
        </intent>
        <intent>
            <action android:name="android.intent.action.TTS_SERVICE" />
        </intent>
    </queries>

    <application
'@.TrimEnd() 'application-Tag'
$manifest = Replace-Once $manifest '</activity>' @'
</activity>

        <receiver android:name=".ReminderReceiver" android:exported="false" />
        <receiver android:name=".BootReceiver" android:exported="false">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED" />
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
            </intent-filter>
        </receiver>
'@.TrimEnd() '</activity>'
if ($manifest.IndexOf('android.permission.INTERNET') -ge 0) {
    throw "INTERNET-Berechtigung im Manifest - Lichtblick soll offline bleiben."
}
Write-TextNoBom -Path $manifestPath -Content $manifest

# --- Eingebaute Stimme Thorsten (seit v1.2) ----------------------------------
# sherpa-onnx 1.13.8 (Apache-2.0) + Piper-Stimme de_DE-thorsten-medium (CC0),
# dieselben Dateien wie in Fundus: ..\second-brain\android-tts (gitignored,
# dort einmalig 'node tools\fetch-voice.mjs'). NICHT auf sherpa-onnx 2.x heben:
# dort fehlt espeak-ng (deutsche Aussprache).
$ttsSrc = Join-Path $ProjectRoot '..\second-brain\android-tts'
$aar = Join-Path $ttsSrc 'sherpa-onnx-1.13.8.aar'
$voiceDir = Join-Path $ttsSrc 'voice'
if (-not (Test-Path $aar) -or -not (Test-Path (Join-Path $voiceDir 'de_DE-thorsten-medium.onnx'))) {
    throw "Stimme fehlt - in ..\second-brain 'node tools\fetch-voice.mjs' ausfuehren"
}
$libs = Join-Path $appDir 'app\libs'
if (-not (Test-Path $libs)) { New-Item -ItemType Directory -Path $libs | Out-Null }
Copy-Item $aar $libs -Force
$ttsDst = Join-Path $mainDir 'assets\tts'
if (Test-Path $ttsDst) { Remove-Item $ttsDst -Recurse -Force }
New-Item -ItemType Directory -Path $ttsDst | Out-Null
foreach ($f in 'de_DE-thorsten-medium.onnx', 'tokens.txt', 'MODEL_CARD') { Copy-Item (Join-Path $voiceDir $f) $ttsDst -Force }
Copy-Item (Join-Path $voiceDir 'espeak-ng-data') $ttsDst -Recurse -Force
# Eingebaute Spracherkennung (seit v1.4): Kroko Deutsch Streaming (Banafo, CC BY-SA 4.0)
$asrSrc = Join-Path $ttsSrc 'asr-de'
if (-not (Test-Path (Join-Path $asrSrc 'encoder.onnx'))) { throw "Erkennungsmodell fehlt - in ..\second-brain 'node tools\fetch-voice.mjs' ausfuehren" }
$asrDst = Join-Path $mainDir 'assets\asr'
if (Test-Path $asrDst) { Remove-Item $asrDst -Recurse -Force }
New-Item -ItemType Directory -Path $asrDst | Out-Null
foreach ($f in 'encoder.onnx', 'decoder.onnx', 'joiner.onnx', 'tokens.txt') { Copy-Item (Join-Path $asrSrc $f) $asrDst -Force }
$gradlePath = Join-Path $appDir 'app\build.gradle.kts'
$gradle = [System.IO.File]::ReadAllText($gradlePath)
$gradle = Replace-Once $gradle 'dependencies {' @'
// Stimme: Modell unkomprimiert, nur 64-Bit-ARM (Pixel)
android.androidResources.noCompress += listOf("onnx")
android.defaultConfig.ndk.abiFilters += listOf("arm64-v8a")

dependencies {
    implementation(files("libs/sherpa-onnx-1.13.8.aar"))
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.1.0")
'@.TrimEnd() 'dependencies-Block'
Write-TextNoBom -Path $gradlePath -Content $gradle
Write-Host "  [ok] Stimme Thorsten eingebunden" -ForegroundColor Green

# --- Java-Quellen ------------------------------------------------------------
foreach ($f in 'LichtBridge', 'VoiceBridge', 'ThorstenVoice', 'KrokoListener', 'ReminderScheduler', 'ReminderReceiver', 'BootReceiver') {
    $src = [System.IO.File]::ReadAllText((Join-Path $ProjectRoot "android-src\$f.java"))
    $src = Replace-Once $src 'package __PACKAGE__;' "package $PackageId;" "package-Platzhalter in $f"
    Write-TextNoBom -Path (Join-Path $javaDir "$f.java") -Content $src
}

# --- MainActivity.java -------------------------------------------------------
$mainActivityPath = Join-Path $javaDir 'MainActivity.java'
$java = [System.IO.File]::ReadAllText($mainActivityPath)

$java = Replace-Once $java 'webView.setWebViewClient(new LocalWebViewClient());' @'
webView.setWebViewClient(new LocalWebViewClient());

        // Native Bruecke: siehe lichtblick\android-src\LichtBridge.java.
        bridge = new LichtBridge(this, webView);
        webView.addJavascriptInterface(bridge, "LbAndroid");
        // Sprechmodus: siehe lichtblick\android-src\VoiceBridge.java.
        voice = new VoiceBridge(this, webView);
        webView.addJavascriptInterface(voice, "LbVoice");
        bridge.takeIntent(getIntent(), false);
        // Alarme gehen bei App-Updates verloren: bei jedem Start neu planen.
        ReminderScheduler.scheduleAll(this);
'@.TrimEnd() 'setWebViewClient'

$java = Replace-Once $java '    /** Haelt lokale Seiten im WebView' @'
    // ---- Native Bruecke (eingefuegt von lichtblick\build.ps1) ----------
    private LichtBridge bridge;
    private VoiceBridge voice;

    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (bridge != null) bridge.onResult(requestCode, resultCode, data);
        if (voice != null) voice.onResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (voice != null) voice.onPermission(requestCode, grantResults);
    }

    // Stimme und Spracherkennung wieder freigeben.
    @Override
    protected void onDestroy() {
        if (voice != null) voice.shutdown();
        super.onDestroy();
    }

    // Sperre (seit 1.7): Web-App erfaehrt Hintergrund/Vordergrund (window.lbAppState).
    @Override
    protected void onPause() {
        super.onPause();
        if (bridge != null) bridge.onAppState(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (bridge != null) bridge.onAppState(true);
    }

    // launchMode singleTop: Tipp auf eine Erinnerung bei laufender App.
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (bridge != null) bridge.takeIntent(intent, true);
    }

    /** Haelt lokale Seiten im WebView
'@ 'LocalWebViewClient-Kommentar'

Write-TextNoBom -Path $mainActivityPath -Content $java
Write-Host "  [ok] Bruecke, Erinnerungen, Diktat und Sprechmodus eingebaut" -ForegroundColor Green

# --- Health-OS-Tagesbericht: heutigen Export still an HealthLog liefern --------
# (android-src\HealthOsBridge.java, Original in ..\health-logger; Briefkasten
# HealthOsInbox nimmt nur Apps mit derselben Signatur an)
$hosSrc = [System.IO.File]::ReadAllText((Join-Path $PSScriptRoot 'android-src\HealthOsBridge.java'))
$hosSrc = $hosSrc.Replace('package __PACKAGE__;', "package $PackageId;")
Write-TextNoBom -Path (Join-Path $javaDir 'HealthOsBridge.java') -Content $hosSrc
$hosMain = Join-Path $javaDir 'MainActivity.java'
$hosJava = [System.IO.File]::ReadAllText($hosMain)
$hosNeedle = 'webView.setWebViewClient(new LocalWebViewClient());'
if ($hosJava.IndexOf($hosNeedle) -lt 0) { throw "HealthOS: Patchziel in MainActivity fehlt" }
$hosJava = $hosJava.Replace($hosNeedle, $hosNeedle + "`n        webView.addJavascriptInterface(new HealthOsBridge(this), `"HealthOS`");")
Write-TextNoBom -Path $hosMain -Content $hosJava
$hosManPath = Join-Path $appDir 'app\src\main\AndroidManifest.xml'
$hosMan = [System.IO.File]::ReadAllText($hosManPath)
$hosIdx = $hosMan.IndexOf('<application')
if ($hosIdx -lt 0) { throw "HealthOS: <application fehlt im Manifest" }
$hosMan = $hosMan.Substring(0, $hosIdx) + "<queries><package android:name=`"com.daniel.healthlog`" /></queries>`n    " + $hosMan.Substring($hosIdx)
Write-TextNoBom -Path $hosManPath -Content $hosMan
Write-Host "  [ok] Health-OS-Tagesbericht eingebunden" -ForegroundColor Green

$buildArgs = @{ App = $AppName }
if ($Release) { $buildArgs.Release = $true }
if ($Install) { $buildArgs.Install = $true }
& "$ApkBuilder\build-apk.ps1" @buildArgs

if ($Release) {
    $latest = Get-ChildItem (Join-Path $ApkBuilder 'out') -Filter "$AppName-release-*.apk" |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $latest) { throw "Keine Release-APK in apk-builder\out gefunden" }
    $dist = Join-Path $ProjectRoot 'dist'
    if (-not (Test-Path $dist)) { New-Item -ItemType Directory -Path $dist | Out-Null }
    Get-ChildItem $dist -Filter 'lichtblick-*.apk' | Remove-Item -Force
    $target = Join-Path $dist "lichtblick-$VersionName.apk"
    Copy-Item $latest.FullName $target -Force
    Write-Host "  [ok] $target" -ForegroundColor Green
}
