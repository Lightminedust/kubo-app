# The battery: how full it is, and whether it feeds this computer.
Get-CimInstance Win32_Battery | ForEach-Object { "now`t$($_.EstimatedChargeRemaining)`t$($_.BatteryStatus)" }
