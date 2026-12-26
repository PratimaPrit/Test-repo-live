# Initial publication to the repository explicitly selected by the project owner.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$remote = 'https://github.com/PratimaPrit/Test-repo-live.git'
function Invoke-Git {
    & git -c "safe.directory=$($root.Replace('\','/'))" @args
    if ($LASTEXITCODE -ne 0) { throw 'Git command failed. No force push will be attempted.' }
}
Push-Location $root
try {
    if (!(Test-Path '.git')) { Invoke-Git init -b main }
    & python scripts/check-publication.py
    if ($LASTEXITCODE -ne 0) { throw 'Publication scan failed.' }
    $refs = Invoke-Git ls-remote $remote
    if ($refs) { throw 'Remote is no longer empty. Review its history before publishing; this script will not overwrite it.' }
    $remotes = Invoke-Git remote
    if ($remotes -contains 'origin') {
        if ((Invoke-Git remote get-url origin) -ne $remote) { throw 'Existing origin differs from the requested repository.' }
    } else { Invoke-Git remote add origin $remote }
    Invoke-Git add --all
    & python scripts/check-publication.py --mode staged
    if ($LASTEXITCODE -ne 0) { throw 'Staged-file scan failed.' }
    Invoke-Git diff --cached --stat
    Invoke-Git commit -m 'Prepare Tomato hackathon project with evaluation tooling and documentation'
    & python scripts/check-publication.py --mode history
    if ($LASTEXITCODE -ne 0) { throw 'History scan failed. Nothing has been pushed.' }
    Invoke-Git push -u origin HEAD:main
} finally { Pop-Location }
