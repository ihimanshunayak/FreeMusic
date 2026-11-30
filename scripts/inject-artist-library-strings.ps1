$ErrorActionPreference = 'Stop'

$resourceRoot = Join-Path $PSScriptRoot '..\app\src\main\res'
$english = @(
    '    <string name="artist_library_section">In your library</string>',
    '    <string name="artist_library_checking">Checking your playlists&#8230;</string>',
    '    <string name="artist_library_liked">Liked</string>'
)
$hindi = @(
    '    <string name="artist_library_section">&#2310;&#2346;&#2325;&#2368;&#32;&#2354;&#2366;&#2311;&#2348;&#2381;&#2352;&#2375;&#2352;&#2368;&#32;&#2350;&#2375;&#2306;</string>',
    '    <string name="artist_library_checking">&#2310;&#2346;&#2325;&#2368;&#32;&#2346;&#2381;&#2354;&#2375;&#2354;&#2367;&#2360;&#2381;&#2335;&#32;&#2332;&#2366;&#2305;&#2330;&#2368;&#32;&#2332;&#2366;&#32;&#2352;&#2361;&#2368;&#32;&#2361;&#2376;&#2306;&#8230;</string>',
    '    <string name="artist_library_liked">&#2346;&#2360;&#2306;&#2342;&#32;&#2325;&#2367;&#2351;&#2366;</string>'
)
$locales = @('de', 'es', 'fr', 'he', 'hi', 'id', 'it', 'ja', 'pl', 'pt', 'ru', 'th', 'tr', 'vi', 'zh')
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

foreach ($locale in @('') + $locales) {
    $folder = if ($locale) { "values-$locale" } else { 'values' }
    $path = Join-Path $resourceRoot "$folder\strings.xml"
    if (-not (Test-Path -LiteralPath $path)) { throw "Missing strings file: $path" }
    $text = [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8)
    if ($text.Contains('name="artist_library_section"')) { continue }

    $entries = if ($locale -eq 'hi') { $hindi } else { $english }
    $insert = ($entries -join "`r`n") + "`r`n"
    $text = $text.Replace('</resources>', "$insert</resources>")
    [System.IO.File]::WriteAllText($path, $text, $utf8NoBom)
}

