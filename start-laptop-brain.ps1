# Start Ollama and connect it to a single Android device over USB.
[CmdletBinding()]
param(
    [string]$Serial = $env:ANDROID_SERIAL,
    [string]$Model = "qwen3.5:4b"
)

$ErrorActionPreference = "Stop"
$adb = (Get-Command adb -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1).Source
if (-not $adb -and $env:ANDROID_HOME) {
    $adb = Join-Path $env:ANDROID_HOME "platform-tools/adb.exe"
}
if (-not $adb -or -not (Test-Path -LiteralPath $adb)) {
    throw "Install Android SDK Platform-Tools and put adb on PATH or set ANDROID_HOME."
}

$target = @()
if ($Serial) { $target = @("-s", $Serial) }
$state = & $adb @target get-state
if ($LASTEXITCODE -ne 0 -or $state -ne "device") {
    throw "Connect and authorize one device. With multiple devices, pass -Serial from adb devices."
}

function Get-DragoLocalModels {
    try {
        return Invoke-RestMethod -Uri "http://127.0.0.1:11434/api/tags" -TimeoutSec 2
    } catch {
        return $null
    }
}

$server = Get-DragoLocalModels
if (-not $server) {
    $ollama = (Get-Command ollama -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1).Source
    if (-not $ollama) { throw "Install Ollama and make sure ollama is on PATH." }
    $originalHost = $env:OLLAMA_HOST
    try {
        $env:OLLAMA_HOST = "127.0.0.1:11434"
        Start-Process -FilePath $ollama -ArgumentList "serve" -WindowStyle Hidden
    } finally {
        $env:OLLAMA_HOST = $originalHost
    }
    for ($attempt = 0; $attempt -lt 15 -and -not $server; $attempt++) {
        Start-Sleep -Seconds 1
        $server = Get-DragoLocalModels
    }
}
if (-not $server) { throw "Ollama did not respond at http://127.0.0.1:11434." }
if ($server.models.name -notcontains $Model) {
    throw "Model '$Model' is missing. Run 'ollama pull $Model' and try again."
}
& $adb @target reverse tcp:11434 tcp:11434
if ($LASTEXITCODE -ne 0) { throw "ADB could not forward port 11434." }
Write-Host "Drago Ascends is ready for Local Ollama. Set Server URL to http://127.0.0.1:11434 and Model ID to $Model."
