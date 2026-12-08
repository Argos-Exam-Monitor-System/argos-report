param(
    [string]$FixtureRoot = (Join-Path $PSScriptRoot '../target/fixtures/mass50'),
    [string]$Alias,
    [switch]$ValidateOnly
)

$ErrorActionPreference = 'Stop'
$fixturePath = (Resolve-Path -LiteralPath $FixtureRoot).Path
$manifest = Get-Content -LiteralPath (Join-Path $fixturePath 'manifest.json') -Raw -Encoding UTF8 | ConvertFrom-Json
if ($manifest.fixture_version -ne 'argos-t48-mass50-v1' -or
    $manifest.counts.participants -ne 50 -or $manifest.evidence.Count -ne 80) {
    throw 'Manifesto da massa T48 de 50 participantes incompatível.'
}
if (-not $ValidateOnly -and $Alias -notmatch '^[A-Za-z0-9][A-Za-z0-9_-]*$') {
    throw 'Informe um alias mc já configurado para o MinIO de teste.'
}

# Valida todos os objetos antes da primeira escrita. Não provisiona nem remove objetos.
$uploads = foreach ($entry in $manifest.evidence) {
    $expectedKey = "sessoes/$($manifest.session_id)/$($entry.participation_id)/$($entry.evidence_id).jpg"
    foreach ($id in @($manifest.session_id, $entry.participation_id, $entry.evidence_id)) {
        $parsedId = [Guid]::Empty
        if (-not [Guid]::TryParse($id, [ref]$parsedId)) { throw 'UUID inválido no manifesto.' }
    }
    if ($entry.storage_key -cne $expectedKey -or $entry.file -cne "evidence/$expectedKey") {
        throw 'Chave ou caminho de evidência incompatível com o manifesto.'
    }
    $jpegPath = (Resolve-Path -LiteralPath (Join-Path $fixturePath $entry.file)).Path
    if (-not $jpegPath.StartsWith($fixturePath + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'JPEG fora do diretório da massa.'
    }
    if ((Get-FileHash -LiteralPath $jpegPath -Algorithm SHA256).Hash -ine $entry.sha256) {
        throw "SHA-256 divergente: $expectedKey"
    }
    [PSCustomObject]@{ File = $jpegPath; Key = $expectedKey }
}
if ($ValidateOnly) {
    Write-Output "Massa válida: $($uploads.Count) JPEGs; sessão $($manifest.session_id)."
    return
}

$mc = (Get-Command mc -ErrorAction Stop).Source
foreach ($upload in $uploads) {
    & $mc cp --attr 'Content-Type=image/jpeg' $upload.File "$Alias/argos-evidence/$($upload.Key)"
    if ($LASTEXITCODE -ne 0) { throw "Falha no upload: $($upload.Key)" }
}
Write-Output "Carregados $($uploads.Count) JPEGs em argos-evidence. Nenhum dado foi importado na API."
