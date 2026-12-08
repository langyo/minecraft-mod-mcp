<#
.SYNOPSIS
Build the selected mod modules one after another, as CI does.

.DESCRIPTION
Every module is built with `gradlew clean build -x test`. FG5 and FG6 wire
their reobfJar task into the build lifecycle, so a bare `jar` ships
official-mappings bytecode that dies on the SRG-named production runtime
with NoSuchMethodError on the first MC call.

A module whose build fails is built once more after a short pause. The
failures seen on the GitHub runners (a dependency that did not resolve, a
Gradle configuration step, the Minecraft mavenizer) went wrong once and
worked the next time, and a rerun of a lane costs half an hour or more. A
build that fails twice fails the lane.

The output of every failed attempt is appended to a file in the error
folder, one per module, so that the workflow can upload it. The last lines
of a failed build are printed to the log as well.

.PARAMETER ModsFile
File with one module per line, as "<mc>/<loader>".

.PARAMETER ModsRoot
Folder that holds the modules. Default: packages/mods of this repository.

.PARAMETER ErrorDir
Folder for the output of failed attempts. Default: build-errors of this
repository.

.PARAMETER RetryPauseSeconds
Seconds to wait before a failed module is built again. Default: 20.

.PARAMETER TailLines
Lines of a failed build that are printed to the log. Default: 60.

.EXAMPLE
./scripts/build_mods.ps1 -ModsFile selected-mods.txt
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$ModsFile,
    [string]$ModsRoot,
    [string]$ErrorDir,
    [int]$RetryPauseSeconds = 20,
    [int]$TailLines = 60
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $ModsRoot) { $ModsRoot = Join-Path $repoRoot "packages/mods" }
if (-not $ErrorDir) { $ErrorDir = Join-Path $repoRoot "build-errors" }

# `--warning-mode=summary` is passed to Gradle 5 and later only. The wrapper
# properties file names the version (gradle-8.14-bin.zip); a module without
# one is taken to be on 8.0.
function Get-ExtraBuildArgs([string]$ModulePath) {
    $version = "8.0"
    $properties = Join-Path $ModulePath "gradle/wrapper/gradle-wrapper.properties"
    if (Test-Path -LiteralPath $properties) {
        $version = ""
        $line = Get-Content -LiteralPath $properties | Select-String "distributionUrl" | Select-Object -First 1
        if ($line) { $version = $line.Line -replace ".*gradle-", "" -replace "-bin.*", "" }
    }
    $major = 0
    $majorPart = ($version -split "\.", 2)[0]
    [void][int]::TryParse($majorPart, [ref]$major)
    if ($major -ge 5) { return @("--warning-mode=summary") }
    return @()
}

function Invoke-ModuleBuild([string]$ModulePath, [string[]]$ExtraArgs) {
    $pushed = $false
    try {
        Push-Location -LiteralPath $ModulePath
        $pushed = $true
        # What a native command writes to its error stream is part of the
        # build output here; it must not end the script.
        $ErrorActionPreference = "Continue"
        $output = & .\gradlew.bat clean build -x test --no-daemon --console=plain "-Dorg.gradle.jvmargs=-Xmx4G" @ExtraArgs 2>&1
        $code = $LASTEXITCODE
    } catch {
        $code = -1
        $output = @("gradlew.bat could not be run: $($_.Exception.Message)")
    } finally {
        if ($pushed) { Pop-Location }
    }
    $lines = @($output | ForEach-Object {
        if ($_ -is [System.Management.Automation.ErrorRecord]) { $_.Exception.Message } else { [string]$_ }
    })
    return @{ Code = $code; Lines = $lines }
}

# GitHub links the file of an annotation by its path from the repository
# root. A path given relative to the working directory is taken as it is.
# The log shows a module by the same path, as the workflow did before the
# loop moved into this script.
function Get-AnnotationPath([string]$Path) {
    if (-not [System.IO.Path]::IsPathRooted($Path)) { return $Path.Replace("\", "/") }
    # With the separator, so that a sibling whose name starts like the
    # repository's (repo and repo-other) is not cut.
    $root = [System.IO.Path]::GetFullPath($repoRoot).TrimEnd("\", "/") + [System.IO.Path]::DirectorySeparatorChar
    $full = [System.IO.Path]::GetFullPath($Path)
    if ($full.StartsWith($root, [System.StringComparison]::OrdinalIgnoreCase)) {
        $full = $full.Substring($root.Length)
    }
    return $full.Replace("\", "/")
}

$mods = @(Get-Content -LiteralPath $ModsFile | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" })
$failedMods = @()

foreach ($mod in $mods) {
    # A module is "<mc>/<loader>" below the mods root; nothing else may
    # name a path there.
    if (($mod -notmatch "^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$") -or ($mod -match "(^|/)\.\.?(/|$)")) {
        Write-Host "::error::Not a module: $mod"
        $failedMods += $mod
        continue
    }

    $modPath = Join-Path $ModsRoot $mod
    Write-Host ""
    Write-Host "========================================"
    Write-Host "  Building: $(Get-AnnotationPath $modPath)"
    Write-Host "========================================"

    $extraArgs = Get-ExtraBuildArgs $modPath
    $logFile = Join-Path $ErrorDir (($mod -replace "[\\/]", "-") + ".log")
    $logPath = Get-AnnotationPath $logFile
    $built = $false

    foreach ($attempt in 1..2) {
        $result = Invoke-ModuleBuild $modPath $extraArgs
        if ($result.Code -eq 0) {
            if ($attempt -eq 1) {
                Write-Host "  [OK] $mod"
            } else {
                Write-Host "::notice::$mod built on the second attempt; the first one is in $logPath"
                Write-Host "  [OK] $mod (second attempt)"
            }
            $built = $true
            break
        }

        $logDir = Split-Path -Parent $logFile
        if (-not (Test-Path -LiteralPath $logDir)) {
            New-Item -ItemType Directory -Path $logDir -Force | Out-Null
        }
        $header = @("", "===== $mod, attempt $attempt, exit code $($result.Code), $(Get-Date -Format "yyyy-MM-dd HH:mm:ss zzz") =====")
        Add-Content -LiteralPath $logFile -Value ($header + $result.Lines) -Encoding UTF8

        $tail = @($result.Lines | Select-Object -Last $TailLines)
        Write-Host "  --- last $($tail.Count) of $($result.Lines.Count) lines; all of it: $logPath ---"
        $tail | ForEach-Object { Write-Host "  $_" }

        if ($attempt -eq 1) {
            Write-Host "::warning file=$logPath::$mod failed to build (exit code $($result.Code)); it is built once more"
            if ($RetryPauseSeconds -gt 0) { Start-Sleep -Seconds $RetryPauseSeconds }
        } else {
            Write-Host "::error file=$logPath::Build failed for $mod (exit code $($result.Code))"
        }
    }

    if (-not $built) { $failedMods += $mod }
}

if ($failedMods.Count -gt 0) {
    Write-Host "::error::Failed builds: $($failedMods -join ', ')"
    exit 1
}
