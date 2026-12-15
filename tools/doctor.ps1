# T8-47：Windows 版环境体检。输出可复制的 PowerShell 设置命令与「还差几步」。
# 用法：powershell -ExecutionPolicy Bypass -File tools/doctor.ps1
$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$OK = "✅"; $WARN = "⚠️ "; $BAD = "❌"
$missing = 0

Write-Host "── 聚合视频 本地环境体检 ─────────────────────────────"

function Test-Cmd($name, $label, $hint) {
    if (Get-Command $name -ErrorAction SilentlyContinue) {
        Write-Host "$OK $label  $((& $name --version 2>&1 | Select-Object -First 1) -join ' ')"
    } else {
        Write-Host "$BAD $label  未找到 → $hint"
        $script:missing++
    }
}

Test-Cmd "java" "JDK    " "安装 JDK 17：设置 `$env:JAVA_HOME='G:\jdk17'；`$env:PATH=`$env:JAVA_HOME\bin;`$env:PATH"

if (Get-Command javac -ErrorAction SilentlyContinue) { Write-Host "$OK javac  on PATH" }
else { Write-Host "$BAD javac  不在 PATH → `$env:PATH=`$env:JAVA_HOME\bin;`$env:PATH"; $missing++ }

$sdk = $env:ANDROID_HOME
if (-not $sdk -and (Test-Path local.properties)) {
    $line = Get-Content local.properties | Where-Object { $_ -match '^sdk.dir=' } | Select-Object -First 1
    if ($line) { $sdk = $line.Substring($line.IndexOf('=') + 1) }
}
if ($sdk -and (Test-Path $sdk)) { Write-Host "$OK ANDROID_HOME  $sdk" }
else { Write-Host "$BAD ANDROID_HOME  未配置 → `$env:ANDROID_HOME='C:\Android\Sdk'（或 local.properties 的 sdk.dir）"; $missing++ }

$ndk = $env:ANDROID_NDK_HOME
if (Test-Path 'gradlew.bat') { Write-Host "$OK Gradle wrapper  ready" }
else { Write-Host "$BAD Gradle wrapper  缺失 → 从仓库恢复"; $missing++ }

Write-Host "──────────────────────────────────────────"
if ($missing -eq 0) {
    Write-Host "结论：环境齐全，可离线 assembleDebug。下一步：just test; just smoke"
    exit 0
} else {
    Write-Host "结论：还差 $missing 步就能编，预计 $($missing * 2) 分钟。补齐后重跑本脚本。"
    exit 1
}
