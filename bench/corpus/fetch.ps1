# Downloads a public benchmark corpus from Maven Central into bench/corpus/data (git-ignored).
# Usage: powershell -File bench/corpus/fetch.ps1    then: ./gradlew :bench:speedGate -Pcorpus=bench/corpus/data
$ErrorActionPreference = "Stop"
$dest = Join-Path $PSScriptRoot "data"
New-Item -ItemType Directory -Force $dest | Out-Null
$artifacts = @(
  "com/google/guava/guava/33.3.1-jre/guava-33.3.1-jre.jar",
  "org/springframework/spring-core/6.1.14/spring-core-6.1.14.jar",
  "org/springframework/spring-context/6.1.14/spring-context-6.1.14.jar",
  "org/springframework/spring-beans/6.1.14/spring-beans-6.1.14.jar",
  "com/fasterxml/jackson/core/jackson-databind/2.18.1/jackson-databind-2.18.1.jar",
  "org/hibernate/orm/hibernate-core/6.6.2.Final/hibernate-core-6.6.2.Final.jar",
  "org/apache/commons/commons-lang3/3.17.0/commons-lang3-3.17.0.jar",
  "org/apache/tomcat/embed/tomcat-embed-core/10.1.31/tomcat-embed-core-10.1.31.jar"
)
foreach ($a in $artifacts) {
  $file = Join-Path $dest ([IO.Path]::GetFileName($a))
  if (-not (Test-Path $file)) {
    Write-Host "Downloading $a"
    Invoke-WebRequest -Uri "https://repo.maven.apache.org/maven2/$a" -OutFile $file -UseBasicParsing
  }
}
Get-ChildItem $dest | Select-Object Name, Length
