# Only stop marked Java processes launched from this checkout. No middleware.
$base = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$root = (Get-Item -LiteralPath $base).Parent.FullName
$procs = Get-CimInstance Win32_Process -Filter "Name='java.exe'"
foreach ($proc in $procs) {
    if ($proc.CommandLine -notmatch '(?:^|\s)-Dmall\.launcher=mall-local-trade\s') { continue }
    if ($proc.CommandLine -notmatch ' -jar target\\mall-(gateway|chat|dispatch|order|shop|user)-0\.0\.1-SNAPSHOT(-exec)?\.jar ') { continue }
    $parent = Get-CimInstance Win32_Process -Filter "ProcessId=$($proc.ParentProcessId)"
    if ($null -eq $parent -or $parent.Name -ne 'cmd.exe') { continue }
    if ($parent.CommandLine.IndexOf("$root\mall\mall-",[StringComparison]::OrdinalIgnoreCase) -lt 0) { continue }
    $handle = Get-Process -Id $proc.ProcessId -ErrorAction Stop
    if ([Math]::Abs(($handle.StartTime - $proc.CreationDate).TotalSeconds) -lt 2) {
        Stop-Process -InputObject $handle -ErrorAction Stop
    }
}
