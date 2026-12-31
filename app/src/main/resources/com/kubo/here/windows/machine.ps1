# What does not change while this computer runs: what it is, since when it is on, whose session this is.
$o = Get-CimInstance Win32_OperatingSystem -Property Caption, Version, LastBootUpTime, OSArchitecture
$v = Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion'
"name=" + ($o.Caption -replace '^Microsoft ', '')
"version=" + $o.Version + '.' + $v.UBR
"release=" + $v.DisplayVersion
"boot=" + [int64]($o.LastBootUpTime.ToUniversalTime() - [datetime]'1970-01-01').TotalMilliseconds
"cpu=" + (Get-ItemProperty 'HKLM:\HARDWARE\DESCRIPTION\System\CentralProcessor\0').ProcessorNameString.Trim()
"mhz=" + (Get-ItemProperty 'HKLM:\HARDWARE\DESCRIPTION\System\CentralProcessor\0').'~MHz'
"id=" + (Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Cryptography').MachineGuid
$b = Get-ItemProperty 'HKLM:\HARDWARE\DESCRIPTION\System\BIOS'
"maker=" + $b.SystemManufacturer
"model=" + $b.SystemProductName
"board=" + $b.BaseBoardProduct
"bios=" + $b.BIOSVersion
$me = [Security.Principal.WindowsIdentity]::GetCurrent()
"account=" + $me.Name
"sid=" + $me.User.Value
"elevated=" + (New-Object Security.Principal.WindowsPrincipal $me).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
# The group is there without its rights until Windows is asked for them.
"admin=" + [bool]($me.Claims | Where-Object { $_.Value -eq 'S-1-5-32-544' })
