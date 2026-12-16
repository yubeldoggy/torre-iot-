param([string]$Puerto='COM7')
$ErrorActionPreference='Stop'
[Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12
$cfg=Get-Content -Raw -LiteralPath (Join-Path $PSScriptRoot '../usb/proyecto.json') | ConvertFrom-Json
function Leer-Clave([string]$titulo) {
    $secret=Read-Host $titulo -AsSecureString
    return [System.Net.NetworkCredential]::new('local',$secret).Password
}
function Validar-Cuenta($email,$password) {
    $json=@{email=$email; password=$password;returnSecureToken=$true} | ConvertTo-Json -Compress
    try {
        $result=Invoke-RestMethod -Uri ('https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key='+$cfg.apiKey) -Method Post -ContentType 'application/json' -Body ([Text.Encoding]::UTF8.GetBytes($json)) -TimeoutSec 15
        if (!$result.localId) { throw 'UID' }
        return $result.localId
    } catch { throw 'No se pudo verificar la cuenta. Revisa Internet, el correo y la clave de Firebase.' }
}
Write-Host 'Torre IoT | Configuracion local del ESP32'
Write-Host 'Torre01. Las claves se guardan en la memoria de la placa.'
$uid=(Read-Host 'UID del propietario de torre01').Trim()
$email=(Read-Host 'Correo de la cuenta del ESP32').Trim()
Write-Host "Cuenta Firebase del ESP32: $email"
$password=Leer-Clave 'Clave de la cuenta del ESP32'
$publisher=Validar-Cuenta $email $password
if ($publisher -cne (Read-Host 'UID esperado de la cuenta emisora').Trim()) { throw 'La cuenta no corresponde al emisor autorizado.' }
Write-Host 'Cuenta de la torre verificada.' -ForegroundColor Green
$ssid=Read-Host 'Nombre exacto de la red Wi-Fi 2.4 GHz'
$wifi=Leer-Clave 'Clave Wi-Fi'
$json=@{uid=$uid; email=$email; password=$password; ssid=$ssid; wifi=$wifi} | ConvertTo-Json -Compress
$serial=[System.IO.Ports.SerialPort]::new($Puerto,115200)
$serial.Encoding=[System.Text.UTF8Encoding]::new($false)
$serial.ReadTimeout=1500
try {
    $serial.Open()
    Start-Sleep -Seconds 3
    $serial.DiscardInBuffer()
    $serial.WriteLine('STATUS')
    $status=$serial.ReadLine()
    if ($status -notmatch 'CONFIG_(EMPTY|LOADED)') { $status=$serial.ReadLine() }
    if ($status -notmatch 'CONFIG_(EMPTY|LOADED)') { throw 'No se reconoce el firmware de la torre en este puerto.' }
    $serial.WriteLine("SET $json")
    if ($serial.ReadLine() -notmatch 'CONFIG_OK') { throw 'La placa no confirmo los datos.' }
    Write-Host 'Configuracion recibida. Esperando mensajes del ESP32. Ctrl+C para salir.'
    while ($true) {
        try { Write-Host $serial.ReadLine() } catch [TimeoutException] { continue }
    }
} finally { $serial.Dispose() }
