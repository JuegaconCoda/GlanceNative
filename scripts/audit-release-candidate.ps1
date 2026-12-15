param(
    [Parameter(Mandatory)][string]$ApkPath,
    [string]$SdkPath = $(if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { (Join-Path $env:LOCALAPPDATA 'Android/Sdk') }),
    [ValidateSet('com.glancenative')]
    [string]$ExpectedPackage = 'com.glancenative'
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
if (-not (Test-Path -LiteralPath $ApkPath -PathType Leaf)) { throw "APK no encontrado: $ApkPath" }
$apk = (Resolve-Path -LiteralPath $ApkPath).Path
$aapt = Join-Path $SdkPath 'build-tools/36.0.0/aapt.exe'
if (-not (Test-Path -LiteralPath $aapt -PathType Leaf)) { throw "Herramienta necesaria no disponible (auditoría no verificada): $aapt" }

function Require([bool]$Condition, [string]$Description) {
    if (-not $Condition) { throw $Description }
}

function Get-DexDefinitions([byte[]]$Dex) {
    Require ([Text.Encoding]::ASCII.GetString($Dex, 0, 4) -eq "dex`n") 'Formato DEX no esperado.'
    $strings = [BitConverter]::ToInt32($Dex, 60)
    $types = [BitConverter]::ToInt32($Dex, 68)
    $count = [BitConverter]::ToInt32($Dex, 96)
    $definitions = [BitConverter]::ToInt32($Dex, 100)
    for ($entry = 0; $entry -lt $count; $entry++) {
        $classId = [BitConverter]::ToInt32($Dex, $definitions + $entry * 32)
        $nameId = [BitConverter]::ToInt32($Dex, $types + $classId * 4)
        $offset = [BitConverter]::ToInt32($Dex, $strings + $nameId * 4)
        while ($Dex[$offset] -band 128) { $offset++ }
        $offset++
        $end = [Array]::IndexOf($Dex, [byte]0, $offset)
        $name = [Text.Encoding]::ASCII.GetString($Dex, $offset, $end - $offset)
        if ($name.StartsWith('Lcom/glancenative/')) { $name }
    }
}

$permissions = & $aapt dump permissions $apk
Require ($LASTEXITCODE -eq 0) 'No se pudo leer la lista de permisos.'
Require ($permissions -contains "package: $ExpectedPackage") 'Paquete inesperado.'
$actual = @($permissions | ForEach-Object { if ($_ -match "^uses-permission: name='([^']+)'") { $Matches[1] } })
$expected = @('android.permission.INTERNET', "$ExpectedPackage.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
Require ($actual.Count -eq $expected.Count -and -not (Compare-Object $expected $actual)) 'Permisos ajenos al canal habitual.'

$manifest = (& $aapt dump xmltree $apk AndroidManifest.xml) -join "`n"
Require ($LASTEXITCODE -eq 0) 'No se pudo leer el manifiesto final.'
Require ($manifest -notmatch 'android:(debuggable|testOnly)\(0x\w+\)=\(type 0x12\)0xffffffff') 'El candidato no puede ser depurable ni testOnly.'
Require ($manifest -match 'android:networkSecurityConfig' -and
    $manifest -match 'android:allowBackup\(0x\w+\)=\(type 0x12\)0x0' -and
    $manifest -match 'android:dataExtractionRules') 'Falta la configuración de red o de copias.'
$components = [regex]::Matches($manifest, '(?m)^ {6}E: (activity|activity-alias|service|receiver|provider)(?= ).*(?:\n(?! {0,6}E:).*)*')
$expectedComponents = @{
    'com.glancenative.MainActivity' = $true
    'com.glancenative.notifications.IntelligenceNotificationListener' = $false
    'com.glancenative.advanced.PublicViewService' = $false
    # 19E.1: AppCompat keeps the app language below Android 13 through this disabled, private service.
    'androidx.appcompat.app.AppLocalesMetadataHolderService' = $false
    'androidx.startup.InitializationProvider' = $false
    'androidx.profileinstaller.ProfileInstallReceiver' = $true
}
Require ($components.Count -eq $expectedComponents.Count) 'Cantidad inesperada de componentes.'
foreach ($component in $components) {
    $name = [regex]::Match($component.Value, 'android:name\(0x\w+\)="([^"]+)"').Groups[1].Value
    Require ($expectedComponents.ContainsKey($name)) "Componente inesperado $name"
    $export = if ($expectedComponents[$name]) { 'ffffffff' } else { '0' }
    Require ($component.Value -match "android:exported\(0x\w+\)=\(type 0x12\)0x$export(?:\s|$)") "Exportación inesperada $name"
    if ($name.EndsWith('IntelligenceNotificationListener')) {
        Require ($component.Value -match 'android.permission.BIND_NOTIFICATION_LISTENER_SERVICE') 'El listener requiere la protección del sistema.'
    }
    if ($name.EndsWith('AppLocalesMetadataHolderService')) {
        Require ($component.Value -match 'android:enabled\(0x\w+\)=\(type 0x12\)0x0(?:\s|$)') 'AppLocalesMetadataHolderService debe estar deshabilitado.'
    }
    if ($name.EndsWith('ProfileInstallReceiver')) {
        Require ($component.Value -match 'android.permission.DUMP') 'El receiver AndroidX requiere la protección DUMP.'
    }
}
$resources = (& $aapt dump --values resources $apk) -join "`n"
Require ($LASTEXITCODE -eq 0) 'No se pudo leer la tabla de recursos.'
if ($ExpectedPackage -eq 'com.glancenative') {
    $badging = & $aapt dump badging $apk
    Require ($LASTEXITCODE -eq 0 -and $badging -contains "application-label:'GlanceNative'") 'Nombre del Oficial inesperado.'
    Require ($resources -match 'mipmap/ei_launcher:' -and $resources -match 'drawable/ei_launcher_color:') 'Falta el icono oficial.'
}
$netPath = [regex]::Match($resources, '(?m)^\s+resource .*:xml/release_network_security:[^\n]*\n\s+\(string\d+\) "(res/[^"]+)"').Groups[1].Value
Require ([bool]$netPath) 'Falta el XML de red en la tabla de recursos.'
$net = (& $aapt dump xmltree $apk $netPath) -join "`n"
Require ($LASTEXITCODE -eq 0 -and $net -match 'C: "127\.0\.0\.1"' -and
    $net -match 'E: base-config[^\n]*\n\s+A: cleartextTrafficPermitted[^\n]*0x0(?:\s|$)' -and
    $net -match 'E: domain-config[^\n]*\n\s+A: cleartextTrafficPermitted[^\n]*0xffffffff(?:\s|$)') 'Política de red empaquetada inesperada.'

$archive = [IO.Compression.ZipFile]::OpenRead($apk)
try {
    $entries = @($archive.Entries | ForEach-Object FullName)
    Require ($entries -contains 'assets/presentation/hud.json') 'Falta el catálogo del editor.'
    Require (-not ($entries -match 'ei-fixture/|fetch-receiver\.html')) 'Se empaquetó un recurso de prueba.'
    $classes = foreach ($entry in $archive.Entries.Where({ $_.FullName -match '^classes\d*\.dex$' })) {
        $dexStream = $entry.Open()
        $bytes = [IO.MemoryStream]::new()
        try { $dexStream.CopyTo($bytes); Get-DexDefinitions $bytes.ToArray() }
        finally { $dexStream.Dispose(); $bytes.Dispose() }
    }
    foreach ($name in @('IntelligenceNotificationListener','AdvancedExtractor','PublicViewService','ContextLedger',
            'AppPolicies','LocalContentSession','PinnedPresentation','ContentProjection','DurableRuntime','DurableAuthenticator',
            'DurableServer','AndroidDurableStore','HudEditorKt','HudDesignStore')) {
        Require ([bool]($classes -like "*/$name;")) "Falta la implementación de $name"
    }
    Require (-not ($classes -match '/(LocalHttpFixture|FixtureAssetIndex|ContentSyncFeed|ControlledSyncSession|SyntheticNotificationProbe|ContextDiagnosticsCardKt)[;$]')) 'Se empaquetaron clases de pruebas.'
} finally { $archive.Dispose() }

"PASS $ExpectedPackage · permisos $($actual.Count) · componentes $($components.Count) · clases propias $($classes.Count)"
(Get-FileHash -Algorithm SHA256 -LiteralPath $apk).Hash.ToLowerInvariant()
