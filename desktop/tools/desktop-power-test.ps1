[CmdletBinding()]
param(
    [int]$DurationSeconds = 60,
    [int]$IntervalSeconds = 2,
    [string]$ProcessName = 'mov-desktop'
)

$ErrorActionPreference = 'Stop'
$output = Join-Path (Get-Location) 'desktop-power-sample.csv'
$rows = New-Object System.Collections.Generic.List[object]
$deadline = (Get-Date).AddSeconds($DurationSeconds)

Write-Host "Sampling $ProcessName for $DurationSeconds seconds..."
while ((Get-Date) -lt $deadline) {
    $processes = @(Get-Process -Name $ProcessName -ErrorAction SilentlyContinue)
    if ($processes.Count -eq 0) {
        $rows.Add([pscustomobject]@{
            Timestamp = (Get-Date).ToString('o')
            Pid = ''
            CPUSeconds = ''
            WorkingSetMB = ''
            Threads = ''
            Responding = ''
        })
    } else {
        foreach ($process in $processes) {
            $rows.Add([pscustomobject]@{
                Timestamp = (Get-Date).ToString('o')
                Pid = $process.Id
                CPUSeconds = [math]::Round($process.CPU, 3)
                WorkingSetMB = [math]::Round($process.WorkingSet64 / 1MB, 1)
                Threads = $process.Threads.Count
                Responding = $process.Responding
            })
        }
    }
    Start-Sleep -Seconds $IntervalSeconds
}

$rows | Export-Csv -LiteralPath $output -NoTypeInformation -Encoding UTF8
Write-Host "Wrote $output"
