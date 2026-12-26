#requires -Version 7.0
[CmdletBinding()]
param([Parameter(Mandatory)][string]$StateRoot)
$ErrorActionPreference = 'Stop'
$StateRoot = (Resolve-Path -LiteralPath $StateRoot).Path
$activate = Join-Path $PSScriptRoot 'activate.ps1'
$project = [IO.File]::ReadAllText((Join-Path $StateRoot 'project-name.txt')).Trim()
Write-Host 'Film Tube 9.0.1 · ma-films → Cloudflare Pages' -ForegroundColor Cyan
Write-Host "Проєкт Pages — $project"
Write-Host 'Вхід у браузері належить Cloudflare. Підтверджуйте лише Wrangler, pages:write, account:read і user:read.'
Write-Host 'Якщо браузер не відкриється, відкрийте офіційне посилання й введіть код із цього вікна на сайті Cloudflare. Не передавайте його іншим.'
Write-Host 'Після входу можна синхронізувати лише опубліковані записи Firestore. Архів 2022 року не надсилається.'
Write-Host 'Не підключайте платні послуги. Ця команда не працює з Google Play.'
$answer = Read-Host 'Щоб почати вхід, введіть 1. Enter закриває вікно'
if ($answer -ne '1') { return }
& $activate -StateRoot $StateRoot -Connect
if (!$?) { throw 'Вхід не завершено' }
$status = & $activate -StateRoot $StateRoot -Status
if (!$status.Scheduled) {
    Write-Host 'Автоматична синхронізація працює на цьому ПК в активному сеансі Windows о 02:15, 10:15 та 18:15 за місцевим часом.'
    Write-Host 'Синхронізація створить окремий проєкт Pages лише після успішного отримання й перевірки поточного каталогу.'
    $choice=Read-Host 'Введіть 1 для перевірки зараз і щоденного розкладу, 2 для одноразової публікації або Enter для виходу'
    if ($choice -eq '1') { & $activate -StateRoot $StateRoot -Register }
    elseif ($choice -ne '2') { return }
}
& $activate -StateRoot $StateRoot -Run
& $activate -StateRoot $StateRoot -Status | Format-List
Write-Host 'Перевірку завершено. Статус verified або unchanged означає перевірений публічний каталог.'
