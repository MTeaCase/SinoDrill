<#
.SYNOPSIS
  PowerShell wrapper for SinoDrill R2 publisher (deploy/scripts/publish_r2.mjs).
.EXAMPLE
  .\deploy\scripts\publish_r2.ps1 --scope packs --dry-run
  .\deploy\scripts\publish_r2.ps1 --scope packs --purge
  .\deploy\scripts\publish_r2.ps1 --scope apk --apk .\android\app\build\outputs\apk\release\app-release.apk --version-code 10000 --version-name 1.0.0 --min-supported-code 10000 --purge
  .\deploy\scripts\publish_r2.ps1 --scope apk --apk .\android\app\build\outputs\apk\release\app-release.apk --version-code 10000 --version-name 1.0.0 --publish-gitee --purge
#>
[CmdletBinding()]
param(
  [Parameter(ValueFromRemainingArguments = $true)]
  [string[]]$PassThruArgs
)

$ErrorActionPreference = 'Stop'
$scriptPath = Join-Path $PSScriptRoot 'publish_r2.mjs'

if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
  throw 'Node.js >= 18 is required to run publish_r2.mjs.'
}

& node $scriptPath @PassThruArgs
exit $LASTEXITCODE
