# What the firewall of Windows does with who comes in, on the network this computer goes out by.
$f = New-Object -ComObject HNetCfg.FwPolicy2
$now = [int]$f.CurrentProfileTypes
$one = 0
try {
    $m = [Activator]::CreateInstance([Type]::GetTypeFromCLSID([Guid]'DCB00C01-570F-4A9B-8D69-199FDBA5723B'))
    foreach ($n in $m.GetNetworks(1)) { if ($n.IsConnectedToInternet) { $one = (4, 2, 1)[[int]$n.GetCategory()] } }
} catch { }
if (-not ($now -band $one)) { $one = if ($now -band 4) { 4 } elseif ($now -band 2) { 2 } else { 1 } }
"now`t$one`t$([int]$f.FirewallEnabled($one))`t$($f.DefaultInboundAction($one))`t$($f.DefaultOutboundAction($one))`t$([int]$f.BlockAllInboundTraffic($one))"
foreach ($r in $f.Rules) {
    if ($r.Direction -ne 1 -or -not $r.Enabled -or -not ($r.Profiles -band $one)) { continue }
    if ($r.Protocol -notin 6, 17, 256 -or $r.LocalAppPackageId -or $r.LocalUserOwner) { continue }
    $app = [Environment]::ExpandEnvironmentVariables("$($r.ApplicationName)")
    (("rule", $r.Action, $r.Protocol, $r.LocalPorts, $app, $r.serviceName, $r.RemoteAddresses, $r.Profiles, $r.Name, $r.Description) |
        ForEach-Object { "$_" -replace '[\t\r\n]+', ' ' }) -join "`t"
}
