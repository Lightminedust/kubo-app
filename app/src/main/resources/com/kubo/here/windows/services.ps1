# What the settings of every service of this Windows say.
$k = [Microsoft.Win32.Registry]::LocalMachine.OpenSubKey('SYSTEM\CurrentControlSet\Services')
foreach ($n in $k.GetSubKeyNames()) {
    $r = try { $k.OpenSubKey($n) } catch { $null }
    if (-not $r) { continue }
    $type = $r.GetValue('Type')
    if ($type -band 0x30) {
        $again = 0
        $f = $r.GetValue('FailureActions')
        if ($f -and $f.Length -ge 28 -and [BitConverter]::ToInt32($f, 20) -eq 1) { $again = [Math]::Max(1, [BitConverter]::ToInt32($f, 24)) }
        $t = $r.OpenSubKey('TriggerInfo')
        (($n, $r.GetValue('Start'), $r.GetValue('DelayedAutostart'), $r.GetValue('ObjectName'), $again, (@($r.GetValue('DependOnService')) -join ' '), $type,
            $r.GetValue('ImagePath'), [int][bool]$t) | ForEach-Object { "$_" -replace '[\t\r\n]+', ' ' }) -join "`t"
        if ($t) { $t.Close() }
    }
    $r.Close()
}
