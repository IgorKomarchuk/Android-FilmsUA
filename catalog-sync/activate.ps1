#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$StateRoot,
    [switch]$Connect,
    [switch]$Register,
    [switch]$Run,
    [switch]$Status,
    [ValidatePattern('^[a-fA-F0-9]{32}$')][string]$AccountId
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
if (!([IO.Path]::IsPathFullyQualified($StateRoot))) { throw 'Use the absolute path to the local Film Tube state directory.' }
$StateRoot = (Resolve-Path -LiteralPath $StateRoot).Path
if ($StateRoot.Contains('"')) { throw 'Invalid state location' }
$project = [IO.File]::ReadAllText((Join-Path $StateRoot 'project-name.txt')).Trim()
$public = [Convert]::FromBase64String([IO.File]::ReadAllText((Join-Path $StateRoot 'public-key.txt')).Trim())
$identity = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($public)).ToLowerInvariant().Substring(0,14)
if ($project -cne "film-tube-$identity") { throw 'Mismatched catalog identity' }
$taskName = "FilmTube-Catalog-$identity"
$cli = Join-Path $StateRoot 'tools/node_modules/.bin/wrangler.cmd'
$env:WRANGLER_SEND_METRICS = 'false'
if ($AccountId) { $env:CLOUDFLARE_ACCOUNT_ID = $AccountId }
$launcher = Join-Path $PSScriptRoot 'publish.ps1'
$last = Join-Path $StateRoot 'publish/last-good.json'
if ($Status -or !($Connect -or $Register -or $Run)) {
    $task = Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue
    $release = if(Test-Path -LiteralPath $last) { Get-Content -LiteralPath $last -Raw | ConvertFrom-Json }
    [pscustomobject]@{ Project=$project; Scheduled=[bool]$task; Version=$release.version; Movies=$release.movieCount }
    return
}
if (!(Test-Path -LiteralPath $cli -PathType Leaf)) { throw 'Wrangler CLI is missing.' }
if ($Connect) {
    # Normal interactive login. This terminal belongs to the user, never copy authorization codes into logs.
    & $cli login --device --scopes account:read user:read pages:write
    if ($LASTEXITCODE) { throw 'Cloudflare sign in was not completed.' }
}
$env:CI = 'true'
$ls = & $cli pages project list --json 2>$null
if ($LASTEXITCODE) { throw 'Cannot list Pages projects. Check access and the selected account.' }
$projects = ConvertFrom-Json -InputObject ($ls -join [Environment]::NewLine) -NoEnumerate
if ($projects -isnot [array]) { throw 'Unexpected response from Cloudflare.' }
foreach ($row in $projects) { if (!$row.name -and !$row.'Project Name') { throw 'Unsupported Pages list format.' } }
$exists = @($projects | Where-Object { $_.name -ceq $project -or $_.'Project Name' -ceq $project }).Count -eq 1
if (!$exists -and (Test-Path -LiteralPath $last)) { throw 'Expected Pages project missing. Check your Cloudflare account.' }
if ($Register) {
    if (Get-ScheduledTask -TaskName $taskName -ErrorAction SilentlyContinue) { throw 'This catalog already has an automatic schedule.' }
    $arguments = '-NoLogo -NoProfile -NonInteractive -File "' + $PSCommandPath + '" -StateRoot "' + $StateRoot + '" -Run'
    if ($AccountId) { $arguments += ' -AccountId ' + $AccountId }
    $arguments = '-WindowStyle Hidden ' + $arguments
    $action = New-ScheduledTaskAction -Execute (Join-Path $PSHOME 'pwsh.exe') -Argument $arguments -WorkingDirectory $PSScriptRoot
    $trigger = @('02:15','10:15','18:15') | ForEach-Object {New-ScheduledTaskTrigger -Daily -At $_}
    $settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -MultipleInstances IgnoreNew -ExecutionTimeLimit ([TimeSpan]::FromMinutes(25)) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
    $principal = New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().Name) -LogonType Interactive -RunLevel Limited
    Register-ScheduledTask -TaskName $taskName -Action $action -Settings $settings -Trigger $trigger -Principal $principal -Description 'Film Tube: export only signed public movie metadata to Cloudflare Pages.' | Out-Null
    Write-Host "Installed task $taskName for this Windows user."
}
if ($Run) {
    $params=@{ StateRoot=$StateRoot; Publish=$true }
    if ($AccountId) { $params.AccountId=$AccountId }
    if (!$exists) { $params.CreateProject=$true }
    & $launcher @params
}
