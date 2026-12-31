# The accounts of this computer and its groups, with who is in them.
$homes = @{}
foreach ($p in Get-ChildItem 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion\ProfileList') {
    $homes[$p.PSChildName] = $p.GetValue('ProfileImagePath')
}
$zero = [datetime]'1970-01-01'
foreach ($u in Get-LocalUser) {
    $last = if ($u.LastLogon) { [int64]($u.LastLogon.ToUniversalTime() - $zero).TotalSeconds } else { 0 }
    $set = if ($u.PasswordLastSet) { [int64]($u.PasswordLastSet.ToUniversalTime() - $zero).TotalSeconds } else { 0 }
    $ends = if ($u.AccountExpires) { [int64]($u.AccountExpires.ToUniversalTime() - $zero).TotalSeconds } else { 0 }
    (('user', $u.Name, $u.SID.Value, $u.Enabled, $u.FullName, $u.Description, $homes[$u.SID.Value], $last, $set, $u.PasswordRequired, $ends, $u.PrincipalSource) | ForEach-Object { "$_" -replace '[\t\r\n]+', ' ' }) -join "`t"
}
$c = [ADSI]"WinNT://$env:COMPUTERNAME"
foreach ($g in Get-LocalGroup) {
    $m = @()
    try {
        $m = @(([ADSI]"WinNT://$env:COMPUTERNAME/$($g.Name),group").Invoke('Members') | ForEach-Object { $_.GetType().InvokeMember('Name', 'GetProperty', $null, $_, $null) })
    } catch { }
    (('group', $g.Name, $g.SID.Value, $g.Description, ($m -join ',')) | ForEach-Object { "$_" -replace '[\t\r\n]+', ' ' }) -join "`t"
}
