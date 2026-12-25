param([int]$Port = 8081)

# Only use on the test server with the mock gateway enabled and fictional data.
$ErrorActionPreference = 'Stop'
$base = "http://127.0.0.1:$Port"
$session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$step = 'initialization'
$orderId = $null

function Invoke-TestApi([string]$method, [string]$path, $body = $null) {
    $params = @{ Method = $method; Uri = "$base$path"; WebSession = $session; UseBasicParsing = $true; TimeoutSec = 15 }
    if ($null -ne $body) {
        $json = $body | ConvertTo-Json -Depth 20 -Compress
        $params.ContentType = 'application/json; charset=utf-8'
        $params.Body = [System.Text.Encoding]::UTF8.GetBytes($json)
    }
    $response = Invoke-WebRequest @params
    $response.RawContentStream.Position = 0
    $reader = New-Object System.IO.StreamReader($response.RawContentStream, [System.Text.Encoding]::UTF8)
    try { $responseText = $reader.ReadToEnd() } finally { $reader.Dispose() }
    $responseText | ConvertFrom-Json
}

try {
    $requestId = [guid]::NewGuid().ToString()
    $contract = 'TEST-' + $requestId
    $step = 'create order'
    $created = Invoke-TestApi 'Post' '/api/v1/orders' @{
        productId='1'; typeId='1'; planId='1'; requestId=$requestId; mode='authorized'
        contractNo=$contract; customerType='PERSON'; name='TEST USER'
        certificateNo='TEST-ID'; mobile='13800000000'
    }
    $orderId = [string]$created.orderId
    if ($orderId -notmatch '^[0-9a-f-]{36}$') { throw 'Invalid order UUID' }
    Write-Host "PASS: $step, order=$orderId"

    $query = '?contractNo=' + [uri]::EscapeDataString($contract)
    $step = 'read application'
    $application = Invoke-TestApi 'Get' "/api/v1/orders/$orderId/application$query"
    $subject = $application.subject
    $subject | Add-Member -NotePropertyName coverageStart -NotePropertyValue '2026-08-01' -Force
    $subject | Add-Member -NotePropertyName coverageYears -NotePropertyValue 3 -Force
    $subject | Add-Member -NotePropertyName coverageEnd -NotePropertyValue '2029-07-31' -Force
    $payload = @{
        contractNo=$contract; planId='1'; coverageIds=@('1'); customer=$application.customer
        invoice=$application.invoice; subject=$subject; contact=@{mobile='13800000000'}; code='123456'
    }
    Write-Host "PASS: $step"

    $step = 'send mock code'
    $null = Invoke-TestApi 'Post' "/api/v1/orders/$orderId/verification-codes$query" @{mobile='13800000000'}
    Write-Host "PASS: $step"
    $step = 'mock underwriting'
    $underwriting = Invoke-TestApi 'Post' "/api/v1/orders/$orderId/underwriting$query" $payload
    if ($underwriting.mock -ne $true) { throw 'Response was not explicitly marked mock' }
    Write-Host "PASS: $step"
    $step = 'mock issuance'
    $issued = Invoke-TestApi 'Post' "/api/v1/orders/$orderId/mock-issuance$query"
    if ($issued.status -ne 'COMPLETED' -or -not $issued.policy.policyNo) { throw 'Policy is not completed' }
    Write-Host "PASS: $step"
    $step = 'policy detail and document'
    $detail = Invoke-TestApi 'Get' "/api/v1/orders/$orderId/completion$query"
    if ($detail.status -ne 'COMPLETED' -or $detail.policy.policyNo -ne $issued.policy.policyNo) { throw 'Policy detail mismatch' }
    $document = Invoke-WebRequest -Uri "$base/api/v1/orders/$orderId/documents/policy$query" -UseBasicParsing -WebSession $session -TimeoutSec 15
    if ($document.StatusCode -ne 200) { throw 'Policy document request failed' }
    $page = Invoke-WebRequest -Uri "$base/m/policy/detail?orderId=$orderId&contractNo=$contract" -UseBasicParsing -WebSession $session -TimeoutSec 15
    if ($page.StatusCode -ne 200) { throw 'Policy page request failed' }
    Write-Host "PASS: $step (API and HTML response)"
    Write-Host "Policy number: $($detail.policy.policyNo)"
    Write-Host "Open on the server: $base/m/policy/detail?orderId=$orderId&contractNo=$contract"
    Write-Host 'Check the rendered page in the server browser. This script does not verify browser rendering.'
} catch {
    Write-Host "FAILED at: $step"
    if ($orderId) { Write-Host "Created order: $orderId (inspect before retrying)" }
    throw
}
