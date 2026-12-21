# Launches local Ollama server for Skydive-Android and forwards port 11434 over USB ADB
$env:OLLAMA_MODELS = "G:\OllamaModels"
$env:OLLAMA_FLASH_ATTENTION = "1"
$env:OLLAMA_KV_CACHE_TYPE = "q8_0"
$env:OLLAMA_KEEP_ALIVE = "15m"

$ollama = "G:\Ollama\ollama.exe"
$adb = "G:\Android\Sdk\platform-tools\adb.exe"

# Check if Ollama is already listening on 11434
$running = $false
try {
    $null = Invoke-RestMethod -Uri "http://127.0.0.1:11434/api/tags" -TimeoutSec 2
    $running = $true
} catch {}

if (-not $running) {
    Write-Host "Starting Ollama server (models: $env:OLLAMA_MODELS)..."
    Start-Process -FilePath $ollama -ArgumentList "serve" -WindowStyle Minimized
    Start-Sleep -Seconds 3
} else {
    Write-Host "Ollama server is already running."
}

if (Test-Path $adb) {
    Write-Host "Checking POCO F6 ADB connection and setting usb reverse tunnel..."
    & $adb devices -l
    & $adb reverse tcp:11434 tcp:11434
    & $adb reverse --list
}
