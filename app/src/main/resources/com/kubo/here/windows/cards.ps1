# The network cards: what went through them, and their addresses.
foreach ($n in [Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces()) {
    $s = $n.GetIPStatistics()
    $p = $n.GetIPProperties()
    $index = try { $p.GetIPv4Properties().Index } catch { try { $p.GetIPv6Properties().Index } catch { 0 } }
    $mtu = try { $p.GetIPv4Properties().Mtu } catch { 0 }
    $a = @($p.UnicastAddresses | ForEach-Object { $_.Address.ToString() + '/' + $_.PrefixLength }) -join ','
    $g = @($p.GatewayAddresses | ForEach-Object { $_.Address.ToString() }) -join ','
    $d = @($p.DnsAddresses | ForEach-Object { $_.ToString() }) -join ','
    (($n.Name, $n.NetworkInterfaceType, $n.OperationalStatus, $n.GetPhysicalAddress().ToString(), $s.BytesReceived, $s.UnicastPacketsReceived,
        $s.IncomingPacketsWithErrors, $s.IncomingPacketsDiscarded, $s.BytesSent, $s.UnicastPacketsSent, $s.OutgoingPacketsWithErrors,
        $s.OutgoingPacketsDiscarded, $index, $mtu, $n.Speed, $n.Description, $a, $g, $d, $p.DnsSuffix) | ForEach-Object { "$_" -replace '[\t\r\n]+', ' ' }) -join "`t"
}
