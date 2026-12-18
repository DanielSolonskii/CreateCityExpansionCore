#requires -Version 7.0
param(
    [switch]$Grafana,
    [switch]$Check,
    [ValidateRange(1024,65535)][int]$LocalPort = 0
)
$ErrorActionPreference = 'Stop'
$remotePort = if ($Grafana) { 3000 } else { 8787 }
if (!$LocalPort) { $LocalPort = $remotePort }
$origin = "http://127.0.0.1:$LocalPort"
$path = if ($Grafana) { '/d/recreated-ops' } else { '/' }
$read = if ($Grafana) {
    'cat /etc/recreated-monitoring/secrets/grafana-password'
} else {
    'sed -n "s/^ANALYTICS_ADMIN_KEY=//p" /opt/create-server/secrets/analytics-dashboard.env'
}
# The key stays in the SSH pipe. Never put it in a URL, a command line or a log.
$info = [Diagnostics.ProcessStartInfo]::new((Get-Command ssh -CommandType Application | Select-Object -First 1).Source)
$info.UseShellExecute = $false
$info.CreateNoWindow = $true
$info.RedirectStandardInput = $true
$info.RedirectStandardOutput = $true
foreach ($arg in @('-T','-o','BatchMode=yes','-o','StrictHostKeyChecking=yes','-o','ConnectTimeout=12',
                   '-o','ExitOnForwardFailure=yes','-o','ServerAliveInterval=20','-o','ServerAliveCountMax=3',
                   '-L',"127.0.0.1:${LocalPort}:127.0.0.1:$remotePort",'root@200.169.183.141',"$read && cat >/dev/null")) {
    $info.ArgumentList.Add($arg)
}
$tunnel = [Diagnostics.Process]::Start($info)
$credential = $null
$copied = $false
try {
    $line = $tunnel.StandardOutput.ReadLineAsync()
    if (!$line.Wait(20000) -or $line.Result -cnotmatch '^[0-9a-f]{64}$' -or $tunnel.HasExited) {
        throw 'Не удалось открыть SSH-туннель или получить данные доступа.'
    }
    $credential = $line.Result
    $request = @{ NoProxy=$true; MaximumRedirection=0; TimeoutSec=60; ErrorAction='Stop' }
    if ($Grafana) {
        $basic = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("admin:$credential"))
        $panel = Invoke-RestMethod "$origin/api/dashboards/uid/recreated-ops" -Headers @{Authorization="Basic $basic"} @request
        if ($panel.dashboard.uid -ne 'recreated-ops') { throw 'Панель Grafana не найдена.' }
        Write-Host 'Grafana доступна. Пользователь admin.'
    } else {
        $report = Invoke-RestMethod "$origin/api/overview?days=1" -Headers @{Authorization="Bearer $credential"} @request
        if ($report.sync.status -ne 'ok') { throw 'Проверьте синхронизацию с PostgreSQL.' }
        $lastSync = ([DateTimeOffset]$report.sync.lastSuccess).ToUniversalTime().ToString('u')
        Write-Host "Доступно записей $($report.sync.rows). Последняя синхронизация $lastSync."
    }
    if ($Check) { return }
    Write-Host "$origin$path"
    Start-Process "$origin$path"
    Write-Host 'Команда C копирует ключ в буфер обмена. При включённой истории буфера он может в ней сохраниться.'
    while (!$tunnel.HasExited) {
        $action = Read-Host 'C — скопировать ключ, Enter — закрыть туннель'
        if ($action -ne 'C') { break }
        Set-Clipboard -Value $credential
        $copied = $true
        Write-Host 'Вставьте ключ в браузере. Оставьте это окно открытым на время работы.'
    }
} finally {
    $tunnel.StandardInput.Close()
    if (!$tunnel.WaitForExit(2000)) { $tunnel.Kill() }
    $tunnel.Dispose()
    if ($copied -and (Get-Clipboard -Raw) -ceq $credential) { Set-Clipboard -Value '' }
}
