# One scheduled task of Windows, told what to do; or those Kubo keeps in a folder of its own, written again.
$s = New-Object -ComObject Schedule.Service
$s.Connect()
$root = $s.GetFolder('\')
switch ($given[0]) {
    'start' { $null = $root.GetTask($given[1]).Run($null) }
    'stop' { $root.GetTask($given[1]).Stop(0) }
    'enable' { $root.GetTask($given[1]).Enabled = $true }
    'disable' { $root.GetTask($given[1]).Enabled = $false }
    'write' {
        $f = try { $root.GetFolder('Kubo') } catch { $root.CreateFolder('Kubo') }
        $kept = @{}
        for ($i = 1; $i + 1 -lt $given.Count; $i += 2) {
            $null = $f.RegisterTask($given[$i], $given[$i + 1], 6, $null, $null, 3)
            $kept[$given[$i]] = 1
        }
        foreach ($t in @($f.GetTasks(1))) { if (-not $kept[$t.Name] -and $t.Name -like 'kubo-*') { $f.DeleteTask($t.Name, 0) } }
        # Its folder goes with the last one, unless somebody keeps something of theirs in it.
        if (-not @($f.GetTasks(1)).Count -and -not @($f.GetFolders(0)).Count) { $root.DeleteFolder('Kubo', 0) }
    }
}
