$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$env:JAVA_HOME = Join-Path $projectRoot '.tools\jdk-21.0.13.1+2'
$mavenBin = Join-Path $projectRoot '.tools\apache-maven-3.9.11\bin'
$env:Path = (Join-Path $env:JAVA_HOME 'bin') + ';' + $mavenBin + ';' + $env:Path
$env:DEMO_ENABLED = 'true'
$env:MOCK_UPSTREAM_ENABLED = 'true'
$env:H2_CONSOLE_ENABLED = 'true'
$env:DB_URL = 'jdbc:h2:file:./data/local-test;MODE=MySQL'
$env:DB_USER = 'sa'
$env:DB_PASSWORD = ''
$localRepository = Join-Path $projectRoot '.tools\m2'
Set-Location (Join-Path $projectRoot 'backend')
& (Join-Path $mavenBin 'mvn.cmd') "-Dmaven.repo.local=$localRepository" spring-boot:run
