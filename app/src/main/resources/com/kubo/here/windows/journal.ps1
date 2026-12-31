# What was written in the journals of Windows, the newest first: how many, since and until when, what about, and the names of it.
$most = [int]$given[0]; $since = [int64]$given[1]; $until = [int64]$given[2]; $what = $given[3]
$names = @($given[4] -split "`n" | Where-Object { $_ })
$zero = [DateTime]::SpecifyKind([DateTime]'1970-01-01', 'Utc')
$when = ''
if ($since) { $when += " and TimeCreated[@SystemTime>='" + $zero.AddMilliseconds($since).ToString('o') + "']" }
if ($until) { $when += " and TimeCreated[@SystemTime<='" + $zero.AddMilliseconds($until).ToString('o') + "']" }
function One($path, $about) { '<Select Path="' + $path + '">' + [Security.SecurityElement]::Escape($about) + '</Select>' }
$from = (@($names | Where-Object { $_ -notmatch '"' } | ForEach-Object { 'Provider[@Name="' + $_ + '"]' }) -join ' or ')
$q = switch ($what) {
    'unit' {
        # Its name in words is in the language this computer spoke then: the short one is told beside, in hexadecimal.
        $told = @(foreach ($n in $names) {
            if ($n -match '"') { continue }
            'Data[@Name="param1"]="' + $n + '"'
            foreach ($end in '', '/1', '/4') { 'Binary="' + ([BitConverter]::ToString([Text.Encoding]::Unicode.GetBytes("$n$end$([char]0)")) -replace '-') + '"' }
        }) -join ' or '
        One 'System' ('*[System[Provider[@Name="Service Control Manager"]' + $when + '] and EventData[' + $told + ']]')
        One 'System' "*[System[($from)$when]]"
        One 'Application' "*[System[($from)$when]]"
    }
    'task' {
        if ((Get-WinEvent -ListLog 'Microsoft-Windows-TaskScheduler/Operational').IsEnabled) {
            foreach ($n in $names) { if ($n -notmatch '"') { One 'Microsoft-Windows-TaskScheduler/Operational' ('*[System[EventID>0' + $when + '] and EventData[Data[@Name="TaskName"]="' + $n + '"]]') } }
        }
    }
    'tag' { One 'System' "*[System[($from)$when]]"; One 'Application' "*[System[($from)$when]]"; if ($names -contains 'OpenSSH') { One 'OpenSSH/Operational' "*[System[($from)$when]]" } }
    'kernel' { One 'System' "*[System[Provider[@Name='Microsoft-Windows-Kernel-Power' or @Name='Microsoft-Windows-Kernel-General' or @Name='Microsoft-Windows-WHEA-Logger' or @Name='disk' or @Name='Ntfs' or @Name='BugCheck' or @Name='Microsoft-Windows-Resource-Exhaustion-Detector']$when]]" }
    default { One 'System' "*[System[Level>=0$when]]"; One 'Application' "*[System[Level>=0$when]]" }
}
if (-not $q) { return }
$found = try { Get-WinEvent -FilterXml ('<QueryList><Query Id="0">' + ($q -join '') + '</Query></QueryList>') -MaxEvents $most } catch {
    if ($_.FullyQualifiedErrorId -notlike '*NoMatchingEventsFound*') { throw }
}
foreach ($e in $found) {
    $said = $e.Message
    if (-not $said) { $said = (@($e.Properties | ForEach-Object { "$($_.Value)" }) -join ' ') }
    (([int64]($e.TimeCreated.ToUniversalTime() - $zero).TotalMilliseconds), $e.ProviderName, $e.ProcessId, $e.Level, ("$said".Trim() -replace '\r?\n', [string][char]1 -replace '\t', ' ')) -join "`t"
}
