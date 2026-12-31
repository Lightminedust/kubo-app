# How hot the parts are that say it to anybody, in tenths of a degree above the absolute zero.
Get-CimInstance Win32_PerfFormattedData_Counters_ThermalZoneInformation | ForEach-Object { "$($_.Name)`t$($_.HighPrecisionTemperature)" }
