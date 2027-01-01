$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../..").Path
$jdk = Join-Path $env:JAVA_HOME 'bin'
Push-Location $root
try {
    & .\gradlew.bat classes writeGameTestServerLegacyClasspath --console=plain @args
    if ($LASTEXITCODE) { throw 'Gradle failed' }
    $deps = Get-Content build/moddev/gameTestServerLegacyClasspath.txt | Where-Object {
        (Split-Path $_ -Leaf) -match '^(asm-|sponge-mixin-|loader-|securejarhandler-|modlauncher-|earlydisplay-|mergetool-|bus-)'
    }
    $cp = $deps -join [IO.Path]::PathSeparator
    $out = Join-Path $root ('build/cbc-at-fix/' + [Guid]::NewGuid().ToString('N'))
    & "$jdk/java.exe" -cp $cp "$PSScriptRoot/PackCbcFix.java" build/classes/java/main $out
    if ($LASTEXITCODE) { throw 'Class relocation failed' }
    $sources = (Get-ChildItem "$PSScriptRoot/src" -Filter '*.java').FullName
    & "$jdk/javac.exe" -proc:none --release 21 -cp "$out;$cp" -d $out @sources
    if ($LASTEXITCODE) { throw 'Plugin compilation failed' }
    $jar = 'build/libs/recreated-cbc-at-fix-1.1.0.jar'
    New-Item -ItemType Directory -Force build/libs | Out-Null
    & "$jdk/jar.exe" --create --file $jar -C $out . -C "$PSScriptRoot/resources" . -C src/main/resources data/cbc_at/recipe
    if ($LASTEXITCODE) { throw 'Packaging failed' }
    Get-FileHash $jar
} finally {
    Pop-Location
}
