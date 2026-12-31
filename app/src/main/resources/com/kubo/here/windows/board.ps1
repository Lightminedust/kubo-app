# Who made this computer, as its first program keeps it.
$b = [Microsoft.Win32.Registry]::LocalMachine.OpenSubKey('HARDWARE\DESCRIPTION\System\BIOS')
foreach ($n in 'SystemManufacturer', 'SystemProductName', 'EnclosureType', 'BaseBoardManufacturer', 'BaseBoardProduct', 'BIOSVendor', 'BIOSVersion', 'BIOSReleaseDate') {
    "$n=$($b.GetValue($n))"
}
$t = [Microsoft.Win32.Registry]::LocalMachine.OpenSubKey('SYSTEM\CurrentControlSet\Services\W32Time\Parameters')
"Clock=$($t.GetValue('Type'))"
