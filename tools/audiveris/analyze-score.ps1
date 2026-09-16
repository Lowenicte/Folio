param(
    [Parameter(Mandatory=$true)][string]$ScoreFile,
    [string]$OutputDirectory,
    [string]$Audiveris = $env:FOLIO_AUDIVERIS,
    [string]$Python = 'python',
    [string]$ExistingOmr
)
$ErrorActionPreference = 'Stop'
$source = (Resolve-Path -LiteralPath $ScoreFile).Path
if (-not $OutputDirectory) {
    $OutputDirectory = Join-Path (Join-Path $PSScriptRoot '../../.work/audiveris-output') ([guid]::NewGuid().ToString('N'))
}
New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
$out = (Resolve-Path -LiteralPath $OutputDirectory).Path
if (-not $ExistingOmr) {
    if (-not $Audiveris) {
        $candidates = @(
            (Join-Path $PSScriptRoot '../../.work/omr-benchmark/audiveris/SourceDir/Audiveris/Audiveris.exe'),
            (Join-Path $env:ProgramFiles 'Audiveris/Audiveris.exe')
        )
        $Audiveris = $candidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    }
    if (-not $Audiveris) { throw 'Install Audiveris 5.11 and supply -Audiveris or FOLIO_AUDIVERIS. See README.md.' }
    # Unique run directory prevents accidentally importing stale output after failed recognition.
    $run = Join-Path $out ('audiveris-' + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $run | Out-Null
    $previousPreference = $ErrorActionPreference
    try {
        # Windows PowerShell 5 treats native informational stderr as ErrorRecord objects.
        $ErrorActionPreference = 'Continue'
        & $Audiveris -batch -transcribe -output $run -- $source 2>&1 | Tee-Object -FilePath (Join-Path $run 'analysis.log')
        $runExit = $LASTEXITCODE
    } finally { $ErrorActionPreference = $previousPreference }
    if ($runExit -ne 0) { throw "Audiveris failed: $runExit. See analysis.log." }
    $results = @(Get-ChildItem -LiteralPath $run -Recurse -Filter '*.omr')
    if ($results.Count -ne 1) { throw 'Expected one OMR book; inspect analysis.log.' }
    $ExistingOmr = $results[0].FullName
}
$target = Join-Path $out ([IO.Path]::GetFileNameWithoutExtension($source) + '.folio-structure.json')
& $Python -X utf8 (Join-Path $PSScriptRoot 'export_structure.py') $ExistingOmr --source $source --out $target
if ($LASTEXITCODE -ne 0) { throw 'Folio conversion failed; existing app structure has not changed.' }
Write-Output "Import in Folio: Reader > Small measures / cursor > Import Audiveris analysis"
Write-Output $target
