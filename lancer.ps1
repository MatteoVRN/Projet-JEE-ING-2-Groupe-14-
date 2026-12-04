# Lance tout le projet en une commande : construction, infrastructure,
# services et philosophes, puis affiche le diner en direct.
# Windows : double-cliquer sur lancer.bat
#           (ou : powershell -ExecutionPolicy Bypass -File lancer.ps1 -Part 5)
# Options : -Part 1..6   partie a lancer (sinon un menu s'affiche)
#           -Count 5     nombre de philosophes
#           -Rebuild     force la reconstruction des jars
# Arret   : touche Entree (ou fermer la fenetre).
param(
    [string]$Part = "",
    [int]$Count = 5,
    [switch]$Rebuild
)
$ErrorActionPreference = "Continue"
$root = $PSScriptRoot
$projet = Join-Path $root "projet"
$logs = Join-Path $projet "logs"
$procs = New-Object System.Collections.ArrayList
$useDocker = $false

$jars = [ordered]@{
    eureka      = "eureka-server\target\eureka-server-0.0.1-SNAPSHOT.jar"
    supervisor  = "supervisor-service\target\supervisor-service-0.0.1-SNAPSHOT.jar"
    monitor     = "monitor-service\target\monitor-service-0.0.1-SNAPSHOT.jar"
    philosopher = "philosopher-service\target\philosopher-service-0.0.1-SNAPSHOT.jar"
}
function Get-Jar([string]$name) { return Join-Path $projet $jars[$name] }

function Write-Step([string]$msg) { Write-Host ""; Write-Host "==> $msg" -ForegroundColor Cyan }

function Test-Port([int]$port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try { $client.Connect("127.0.0.1", $port); return $true }
    catch { return $false }
    finally { $client.Dispose() }
}

function Wait-Port([int]$port, [string]$name, [int]$timeoutSec = 120) {
    Write-Host "    attente de $name (port $port)..." -NoNewline
    $deadline = (Get-Date).AddSeconds($timeoutSec)
    while ((Get-Date) -lt $deadline) {
        if (Test-Port $port) { Write-Host " pret" -ForegroundColor Green; return }
        Start-Sleep -Seconds 1
    }
    Write-Host " pas de reponse apres $timeoutSec s" -ForegroundColor Red
    throw "$name ne demarre pas : voir projet\logs\"
}

