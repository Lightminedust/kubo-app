# One service, told what to do. Nothing else is stopped with it unless it depends on it.
$name = $given[0]
switch ($given[1]) {
    'start' { Start-Service -Name $name }
    'stop' { Stop-Service -Name $name -Force }
    { $_ -in 'restart', 'reload', 'reload-or-restart' } { Restart-Service -Name $name -Force }
    'try-restart' { if ((Get-Service -Name $name).Status -eq 'Running') { Restart-Service -Name $name -Force } }
    { $_ -in 'enable', 'unmask' } {
        Set-Service -Name $name -StartupType $(if ($given[1] -eq 'enable') { 'Automatic' } else { 'Manual' })
        if ($given[2] -eq 'now') { Start-Service -Name $name }
    }
    'disable' { Set-Service -Name $name -StartupType Manual; if ($given[2] -eq 'now') { Stop-Service -Name $name -Force } }
    'mask' { Set-Service -Name $name -StartupType Disabled; if ($given[2] -eq 'now') { Stop-Service -Name $name -Force } }
}
