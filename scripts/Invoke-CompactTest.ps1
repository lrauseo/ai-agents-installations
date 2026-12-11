# PowerShell 7+: run an existing test command, retain full output outside the repo.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Command,
    [string[]]$Arguments = @(),
    [string]$WorkingDirectory = (Get-Location).Path,
    [ValidateRange(0,200)][int]$FailureTail = 40
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$log = Join-Path ([IO.Path]::GetTempPath()) ("agent-test-" + [guid]::NewGuid() + ".log")
$timer = [Diagnostics.Stopwatch]::StartNew()
$code = 1
$started = $false
Push-Location -LiteralPath $WorkingDirectory
try {
    $resolved = Get-Command -Name $Command -ErrorAction Stop
    if ($resolved.CommandType -notin @('Application','ExternalScript')) {
        throw "Use an executable or script file, not a shell expression."
    }
    $global:LASTEXITCODE = 0
    $started = $true
    & $resolved.Source @Arguments *> $log
    $code = $LASTEXITCODE
    if ($null -eq $code) { $code = 1 }
} catch {
    $_ | Out-String | Add-Content -LiteralPath $log
    $code = 1
} finally {
    Pop-Location
    $timer.Stop()
}
# An exit code is command evidence, not proof of test counts or coverage.
[ordered]@{
    status = if ($code -eq 0 -and $started) { 'PASS' } else { 'FAIL' }
    command = $Command
    arguments = $Arguments
    directory = $WorkingDirectory
    exit_code = $code
    duration_seconds = [Math]::Round($timer.Elapsed.TotalSeconds, 2)
    test_counts = $null
    log_path = $log
} | ConvertTo-Json -Depth 4 -Compress
if ($code -ne 0 -and $FailureTail -gt 0 -and (Test-Path -LiteralPath $log)) {
    # Logs may contain secrets. Default to a bounded tail; use -FailureTail 0 for sensitive commands.
    Get-Content -LiteralPath $log -Tail $FailureTail | ForEach-Object {
        if ($_.Length -gt 500) { $_.Substring(0,500) + ' [truncated]' } else { $_ }
    }
}
exit $code
