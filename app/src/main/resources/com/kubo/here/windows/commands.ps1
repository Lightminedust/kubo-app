# How these processes were started; every one when none is named.
$about = if ($given.Count) { @{ Filter = (@($given | ForEach-Object { "ProcessId=$([int]$_)" }) -join ' or ') } } else { @{ } }
foreach ($p in Get-CimInstance Win32_Process -Property ProcessId, CommandLine, ExecutablePath @about) { "$($p.ProcessId)`t$($p.ExecutablePath)`t$($p.CommandLine -replace '\s+', ' ')" }
