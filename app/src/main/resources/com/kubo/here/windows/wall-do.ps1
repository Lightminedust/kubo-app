# One rule of the firewall of Windows, put in or taken out. One that Kubo did not write is only switched off.
function Tasks { $s = New-Object -ComObject Schedule.Service; $s.Connect(); $s.GetFolder('\') }
# What was to close a port at its hour goes with the rule that opened it.
function Forget($name) {
    $root = Tasks
    $d = try { $root.GetFolder('Kubo') } catch { return }
    $task = 'close-' + ($name -replace '^Kubo allow ' -replace '[^A-Za-z0-9]+', '-')
    if (@($d.GetTasks(1) | Where-Object { $_.Name -eq $task }).Count) { $d.DeleteTask($task, 0) }
    if (-not @($d.GetTasks(1)).Count -and -not @($d.GetFolders(0)).Count) { $root.DeleteFolder('Kubo', 0) }
}
switch ($given[0]) {
    'on' { Set-NetFirewallProfile -All -Enabled True }
    'off' { Set-NetFirewallProfile -All -Enabled False }
    'add' {
        $f = New-Object -ComObject HNetCfg.FwPolicy2
        # Said again, it is the same rule with another end, or with none: Windows would keep both.
        while ($true) {
            $r = try { $f.Rules.Item($given[6]) } catch { $null }
            if (-not $r -or $r.Grouping -ne 'Kubo') { break }
            $f.Rules.Remove($given[6])
            Forget $given[6]
        }
        $r = New-Object -ComObject HNetCfg.FWRule
        $r.Name = $given[6]; $r.Description = $given[5]; $r.Grouping = 'Kubo'
        $r.Protocol = [int]$given[2]
        if ($given[3]) { $r.LocalPorts = $given[3] }
        if ($given[4]) { $r.RemoteAddresses = $given[4] }
        $r.Direction = 1; $r.Action = [int]$given[1]; $r.Profiles = 0x7fffffff; $r.Enabled = $true
        $f.Rules.Add($r)
    }
    'out' {
        $f = New-Object -ComObject HNetCfg.FwPolicy2
        $n = 0
        foreach ($r in @($f.Rules)) {
            if ($r.Direction -ne 1 -or -not $r.Enabled -or $r.Name -ne $given[1]) { continue }
            $app = [Environment]::ExpandEnvironmentVariables("$($r.ApplicationName)")
            if ("$($r.Action)|$($r.Protocol)|$($r.LocalPorts)|$app|$($r.serviceName)|$($r.RemoteAddresses)|$($r.Profiles)" -ne $given[2]) { continue }
            if ($r.Grouping -eq 'Kubo') { $f.Rules.Remove($r.Name); Forget $r.Name } else { $r.Enabled = $false }
            $n++
        }
        if (-not $n) { throw 'Could not delete non-existent rule' }
    }
    # As Windows itself, so that nobody has to be there; read by all, changed by none but an administrator.
    'late' {
        $root = Tasks
        $d = try { $root.GetFolder('Kubo') } catch { $root.CreateFolder('Kubo') }
        $null = $d.RegisterTask($given[1], $given[2], 6, 'SYSTEM', $null, 5, 'D:P(A;;FA;;;BA)(A;;FA;;;SY)(A;;FR;;;AU)')
    }
}
