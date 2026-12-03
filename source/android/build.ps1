param([string]$ToolRoot = 'D:/Software/PasswordBookAndroid')

$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$resolvedTools = (Resolve-Path -LiteralPath $ToolRoot).Path
$env:JAVA_HOME = (Get-ChildItem "$resolvedTools/temurin" -Directory | Select-Object -First 1).FullName
$tools = "$resolvedTools/build-tools/android-15"
$api = "$resolvedTools/platform/android-35/android.jar"
$build = "$resolvedTools/passwordbook-build"
New-Item -ItemType Directory -Force "$build/assets", "$build/classes", "$build/dex", "$build/res", "$build/generated" | Out-Null
Copy-Item -LiteralPath "$project/像素密码本.html" -Destination "$build/assets/index.html"
Copy-Item -LiteralPath "$PSScriptRoot/AndroidManifest.xml" -Destination "$build/AndroidManifest.xml"
$stagedRes = (Resolve-Path -LiteralPath "$build/res").Path
Get-ChildItem -LiteralPath $stagedRes -File -Recurse | ForEach-Object {
    $relative = [IO.Path]::GetRelativePath($stagedRes, $_.FullName)
    if (!(Test-Path -LiteralPath (Join-Path "$PSScriptRoot/res" $relative))) {
        Remove-Item -LiteralPath $_.FullName
    }
}
Copy-Item -Path "$PSScriptRoot/res/*" -Recurse -Force -Destination $stagedRes

function Invoke-BuildTool($program, [string[]]$arguments) {
    & $program @arguments
    if ($LASTEXITCODE -ne 0) { throw "$program failed ($LASTEXITCODE)" }
}
Invoke-BuildTool "$tools/aapt2.exe" @('compile','--dir',$stagedRes,'-o',"$build/resources.zip")
Invoke-BuildTool "$tools/aapt2.exe" @('link','-o',"$build/base.apk",'-I',$api,'--manifest',"$build/AndroidManifest.xml",'-A',"$build/assets",'--java',"$build/generated","$build/resources.zip")
$sources = @(Get-ChildItem -LiteralPath "$PSScriptRoot/src", "$build/generated" -Recurse -Filter '*.java' | ForEach-Object FullName)
Invoke-BuildTool "$env:JAVA_HOME/bin/javac.exe" (@('--release','8','-encoding','UTF-8','-classpath',$api,'-d',"$build/classes") + $sources)
Invoke-BuildTool "$env:JAVA_HOME/bin/jar.exe" @('cf',"$build/classes.jar",'-C',"$build/classes",'.')
Invoke-BuildTool "$tools/d8.bat" @('--min-api','26','--lib',$api,'--output',"$build/dex","$build/classes.jar")
Copy-Item -LiteralPath "$build/base.apk" -Destination "$build/unsigned.apk" -Force
Invoke-BuildTool "$env:JAVA_HOME/bin/jar.exe" @('uf',"$build/unsigned.apk",'-C',"$build/dex",'classes.dex')
Invoke-BuildTool "$tools/zipalign.exe" @('-f','4',"$build/unsigned.apk","$build/aligned.apk")

$key = "$resolvedTools/passwordbook-signing.p12"
$secretPath = "$resolvedTools/passwordbook-signing.secret"
if (!(Test-Path -LiteralPath $key)) {
    $secret = [Guid]::NewGuid().ToString('N')+[Guid]::NewGuid().ToString('N')
    $env:PASSWORD_BOOK_SIGNING_PASSWORD = $secret
    try {
        Invoke-BuildTool "$env:JAVA_HOME/bin/keytool.exe" @('-genkeypair','-keystore',$key,'-storetype','PKCS12','-storepass:env','PASSWORD_BOOK_SIGNING_PASSWORD','-alias','passwordbook','-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=Password Book Local Build')
        ConvertFrom-SecureString (ConvertTo-SecureString $secret -AsPlainText -Force) | Set-Content -LiteralPath $secretPath
    } finally { Remove-Item Env:PASSWORD_BOOK_SIGNING_PASSWORD }
}
$secure = (Get-Content -Raw -LiteralPath $secretPath).Trim() | ConvertTo-SecureString
$env:PASSWORD_BOOK_SIGNING_PASSWORD = [System.Net.NetworkCredential]::new('', $secure).Password
try {
    Invoke-BuildTool "$tools/apksigner.bat" @('sign','--v1-signing-enabled','false','--ks',$key,'--ks-key-alias','passwordbook','--ks-pass','env:PASSWORD_BOOK_SIGNING_PASSWORD','--out',"$build/signed.apk","$build/aligned.apk")
} finally { Remove-Item Env:PASSWORD_BOOK_SIGNING_PASSWORD }
Invoke-BuildTool "$tools/apksigner.bat" @('verify','--verbose',"$build/signed.apk")
Invoke-BuildTool "$tools/zipalign.exe" @('-c','4',"$build/signed.apk")
Copy-Item -LiteralPath "$build/signed.apk" -Destination "$project/密码本-1.48.apk" -Force

