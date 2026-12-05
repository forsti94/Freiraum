$ErrorActionPreference='Stop'
$ProgressPreference='SilentlyContinue'
$root=$PSScriptRoot
$stage=Join-Path $root '.tools/source-dist'
New-Item -ItemType Directory -Force -Path "$stage/app", "$stage/upstream-sources" | Out-Null
foreach($name in @('README.md','GOOGLE-SETUP.md','GOOGLE-CLIENT-ABO-FEED.md','LICENSE','settings.gradle','build.gradle','gradle.properties','bootstrap.ps1','build.ps1','package-source.ps1','.gitignore')) {
    Copy-Item -LiteralPath "$root/$name" -Destination "$stage/$name" -Force
}
Copy-Item -LiteralPath "$root/app/build.gradle" -Destination "$stage/app/build.gradle" -Force
Copy-Item -LiteralPath "$root/app/src" -Destination "$stage/app" -Recurse -Force
Copy-Item -LiteralPath "$root/output/dependency-sources" -Destination $stage -Recurse -Force
$archive="$stage/upstream-sources/NewPipeExtractor-v0.27.1.zip"
if(!(Test-Path -LiteralPath $archive)) {
    Invoke-WebRequest 'https://codeload.github.com/TeamNewPipe/NewPipeExtractor/zip/refs/tags/v0.27.1' -OutFile $archive
}
Compress-Archive -Path "$stage/*" -DestinationPath "$root/output/Freiraum-1.1.1-Quellcode.zip" -Force
Get-Item -LiteralPath "$root/output/Freiraum-1.1.1.apk","$root/output/Freiraum-1.1.1-Quellcode.zip" | Select-Object Name,Length
