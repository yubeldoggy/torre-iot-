param([string]$Puerto='COM5',[switch]$Prueba)
$ErrorActionPreference='Stop'
[Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12
$config = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'proyecto.json') -Raw | ConvertFrom-Json
function Convertir-Lectura($linea) {
    try { $dato = ConvertFrom-Json -InputObject $linea -ErrorAction Stop } catch { return }
    if ($dato.estado -cnotin @('NORMAL','ALERTA','PRECAUCION','DETENIDO','FALLO_POSICION','RECUPERANDO','SIN_MEDICION','INICIANDO')) { return }
    if ($dato.activo -isnot [bool] -or $dato.sonido -isnot [bool]) { return }
    foreach ($numero in @($dato.distancia,$dato.angulo)) {
        if ($numero -isnot [int] -and $numero -isnot [long]) { return }
    }
    if ($dato.angulo -lt 0 -or $dato.angulo -gt 180) { return }
    if ($dato.distancia -ne -1 -and ($dato.distancia -lt 2 -or $dato.distancia -gt 400)) { return }
    # Hora en que el computador recibe el JSON. El Uno no transmite la hora absoluta.
    return @{
        source='hardware'; publisher='pc_usb'; sensorId='HCSR04_01'
        distanceCm=$dato.distancia; angle=$dato.angulo; thresholdCm=20
        armed=$dato.activo; sounding=($dato.sonido -and $dato.estado -ceq 'ALERTA')
        state=$dato.estado; measuredAt=[DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
        receivedAt=@{'.sv'='timestamp'}
    }
}
function Iniciar-Sesion {
    $body=@{email=$correo;password=$clave.GetNetworkCredential().Password;returnSecureToken=$true} | ConvertTo-Json -Compress
    try {
        $sesion=Invoke-RestMethod -Uri ("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key="+$config.apiKey) -Method Post -ContentType 'application/json' -Body ([Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 12
    } catch { throw 'No se pudo iniciar sesion. Comprueba Internet y la cuenta del puente en Firebase Authentication.' }
    if (!$sesion.idToken -or $sesion.localId -eq $dueno) { throw 'Usa una cuenta de Firebase distinta de la del celular para el puente.' }
    $script:token=$sesion.idToken
    $script:renovar=(Get-Date).AddMinutes(50)
    Write-Host "UID del puente para publisherUid: $($sesion.localId)"
}
if (!$Prueba) {
    $dueno=(Read-Host 'UID de Firebase del usuario del celular').Trim()
    if ($dueno -cnotmatch '^[A-Za-z0-9_-]{1,128}$') { throw 'UID no valido' }
    $correo=(Read-Host 'Correo de la cuenta exclusiva del puente USB').Trim()
    $clave=[PSCredential]::new($correo,(Read-Host 'Clave del puente' -AsSecureString))
    Iniciar-Sesion
    $ruta=$config.url.TrimEnd('/')+"/users/$dueno/devices/torre01/live.json"
}
$serie=[System.IO.Ports.SerialPort]::new($Puerto,9600)
$serie.DtrEnable=$true
$serie.ReadTimeout=1500
$limite=(Get-Date).AddSeconds(18)
$cantidad=0
try {
    $serie.Open()
    Write-Host "Leyendo $Puerto a 9600. Ctrl+C para detener."
    while ($true) {
        if ($Prueba -and (Get-Date) -gt $limite) { throw 'No llegaron tres lecturas validas del Arduino.' }
        try { $linea=$serie.ReadLine() } catch [TimeoutException] { continue }
        $datoUSB=Convertir-Lectura $linea
        if (!$datoUSB) { continue }
        $medida=if ($datoUSB.distanceCm -eq -1) { 'Sin medicion' } else { "$($datoUSB.distanceCm) cm" }
        Write-Host "$medida | $($datoUSB.angle) grados | $($datoUSB.state)" -NoNewline
        if ($datoUSB.state -eq 'FALLO_POSICION') {
            $detalle=($linea | ConvertFrom-Json).motivo
            Write-Host " | $detalle" -NoNewline
        }
        if ($Prueba) {
            Write-Host ' | prueba local'
            $cantidad++
            if ($cantidad -ge 3) { break }
            continue
        }
        if ((Get-Date) -ge $renovar) { Iniciar-Sesion; $serie.DiscardInBuffer(); continue }
        try {
            $json=$datoUSB | ConvertTo-Json -Compress
            $null=Invoke-RestMethod -Uri ($ruta+'?print=silent&auth='+$token) -Method Put -Body $json -ContentType 'application/json' -TimeoutSec 8
            Write-Host ' | publicado en Firebase' -ForegroundColor Green
        } catch {
            $status=[int]$_.Exception.Response.StatusCode
            if ($status -in 401,403) { throw 'Firebase rechazo la escritura. Revisa las reglas, el UID del celular, publisherUid y la hora del PC.' }
            Write-Host " | sin confirmacion HTTP $status. Reintentando con datos nuevos."
            Start-Sleep -Seconds 2
        }
        # Evita marcar como nuevas las tramas acumuladas durante una demora de red.
        if ($serie.BytesToRead -gt 0) { $serie.DiscardInBuffer() }
    }
} finally { $serie.Dispose() }
