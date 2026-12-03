# Lance N philosophes, chacun dans sa propre fenetre (id 0 -> port 8080, id 1 -> 8081, ...).
# Prerequis : Eureka demarre sur localhost:8761 et le jar construit (.\mvnw clean install)
# Usage : .\start-philosophers.ps1                      (5 philosophes, partie 1)
#         .\start-philosophers.ps1 -Count 3
#         .\start-philosophers.ps1 -Profile token       (naive, pair, token, zookeeper ; cumulable : token,json)
param(
    [int]$Count = 5,
    [string]$Profile = ""
)

$jar = Join-Path $PSScriptRoot "philosopher-service\target\philosopher-service-0.0.1-SNAPSHOT.jar"
if (-not (Test-Path $jar)) {
    Write-Error "Jar introuvable : $jar. Lance d'abord : .\mvnw clean install"
    exit 1
}

for ($id = 0; $id -lt $Count; $id++) {
    $arguments = @("-jar", "`"$jar`"", "--philosopher.id=$id", "--philosopher.count=$Count")
    if ($Profile -ne "") {
        $arguments += "--spring.profiles.active=$Profile"
    }
    Start-Process java -ArgumentList $arguments
}
