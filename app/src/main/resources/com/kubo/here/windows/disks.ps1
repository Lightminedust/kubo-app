# The disks and what each is cut into.
$n = 'root/Microsoft/Windows/Storage'
foreach ($d in Get-CimInstance -Namespace $n -ClassName MSFT_PhysicalDisk) {
    (('disk', $d.DeviceId, $d.FriendlyName, $d.MediaType, $d.BusType, $d.Size, $d.HealthStatus, $d.SerialNumber) | ForEach-Object { "$_" -replace '[\t\r\n]+', ' ' }) -join "`t"
}
foreach ($p in Get-CimInstance -Namespace $n -ClassName MSFT_Partition) {
    ('part', $p.DiskNumber, $p.PartitionNumber, "$($p.DriveLetter)".Trim([char]0, ' '), $p.Size, $p.GptType) -join "`t"
}
