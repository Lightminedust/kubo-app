# What Windows does by itself at given hours, and how it went the last time.
$s = New-Object -ComObject Schedule.Service
$s.Connect()
$zero = [DateTime]::SpecifyKind([DateTime]'1970-01-01', 'Utc')
function At($d) { if ($d.Year -lt 2000) { 0 } else { [int64]($d.ToUniversalTime() - $zero).TotalSeconds } }
$todo = New-Object Collections.Stack
$todo.Push($s.GetFolder('\'))
while ($todo.Count) {
    $f = $todo.Pop()
    foreach ($d in $f.GetFolders(0)) { $todo.Push($d) }
    foreach ($t in $f.GetTasks(1)) {
        $x = $t.Definition
        $own = $t.Path -notlike '\Microsoft\*'
        $when = @(foreach ($r in $x.Triggers) {
            if (-not $r.Enabled -or $r.Type -notin 1, 2, 3, 4, 5, 8, 9) { continue }
            if (-not $own -and $r.Type -gt 5) { continue }
            ($r.Type, $r.StartBoundary, $r.Repetition.Interval, $r.DaysInterval, $r.WeeksInterval, $r.DaysOfWeek, $r.DaysOfMonth, $r.MonthsOfYear, $r.WeeksOfMonth, $r.RunOnLastDayOfMonth) -join '|'
        }) -join ';'
        if (-not $when -and -not $own) { continue }
        $a = @($x.Actions | Where-Object { $_.Type -eq 0 })[0]
        (('job', $t.Path, [int]$t.Enabled, $t.State, (At $t.LastRunTime), $t.LastTaskResult, (At $t.NextRunTime), $when, $a.Path, $a.Arguments, $a.WorkingDirectory,
            "$($x.Principal.UserId)$($x.Principal.GroupId)", $x.Principal.RunLevel, $x.RegistrationInfo.Description, $x.RegistrationInfo.Author) |
            ForEach-Object { "$_" -replace '[\t\r\n]+', ' ' }) -join "`t"
    }
}
