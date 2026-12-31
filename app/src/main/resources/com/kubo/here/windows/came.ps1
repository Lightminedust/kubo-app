# Who opened a session here and closed it, the newest first; or who was refused, which only an administrator is told.
$zero = [DateTime]::SpecifyKind([DateTime]'1970-01-01', 'Utc')
function At($e) { [int64]($e.TimeCreated.ToUniversalTime() - $zero).TotalSeconds }
$which = if ($given[0] -eq 'refused') { @{ LogName = 'Security'; Id = 4625 } } else { @{ LogName = 'System'; ProviderName = 'Microsoft-Windows-Winlogon'; Id = 7001, 7002 } }
$found = try { Get-WinEvent -FilterHashtable $which -MaxEvents 600 } catch { if ($_.FullyQualifiedErrorId -notlike '*NoMatchingEventsFound*') { throw } }
foreach ($e in $found) {
    $p = $e.Properties
    if ($e.Id -eq 4625) { "refused`t$(At $e)`t$($p[5].Value)`t$($p[19].Value)" -replace '[\r\n]+', ' ' }
    else { "$(if ($e.Id -eq 7001) { 'in' } else { 'out' })`t$(At $e)`t$($p[1].Value)`t$($p[0].Value)" }
}
