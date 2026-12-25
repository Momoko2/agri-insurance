$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$node = Join-Path $projectRoot '.tools\node-v22.15.0-win-x64\node.exe'
$vite = Join-Path $projectRoot 'frontend\node_modules\vite\bin\vite.js'
Set-Location (Join-Path $projectRoot 'frontend')
& $node $vite --host 127.0.0.1 --port 5173 --strictPort
