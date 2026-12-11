<#
.SYNOPSIS
  PowerShell wrapper for SinoDrill Gitee Release & dual-link publisher (deploy/scripts/publish_gitee.mjs).
.EXAMPLE
  .\deploy\scripts\publish_gitee.ps1 --apk .\android\app\build\outputs\apk\release\app-release.apk --version-code 10000 --version-name 1.0.0 --dry-run
  .\deploy\scripts\publish_gitee.ps1 --apk .\android\app\build\outputs\apk\release\app-release.apk --version-code 10000 --version-name 1.0.0 --with-r2 --purge
#>
[CmdletBinding()]
param(
  [Parameter(ValueFromRemainingArguments = $true)]
  [string[]]$PassThruArgs
)

$ErrorActionPreference = 'Stop'
$scriptPath = Join-Path $PSScriptRoot 'publish_gitee.mjs'

if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
  throw 'Node.js >= 18 is required to run publish_gitee.mjs.'
}

& node $scriptPath @PassThruArgs
exit $LASTEXITCODE
