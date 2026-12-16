<#
.SYNOPSIS
    Sends what's playing on this Windows PC to DeskCam's Music clock face (song, artist, album art,
    position), so the phone can show it with synced lyrics.

.DESCRIPTION
    Reads the same "now playing" info Windows shows in its media flyout (Spotify, browsers, YouTube,
    VLC, Apple Music, most media apps) and posts it to the phone over your Wi-Fi every few seconds.
    Nothing is installed; stop it with Ctrl+C or by closing the window.

    The key is shown in DeskCam: Settings -> Music -> Windows PC. The script finds the phone on your
    Wi-Fi by itself (a broadcast that only DeskCam answers, and only with the right key), and finds it
    again if its IP address changes. -Phone is optional: an address to try first.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File deskcam-nowplaying.ps1 -Key ABC123

.EXAMPLE
    # Run without a window (e.g. from a Startup shortcut):
    powershell -WindowStyle Hidden -ExecutionPolicy Bypass -File deskcam-nowplaying.ps1 -Key ABC123
#>
[CmdletBinding()]
param(
    [string]$Phone = '',
    [Parameter(Mandatory = $true)][string]$Key,
    [double]$IntervalSec = 1
)

$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSEdition -eq 'Core') {
    Write-Error 'Please run this with Windows PowerShell (powershell.exe), not PowerShell 7 (pwsh): it needs the Windows media API.'
    exit 1
}
$DefaultPort = 8765
$base = $null
if ($Phone) {
    if ($Phone -notmatch ':\d+$') { $Phone = "${Phone}:$DefaultPort" }
    $base = "http://$Phone"
}

# --- Finding the phone ----------------------------------------------------------------------------
function Convert-ToUInt32([byte[]]$b) { ([uint32]$b[0] -shl 24) -bor ([uint32]$b[1] -shl 16) -bor ([uint32]$b[2] -shl 8) -bor [uint32]$b[3] }
function Convert-ToIp([uint32]$n) { [Net.IPAddress]::Parse("$(($n -shr 24) -band 255).$(($n -shr 16) -band 255).$(($n -shr 8) -band 255).$($n -band 255)") }

function Get-SearchTargets {
    # Every address on each connected IPv4 network (up to 1024 per network), plus its broadcast
    # address. Many routers don't pass broadcasts on to Wi-Fi devices, so each address is also asked
    # directly: a few hundred tiny packets, sent only while looking for the phone.
    $seen = @{}
    [Net.IPAddress]::Broadcast
    foreach ($nic in [Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces()) {
        if ($nic.OperationalStatus -ne 'Up' -or $nic.NetworkInterfaceType -eq 'Loopback') { continue }
        foreach ($u in $nic.GetIPProperties().UnicastAddresses) {
            if ($u.Address.AddressFamily -ne 'InterNetwork' -or -not $u.IPv4Mask) { continue }
            $ip = Convert-ToUInt32 $u.Address.GetAddressBytes()
            $mask = Convert-ToUInt32 $u.IPv4Mask.GetAddressBytes()
            $net = $ip -band $mask
            $bcast = $net -bor (-bnot $mask -band [uint32]::MaxValue)
            if ($seen[$net] -or $bcast - $net -lt 2 -or ($u.Address.ToString() -like '169.254.*')) { continue }
            $seen[$net] = $true
            Convert-ToIp $bcast
            $last = [Math]::Min([double]$bcast - 1, [double]$net + 1024)
            for ($h = [double]$net + 1; $h -le $last; $h++) { if ($h -ne $ip) { Convert-ToIp ([uint32]$h) } }
        }
    }
}

function Find-Phone {
    # Asks the network "where is DeskCam?"; the phone answers with its port if the key matches.
    $udp = New-Object Net.Sockets.UdpClient 0
    try {
        $udp.EnableBroadcast = $true
        $udp.Client.ReceiveTimeout = 700
        $msg = [Text.Encoding]::UTF8.GetBytes("DESKCAM-FIND $Key")
        foreach ($t in Get-SearchTargets) {
            try { [void]$udp.Send($msg, $msg.Length, (New-Object Net.IPEndPoint $t, $DefaultPort)) } catch {}
        }
        $deadline = (Get-Date).AddSeconds(2)
        while ((Get-Date) -lt $deadline) {
            $from = New-Object Net.IPEndPoint ([Net.IPAddress]::Any), 0
            try { $data = $udp.Receive([ref]$from) } catch { continue }
            $text = [Text.Encoding]::UTF8.GetString($data)
            if ($text -match '^DESKCAM-HERE (\d+)') { return "http://$($from.Address):$($Matches[1])" }
            if ($text -like 'DESKCAM-WRONGKEY*') { $script:wrongKeyAt = "$($from.Address)" }
        }
    } finally {
        $udp.Close()
    }
    $null
}

# --- Windows Runtime media API --------------------------------------------------------------------
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
$null = [Windows.Storage.Streams.IRandomAccessStreamWithContentType, Windows.Storage.Streams, ContentType = WindowsRuntime]
$asTaskOp = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
} | Select-Object -First 1
# Called through reflection: PowerShell can't pick this overload for a WinRT stream object by itself.
$asStreamForRead = [System.IO.WindowsRuntimeStreamExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsStreamForRead' -and $_.GetParameters().Count -eq 1
} | Select-Object -First 1

function Wait-WinRt($op, [type]$type) {
    $task = $asTaskOp.MakeGenericMethod($type).Invoke($null, @($op))
    if (-not $task.Wait(5000)) { throw 'Windows media API timed out' }
    $task.Result
}

