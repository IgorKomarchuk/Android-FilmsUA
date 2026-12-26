#requires -Version 7.0
[CmdletBinding(DefaultParameterSetName='Offline')]
param(
    [Parameter(Mandatory)][string]$StateRoot,
    [Parameter(ParameterSetName='Offline',Mandatory)][switch]$DryRun,
    [Parameter(ParameterSetName='Offline')][string]$InputJson,
    [Parameter(ParameterSetName='Live',Mandatory)][switch]$Publish,
    [Parameter(ParameterSetName='Live')][ValidatePattern('^[A-Fa-f0-9]{32}$')][string]$AccountId,
    [Parameter(ParameterSetName='Live')][switch]$CreateProject
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
if (![IO.Path]::IsPathFullyQualified($StateRoot) -or !(Test-Path -LiteralPath $StateRoot -PathType Container)) {
    throw 'Specify the existing absolute local state directory'
}
$StateRoot = (Resolve-Path -LiteralPath $StateRoot).ProviderPath
$bridge = Join-Path $PSScriptRoot 'watch.cjs'
if ($DryRun) {
    $offline = @($bridge,'--phase','prepare','--state',$StateRoot,'--dry-run')
    if ($InputJson) { $offline += @('--input',(Resolve-Path -LiteralPath $InputJson).ProviderPath) }
    & node @offline
    if ($LASTEXITCODE -ne 0) { throw 'Offline validation failed' }
    return
}

if (!$Publish -or $InputJson) { throw 'Publication is opt-in and cannot use local inputs' }
$wrangler = Join-Path $StateRoot 'tools/node_modules/.bin/wrangler.cmd'
if (!(Test-Path -LiteralPath $wrangler -PathType Leaf)) { throw 'Local Wrangler CLI missing' }
if (!(Test-Path -LiteralPath (Join-Path $PSScriptRoot 'sign.cjs'))) { throw 'Local signer missing' }
$sync = Join-Path $StateRoot 'publish'
[IO.Directory]::CreateDirectory($sync) | Out-Null
if ((Get-Item -LiteralPath $sync).LinkType) { throw 'Unexpected publication directory' }
$guard = [IO.File]::Open((Join-Path $sync 'sync.lock'),[IO.FileMode]::OpenOrCreate,[IO.FileAccess]::ReadWrite,[IO.FileShare]::None)
$priorCI = $env:CI
$priorMetrics = $env:WRANGLER_SEND_METRICS
$priorAccount = $env:CLOUDFLARE_ACCOUNT_ID
try {
    $arguments = @($bridge,'--phase','prepare','--state',$StateRoot,'--publish')
    if ($CreateProject) { $arguments += '--create' }
    $line = & node @arguments
    if ($LASTEXITCODE -ne 0) { throw 'No upload made. Check the catalog, read budget, public key or previous release.' }
    $stage = $line | ConvertFrom-Json
    if ($stage.status -eq 'unchanged') { Write-Output $line; return }
    if ($stage.status -ne 'ready' -or $stage.run -cnotmatch '^[a-f0-9-]{36}$' -or
        $stage.project -cnotmatch '^film-tube-[a-f0-9]{14}$' -or $stage.version -cnotmatch '^[a-f0-9]{64}$') {
        throw 'Unexpected release metadata'
    }
    $dir = Join-Path $sync ('runs/' + $stage.run)
    if ((Get-Item -LiteralPath $dir).LinkType) { throw 'Unexpected staging path' }
    $env:CI = 'true'
    $env:WRANGLER_SEND_METRICS = 'false'
    if ($AccountId) { $env:CLOUDFLARE_ACCOUNT_ID = $AccountId }
    # Keep generated Wrangler metadata outside of the upload tree.
    $runner = Join-Path $sync 'wrangler-cwd'
    [IO.Directory]::CreateDirectory($runner) | Out-Null
    if ((Get-Item -LiteralPath $runner).LinkType -or (Test-Path -LiteralPath (Join-Path $runner 'functions'))) { throw 'Invalid tooling directory' }
    $assets = '../runs/' + $stage.run
    Push-Location -LiteralPath $runner
    try {
        if ($CreateProject) {
            & $wrangler pages project create $stage.project --production-branch main --force *> $null
            if ($LASTEXITCODE -ne 0) { throw 'Pages project creation failed. No upload made.' }
        }
        & node (Join-Path $PSScriptRoot 'sign.cjs') --state $StateRoot --dir $dir --verify-only *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Candidate no longer matches the signed catalog' }
        $digest = (Get-FileHash -LiteralPath (Join-Path $dir 'catalog/v1/manifest.json') -Algorithm SHA256).Hash
        if ($digest -ne $stage.digest) { throw 'Candidate changed before publication' }
        $revision = $stage.version.Substring(0,40)
        & $wrangler pages deploy $assets --project-name $stage.project --branch main --commit-dirty=true --commit-hash $revision --commit-message 'FilmTube-catalog' *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Pages deployment failed. Check the selected account or network.' }
    } finally {
        Pop-Location
    }
    & node $bridge --phase confirm --state $StateRoot --publish --run $stage.run
    if ($LASTEXITCODE -ne 0) { throw 'Cloudflare release could not be verified' }
} finally {
    $env:CI = $priorCI
    $env:WRANGLER_SEND_METRICS = $priorMetrics
    $env:CLOUDFLARE_ACCOUNT_ID = $priorAccount
    $guard.Dispose()
}
