# Uploads Kiwami's release-signing secrets to the GitHub repository so the Build workflow can
# sign and publish releases when a v* tag is pushed.
#
# Reads the same properties file the local release build uses (KIWAMI_SIGNING, or
# ~/.android-keys/kiwami-release.properties) and the keystore it points at. Values are
# sent with the GitHub CLI (`gh auth login` first) and never printed.
#
# Run from the repository root:  pwsh tools/set-release-secrets.ps1
# Works in PowerShell 7 and Windows PowerShell 5.1.

$ErrorActionPreference = 'Stop'

$propsPath = if ($env:KIWAMI_SIGNING) { $env:KIWAMI_SIGNING } else {
    Join-Path $HOME '.android-keys/kiwami-release.properties'
}
if (-not (Test-Path $propsPath)) { throw "Signing properties not found: $propsPath" }

# Java .properties: key=value, with \: and \\ escapes in values such as Windows paths.
$props = @{}
foreach ($line in Get-Content -LiteralPath $propsPath) {
    if ($line -match '^\s*([#!]|$)') { continue }
    $key, $value = $line -split '\s*[=:]\s*', 2
    $value = $value -replace '\\(.)', '$1'
    $props[$key.Trim()] = $value.TrimEnd()
}
foreach ($k in 'storeFile', 'storePassword', 'keyAlias', 'keyPassword') {
    if (-not $props[$k]) { throw "'$k' missing from $propsPath" }
}

$storeFile = $props['storeFile']
if (-not [IO.Path]::IsPathRooted($storeFile)) { $storeFile = Join-Path (Split-Path $propsPath) $storeFile }
if (-not (Test-Path -LiteralPath $storeFile)) { throw "Keystore not found: $storeFile" }

if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'GitHub CLI (gh) is not installed.' }
gh auth status *> $null
if ($LASTEXITCODE -ne 0) { throw 'Run "gh auth login" first.' }

$secrets = [ordered]@{
    KIWAMI_RELEASE_KEYSTORE_BASE64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path -LiteralPath $storeFile)))
    KIWAMI_RELEASE_STORE_PASSWORD  = $props['storePassword']
    KIWAMI_RELEASE_KEY_ALIAS       = $props['keyAlias']
    KIWAMI_RELEASE_KEY_PASSWORD    = $props['keyPassword']
}

foreach ($name in $secrets.Keys) {
    # --body, not stdin: PowerShell adds a trailing newline when piping to native commands.
    gh secret set $name --body $secrets[$name]
    if ($LASTEXITCODE -ne 0) { throw "Setting $name failed." }
    Write-Host "Set $name"
}

Write-Host ''
Write-Host 'Done. The KIWAMI_RELEASE_CERT_SHA256 Actions *variable* (not secret) must also hold the certificate''s SHA-256.'
gh secret list
