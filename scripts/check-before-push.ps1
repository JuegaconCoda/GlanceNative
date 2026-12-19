# PowerShell entry point for scripts/check-before-push.mjs (19E.R). Same arguments:
#   .\scripts\check-before-push.ps1                 # current tree
#   .\scripts\check-before-push.ps1 -History        # every commit and blob of every ref
#   .\scripts\check-before-push.ps1 -InstallHook    # install the pre-push hook in this clone
#   .\scripts\check-before-push.ps1 -Patterns FILE  # extra private patterns (a file outside the repository)
param([switch]$History, [switch]$InstallHook, [string]$Patterns)
$ErrorActionPreference = 'Stop'
$node = Get-Command node -ErrorAction SilentlyContinue
if (-not $node) { throw 'Node.js is required (see docs/building.md).' }
$argsList = @(Join-Path $PSScriptRoot 'check-before-push.mjs')
if ($History) { $argsList += '--history' }
if ($InstallHook) { $argsList += '--install-hook' }
if ($Patterns) { $argsList += @('--patterns', $Patterns) }
& $node.Source @argsList
exit $LASTEXITCODE