function Start-JavaService([string]$name, [string]$jar, [string[]]$javaArgs) {
    $out = Join-Path $logs "$name.log"
    $err = Join-Path $logs "$name.err.log"
    $allArgs = @("-jar", "`"$jar`"") + $javaArgs
    $p = Start-Process java -ArgumentList $allArgs -NoNewWindow -PassThru `
        -RedirectStandardOutput $out -RedirectStandardError $err
    [void]$procs.Add($p)
    Write-Host "    $name lance (logs : projet\logs\$name.log)"
}

function Stop-All {
    Write-Step "Arret"
    foreach ($p in $procs) {
        if (-not $p.HasExited) { Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue }
    }
    Write-Host "    services Java arretes"
    if ($useDocker) {
        Push-Location $root
        docker compose down
        Pop-Location
    }
}

# Affiche en direct les evenements des philosophes (lus dans leurs logs)
# jusqu'a l'appui sur Entree.
function Show-Live {
    $files = @(0..($Count - 1) | ForEach-Object { Join-Path $logs "philosopher-$_.log" })
    $pos = @{}
    foreach ($f in $files) { $pos[$f] = 0L }
    $pattern = '\[P\d+\].*'
    # Sans console interactive (entree redirigee), on affiche jusqu'a Ctrl+C.
    $interactive = $true
    try { [void][Console]::KeyAvailable } catch { $interactive = $false }
    while ($true) {
        if ($interactive -and [Console]::KeyAvailable) {
            $key = [Console]::ReadKey($true)
            if ($key.Key -eq "Enter") { return }
        }
        foreach ($f in $files) {
            if (-not (Test-Path $f)) { continue }
            try {
                $fs = [System.IO.File]::Open($f, "Open", "Read", "ReadWrite")
                if ($fs.Length -gt $pos[$f]) {
                    [void]$fs.Seek($pos[$f], "Begin")
                    $reader = New-Object System.IO.StreamReader($fs)
                    $text = $reader.ReadToEnd()
                    $pos[$f] = $fs.Length
                    foreach ($line in ($text -split "`r?`n")) {
                        if ($line -match $pattern) {
                            $msg = $Matches[0]
                            $color = "Gray"
                            if ($msg -match " EATING") { $color = "Green" }
                            elseif ($msg -match " HUNGRY") { $color = "Yellow" }
                            elseif ($line -match " WARN | ERROR ") { $color = "Red" }
                            Write-Host "    $msg" -ForegroundColor $color
                        }
                    }
                }
                $fs.Dispose()
            } catch { }
        }
        Start-Sleep -Milliseconds 300
    }
}

# ---------------------------------------------------------------- choix
$parts = @{
    "1" = @{ name = "Partie 1 - philosophes gates (aucune protection)"; profile = "";          registry = "" }
    "2" = @{ name = "Partie 2 - superviseur naif (interblocage)";       profile = "naive";     registry = "naive" }
    "3" = @{ name = "Partie 3.1 - demande atomique sans verrou";        profile = "pair";      registry = "naive" }
    "4" = @{ name = "Partie 3.2 - section critique verrouillee";        profile = "pair";      registry = "locked" }
    "5" = @{ name = "Partie 3.3 - protocole distribue par jetons";      profile = "token";     registry = "" }
    "6" = @{ name = "Partie 3.4 - ZooKeeper";                            profile = "zookeeper"; registry = "" }
}
if ($Part -eq "") {
    Write-Host ""
    Write-Host "  Diner des philosophes - que lancer ?" -ForegroundColor Cyan
    foreach ($k in ($parts.Keys | Sort-Object)) { Write-Host "   $k. $($parts[$k].name)" }
    Write-Host ""
    $Part = Read-Host "  Choix [1-6]"
}
if (-not $parts.ContainsKey($Part)) { Write-Host "Choix invalide : $Part" -ForegroundColor Red; exit 1 }
$cfg = $parts[$Part]
Write-Host "  -> $($cfg.name), $Count philosophes" -ForegroundColor Cyan

try {
    # ------------------------------------------------------------ prerequis
    Write-Step "Verifications"
    if (-not (Get-Command java -ErrorAction SilentlyContinue)) {
        throw "Java introuvable : installer Java 21 ou plus et l'ajouter au PATH"
    }
    Write-Host "    Java present"
    if (Get-Command docker -ErrorAction SilentlyContinue) {
        docker info 2>&1 | Out-Null
        if ($LASTEXITCODE -eq 0) { $useDocker = $true }
        else { Write-Host "    Docker installe mais pas demarre (lancer Docker Desktop pour avoir Kafka et le moniteur)" -ForegroundColor Yellow }
    }
    if ($useDocker) { Write-Host "    Docker present : Kafka, moniteur, Grafana actives" }
    else { Write-Host "    Sans Docker : pas de Kafka ni de moniteur, evenements affiches ici" -ForegroundColor Yellow }
    if ($cfg.profile -eq "zookeeper" -and -not $useDocker) {
        throw "La partie ZooKeeper a besoin de Docker (le serveur ZooKeeper tourne dans docker compose)"
    }
    $busy = @(8060, 8070) + @(0..($Count - 1) | ForEach-Object { 8080 + $_ }) | Where-Object { Test-Port $_ }
    if ($busy) { throw "Ports deja utilises : $($busy -join ', '). Un ancien lancement tourne encore ? Le fermer d'abord." }

    # ------------------------------------------------------------ construction
    $jarFiles = @($jars.Keys | ForEach-Object { Get-Jar $_ })
    $needBuild = $Rebuild -or (@($jarFiles | Where-Object { -not (Test-Path $_) }).Count -gt 0)
    if (-not $needBuild) {
        $oldestJar = $jarFiles | ForEach-Object { (Get-Item $_).LastWriteTime } | Sort-Object | Select-Object -First 1
        $newestSrc = Get-ChildItem -Path $projet -Recurse -File -Include *.java, *.properties, pom.xml, *.html -ErrorAction SilentlyContinue |
            Where-Object { $_.FullName -notmatch '\\(target|logs)\\' } |
            Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if ($newestSrc -and $newestSrc.LastWriteTime -gt $oldestJar) { $needBuild = $true }
    }
    if ($needBuild) {
        Write-Step "Construction des jars (sans les tests, ~1 min ; tests : cd projet ; .\mvnw verify)"
        Push-Location $projet
        & .\mvnw.cmd -q clean install -DskipTests
        $code = $LASTEXITCODE
        Pop-Location
        if ($code -ne 0) { throw "La construction a echoue (voir les messages ci-dessus)" }
        Write-Host "    jars construits" -ForegroundColor Green
    } else {
        Write-Step "Jars deja a jour (forcer : -Rebuild)"
    }

    New-Item -ItemType Directory -Force $logs | Out-Null
    Get-ChildItem $logs -Filter *.log -ErrorAction SilentlyContinue | Remove-Item -Force -ErrorAction SilentlyContinue

    # ------------------------------------------------------------ infrastructure
    if ($useDocker) {
        Write-Step "Infrastructure Docker (Kafka, Kafka UI, Eureka, ZooKeeper, Prometheus, Grafana)"
        Push-Location $root
        docker compose up -d
        $code = $LASTEXITCODE
        Pop-Location
        if ($code -ne 0) { throw "docker compose up a echoue" }
        Wait-Port 9094 "Kafka"
        Wait-Port 8761 "Eureka"
        if ($cfg.profile -eq "zookeeper") { Wait-Port 2181 "ZooKeeper" }
    } else {
        Write-Step "Eureka"
        if (Test-Port 8761) { Write-Host "    deja demarre" }
        else {
            Start-JavaService "eureka" (Get-Jar "eureka") @()
            Wait-Port 8761 "Eureka"
        }
    }

    # ------------------------------------------------------------ services
    if ($cfg.registry -ne "") {
        Write-Step "Superviseur (registre $($cfg.registry))"
        Start-JavaService "supervisor" (Get-Jar "supervisor") @("--supervisor.registry=$($cfg.registry)")
        Wait-Port 8060 "superviseur"
    }
    if ($useDocker) {
        Write-Step "Moniteur"
        Start-JavaService "monitor" (Get-Jar "monitor") @("--monitor.philosopher-count=$Count")
        Wait-Port 8070 "moniteur"
        Start-Sleep -Seconds 3
        try { Invoke-RestMethod -Method Post -Uri "http://localhost:8070/reset" | Out-Null; Write-Host "    moniteur remis a zero" }
        catch { Write-Host "    remise a zero impossible : $($_.Exception.Message)" -ForegroundColor Yellow }
    }

    # ------------------------------------------------------------ philosophes
    Write-Step "Philosophes"
    for ($id = 0; $id -lt $Count; $id++) {
        $a = @("--philosopher.id=$id", "--philosopher.count=$Count")
        if ($cfg.profile -ne "") { $a += "--spring.profiles.active=$($cfg.profile)" }
        if (-not $useDocker) { $a += "--philosopher.events=log" }
        Start-JavaService "philosopher-$id" (Get-Jar "philosopher") $a
    }

    # ------------------------------------------------------------ resume
    Write-Step "C'est parti"
    Write-Host "    Eureka      http://localhost:8761"
    if ($useDocker) {
        Write-Host "    Moniteur    http://localhost:8070   (violations, jetons, equite)"
        Write-Host "    Kafka UI    http://localhost:8090"
        Write-Host "    Grafana     http://localhost:3000   (admin / admin)"
        Start-Process "http://localhost:8070"
    } else {
        Start-Process "http://localhost:8761"
    }
    if ($Part -eq "2") { Write-Host "    Attendu : tot ou tard plus personne ne mange (interblocage), les lignes s'arretent." -ForegroundColor Yellow }
    if ($Part -eq "1") { Write-Host "    Attendu : des voisins mangent en meme temps (violations visibles sur le moniteur)." -ForegroundColor Yellow }
    Write-Host ""
    Write-Host "    Evenements en direct (vert = mange, jaune = a faim). ENTREE pour tout arreter." -ForegroundColor Cyan
    Write-Host ""
    Show-Live
}
catch {
    Write-Host ""
    Write-Host "ERREUR : $($_.Exception.Message)" -ForegroundColor Red
}
finally {
    Stop-All
}
