param(
  [switch]$DryRun,
  [switch]$ClientFirst = $true,
  [switch]$PauseAfterClients,
  [switch]$SkipRestartDelay,
  [string]$BuildProject,
  [string]$Resume
)
$ErrorActionPreference = 'Stop'
$arguments = @((Join-Path $PSScriptRoot 'platform/launcher/scripts/quick-deploy.mjs'))
if ($ClientFirst) { $arguments += '--client-first' }
if ($PauseAfterClients) { $arguments += '--pause-after-clients' }
if ($SkipRestartDelay) { $arguments += '--skip-restart-delay' }
if ($BuildProject) { $arguments += @('--build-project', $BuildProject) }
if ($DryRun) { $arguments += '--dry-run' }
if ($Resume) { $arguments += @('--resume', $Resume) }
$pendingPack = Join-Path $PSScriptRoot 'build/next-modpack/pending.json'
$usePending = !$Resume -and !$env:CCEC_DEPLOY_MODPACK -and (Test-Path -LiteralPath $pendingPack)
if ($usePending) { $env:CCEC_DEPLOY_MODPACK = $pendingPack }
try { & node @arguments; $deployExit = $LASTEXITCODE }
finally { if ($usePending) { $env:CCEC_DEPLOY_MODPACK = $null } }
if ($deployExit -ne 0) { throw 'Deploy stopped. See the printed log and resume command.' }
if ($usePending -and !$DryRun) { Move-Item -LiteralPath $pendingPack -Destination (Join-Path (Split-Path $pendingPack) ("applied-" + [guid]::NewGuid() + ".json")) }