function Get-MediaSession($manager) {
    # Prefer whatever is actually playing; otherwise the session Windows considers current.
    $playing = @($manager.GetSessions()) | Where-Object { "$($_.GetPlaybackInfo().PlaybackStatus)" -eq 'Playing' } |
        Select-Object -First 1
    if ($playing) { return $playing }
    $manager.GetCurrentSession()
}

function Get-ArtBase64($props) {
    if (-not $props.Thumbnail) { return $null }
    $stream = Wait-WinRt ($props.Thumbnail.OpenReadAsync()) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])
    $net = $asStreamForRead.Invoke($null, @($stream))
    try {
        $ms = New-Object System.IO.MemoryStream
        $net.CopyTo($ms)
        if ($ms.Length -eq 0) { return $null }
        [Convert]::ToBase64String($ms.ToArray())
    } finally {
        $net.Dispose() # also closes the underlying Windows stream
    }
}

function Get-NowPlaying($manager) {
    $session = Get-MediaSession $manager
    if (-not $session) { return @{ payload = @{ title = ''; playing = $false }; props = $null } }
    $props = Wait-WinRt ($session.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
    $info = $session.GetPlaybackInfo()
    $tl = $session.GetTimelineProperties()
    $playing = "$($info.PlaybackStatus)" -eq 'Playing'
    $duration = ($tl.EndTime - $tl.StartTime).TotalMilliseconds
    $position = $tl.Position.TotalMilliseconds
    if ($playing) {
        # Windows reports the position as of LastUpdatedTime; move it on to now.
        $elapsed = ([DateTimeOffset]::Now - $tl.LastUpdatedTime).TotalMilliseconds
        if ($elapsed -gt 0 -and $elapsed -lt 6 * 3600 * 1000) { $position += $elapsed }
    }
    if ($duration -gt 0) { $position = [Math]::Min($position, $duration) }
    $artist = $props.Artist
    if (-not $artist) { $artist = $props.AlbumArtist }
    @{
        props   = $props
        payload = @{
            title      = "$($props.Title)"
            artist     = "$artist"
            album      = "$($props.AlbumTitle)"
            durationMs = [int64][Math]::Max(0, $duration)
            positionMs = [int64][Math]::Max(0, $position)
            playing    = $playing
            app        = "$($session.SourceAppUserModelId)"
        }
    }
}

# --- Main loop ------------------------------------------------------------------------------------
$manager = Wait-WinRt ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])

Write-Host 'DeskCam now playing   (Ctrl+C to stop)'

$lastStatus = ''
$failures = 0
$wrongKeyAt = $null
$lastSent = [datetime]::MinValue
$needArt = $false
$artTries = @{}
$lastError = ''

while ($true) {
    if (-not $base) {
        $base = Find-Phone
        if (-not $base) {
            $msg = if ($wrongKeyAt) { "DeskCam at $wrongKeyAt has a different key. Check the key in DeskCam: Settings -> Music." }
                   else { "Looking for DeskCam on the Wi-Fi... (is it open, with Settings -> Music set to 'Windows PC'?)" }
            if ($msg -ne $lastError) { Write-Warning $msg; $lastError = $msg }
            $wrongKeyAt = $null
            Start-Sleep -Seconds 3
            continue
        }
        Write-Host "$(Get-Date -Format HH:mm:ss)  Found the phone at $base" -ForegroundColor Green
        $lastStatus = ''
        $lastError = ''
    }
    try {
        $now = Get-NowPlaying $manager
        $p = $now.payload
        $trackKey = "$($p.title)|$($p.artist)|$($p.album)"
        $status = "$trackKey|$($p.playing)"
        $changed = $status -ne $lastStatus
        # Send on any change, when the phone asks for art, and every 3 s so the phone keeps in step (seeks).
        if ($changed -or $needArt -or ((Get-Date) - $lastSent).TotalSeconds -ge 3) {
            if ($needArt -and $now.props -and $artTries[$trackKey] -lt 3) {
                $artTries[$trackKey] = 1 + $artTries[$trackKey]
                try {
                    $art = Get-ArtBase64 $now.props
                    if ($art) { $p.art = $art; Write-Verbose "Sending album art ($($art.Length) base64 chars)" }
                } catch {
                    Write-Verbose "Couldn't read album art: $($_.Exception.Message)"
                }
            }
            $json = $p | ConvertTo-Json -Compress
            $resp = Invoke-RestMethod -Uri "$base/nowplaying" -Method Post -TimeoutSec 4 `
                -Body ([Text.Encoding]::UTF8.GetBytes($json)) -ContentType 'application/json; charset=utf-8' `
                -Headers @{ 'X-DeskCam-Key' = $Key }
            $needArt = [bool]$resp.needArt
            $lastSent = Get-Date
            if ($changed) {
                $what = if ($p.title) { "$(if ($p.playing) { 'Playing' } else { 'Paused' }): $($p.title) - $($p.artist)" } else { 'Nothing playing' }
                Write-Host "$(Get-Date -Format HH:mm:ss)  $what"
            }
            $lastStatus = $status
            $lastError = ''
            $failures = 0
        }
    } catch {
        $code = $null
        if ($_.Exception.Response) { $code = [int]$_.Exception.Response.StatusCode }
        $failures++
        $msg = if ($code -eq 403) { 'The phone rejected the key. Check the key in DeskCam: Settings -> Music.' }
               else { "Can't reach the phone at $base ($($_.Exception.Message))." }
        if ($msg -ne $lastError) { Write-Warning $msg; $lastError = $msg }
        $lastStatus = '' # resend everything once the phone is back
        # After two misses, look for the phone again: its IP address may have changed.
        if ($failures -ge 2) { $base = $null; $failures = 0 }
        Start-Sleep -Seconds 2
    }
    Start-Sleep -Milliseconds ([int]($IntervalSec * 1000))
}
