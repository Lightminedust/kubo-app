# What the battery holds now, and what it held when it was made.
$f = Join-Path ([IO.Path]::GetTempPath()) "kubo-battery-$PID.xml"
try {
    $null = & "$env:SystemRoot\System32\powercfg.exe" /batteryreport /xml /output $f
    foreach ($b in ([xml](Get-Content -LiteralPath $f -Raw)).BatteryReport.Batteries.Battery) { "$($b.DesignCapacity)`t$($b.FullChargeCapacity)" }
} finally { Remove-Item -LiteralPath $f -ErrorAction SilentlyContinue }
