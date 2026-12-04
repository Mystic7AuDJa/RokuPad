# RokuPad M0 probe (Windows PowerShell 5.1 or PowerShell 7).
# Usage: .\probe.ps1 -TV 192.168.1.50 [-OutDir fixtures]
param(
  [Parameter(Mandatory = $true)][string]$TV,
  [string]$OutDir = "fixtures"
)
$ErrorActionPreference = "Continue"
$Base = "http://${TV}:8060"
$Out = Join-Path (Get-Location) $OutDir
New-Item -ItemType Directory -Force -Path $Out | Out-Null
$Log = Join-Path $Out "probe-results.tsv"
[IO.File]::WriteAllText($Log, "probe`tstatus`tbytes`tbody_first_120`n")

function Record($name, $status, $file) {
  $bytes = 0; $snippet = ""
  if (Test-Path $file) {
    $bytes = (Get-Item $file).Length
    $raw = Get-Content -Path $file -Raw -ErrorAction SilentlyContinue
    if ($raw) { $snippet = ($raw.Substring(0, [Math]::Min(120, $raw.Length)) -replace "[\r\n\t]", " ") }
  }
  $line = "$name`t$status`t$bytes`t$snippet"
  Write-Host $line
  [IO.File]::AppendAllText($Log, $line + "`n")
}

function Get-Ecp($path, $outName) {
  $file = Join-Path $Out $outName
  $code = & curl.exe -sS --max-time 5 -o $file -w "%{http_code}" "$Base/$path" 2>$null
  if ($LASTEXITCODE -ne 0) { $code = "ERR" }
  Record "GET $path" $code $file
}

function Post-Ecp($path) {
  $tmp = [IO.Path]::GetTempFileName()
  $code = & curl.exe -sS --max-time 5 -X POST -o $tmp -w "%{http_code}" "$Base/$path" 2>$null
  if ($LASTEXITCODE -ne 0) { $code = "ERR" }
  Record "POST $path" $code $tmp
  Remove-Item $tmp -ErrorAction SilentlyContinue
}

Write-Host "== GET probes (fixtures) =="
Get-Ecp "query/device-info" "device-info.xml"
Get-Ecp "query/active-app" "active-app.xml"
Get-Ecp "query/apps" "apps.xml"
$appsFile = Join-Path $Out "apps.xml"
$m = $null
if (Test-Path $appsFile) { $m = [regex]::Match((Get-Content $appsFile -Raw), 'id="([0-9A-Za-z_.-]+)"') }
if ($m -and $m.Success) { $id = $m.Groups[1].Value; Get-Ecp "query/icon/$id" "icon-$id.png" } else { Write-Host "no app id found; skipping icon" }
Write-Host "Check device-info for: vendor-name model-name software-version serial-number power-mode supports-private-listening"

Write-Host "== Basic keys =="
Post-Ecp "keypress/Home"
Post-Ecp "keypress/VolumeUp"
Post-Ecp "search/browse?keyword=test"

Read-Host "On the TV open Home > Search so a text field is focused, then press Enter here"
Write-Host "== Literal characters =="
Post-Ecp "keypress/Lit_a"
Post-Ecp "keypress/Lit_%20"
Post-Ecp "keypress/Lit_+"
Post-Ecp "keypress/Lit_%2B"
Post-Ecp "keypress/Lit_%40"
Post-Ecp "keypress/Lit_@"
Post-Ecp "keypress/Lit_%E2%82%AC"
Post-Ecp "keypress/Backspace"
Post-Ecp "keypress/Enter"
Write-Host "Write down what actually appeared on the TV for each Lit_ probe (the TSV only has HTTP codes)."

Write-Host ""
Write-Host "== DESTRUCTIVE section (last) =="
Write-Host "WARNING: if PowerOn fails the TV may drop off the network and need its physical remote/button."
$ans = Read-Host "Type YES to continue, anything else to stop"
if ($ans -ceq "YES") {
  Post-Ecp "keypress/PowerOff"
  Write-Host "waiting 20 s for standby..."; Start-Sleep -Seconds 20
  Get-Ecp "query/device-info" "device-info-after-poweroff.xml"
  Post-Ecp "keypress/PowerOn"
  Start-Sleep -Seconds 10
  Get-Ecp "query/device-info" "device-info-after-poweron.xml"
  Write-Host "If the TV is on: testing Power (toggle) off then on."
  Post-Ecp "keypress/Power"; Start-Sleep -Seconds 15; Post-Ecp "keypress/Power"; Start-Sleep -Seconds 10
  $s2 = Read-Host "Also test Sleep? Type YES"
  if ($s2 -ceq "YES") { Post-Ecp "keypress/Sleep" }
}
Write-Host "Done. Results: $Log"
