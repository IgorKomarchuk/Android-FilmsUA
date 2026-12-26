#Requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][Alias('StateRoot')][string] $State
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (-not $IsWindows -or -not [IO.Path]::IsPathFullyQualified($State)) {
    throw 'Windows and an absolute local state directory are required.'
}
$target = [IO.Path]::TrimEndingDirectorySeparator([IO.Path]::GetFullPath($State))
if ($target -notmatch '^[A-Za-z]:\\' -or (Test-Path -LiteralPath $target)) {
    throw 'Use a new local directory. Existing key material will never be replaced.'
}
$parent = [IO.Path]::GetDirectoryName($target)
$ancestor = [IO.DirectoryInfo]::new($parent)
while ($null -ne $ancestor) {
    if ($ancestor.Exists -and ($ancestor.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'Linked state locations are not allowed.'
    }
    $ancestor = $ancestor.Parent
}

# Commit a complete state atomically. Directory.Move fails if another process initialized it.
$null = [IO.Directory]::CreateDirectory($parent)
$staging = [IO.Path]::Combine($parent, '.film-init-' + [Guid]::NewGuid().ToString('N'))
$private = [IO.Path]::Combine($staging, 'private')
$rsa = [Security.Cryptography.RSA]::Create(3072)
$plain = $null
try {
    $null = [IO.Directory]::CreateDirectory($private)
    $spki = $rsa.ExportSubjectPublicKeyInfo()
    $fingerprint = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($spki)).ToLowerInvariant()
    $project = 'film-tube-' + $fingerprint.Substring(0,14)
    $plain = $rsa.ExportPkcs8PrivateKey()
    $sealed = [Security.Cryptography.ProtectedData]::Protect(
        $plain, $null, [Security.Cryptography.DataProtectionScope]::CurrentUser)
    [IO.File]::WriteAllBytes([IO.Path]::Combine($private, 'catalog-v1.dpapi'), $sealed)
    [IO.File]::WriteAllText([IO.Path]::Combine($staging, 'public-key.txt'), [Convert]::ToBase64String($spki))
    [IO.File]::WriteAllText([IO.Path]::Combine($staging, 'project-name.txt'), $project)
    [IO.Directory]::Move($staging, $target)
    Write-Output "Initialized signing for $project. Protect this folder and the Windows user profile."
} finally {
    if ($null -ne $plain) { [Array]::Clear($plain,0,$plain.Length) }
    $rsa.Dispose()
}
