param(
    [string]$MinecraftHome = "",
    [string]$VersionName = "26.1-Fabric 0.19.3",
    [string]$Desktop = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$build = Join-Path $root "build"

function First-Existing([string[]]$Paths) {
    foreach ($p in $Paths) {
        if ($p -and (Test-Path $p)) { return (Resolve-Path $p).Path }
    }
    return $null
}

function Find-Jar([string]$Dir, [string]$Pattern) {
    if (-not (Test-Path $Dir)) { return $null }
    $item = Get-ChildItem $Dir -Recurse -File -Filter $Pattern -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'sources|javadoc|natives' } |
        Sort-Object Name -Descending |
        Select-Object -First 1
    if ($item) { return $item.FullName }
    return $null
}

if (-not $MinecraftHome) {
    $candidates = @(
        "D:\Minecraft\.minecraft",
        (Join-Path $env:APPDATA ".minecraft"),
        (Join-Path $env:USERPROFILE ".minecraft")
    )
    $MinecraftHome = $candidates |
        Where-Object { Test-Path (Join-Path $_ "versions\$VersionName") } |
        Select-Object -First 1
}
if (-not $MinecraftHome) { throw "找不到包含版本 $VersionName 的 .minecraft，请用 -MinecraftHome 指定。" }

$versionDir = Join-Path $MinecraftHome "versions\$VersionName"
if (-not (Test-Path $versionDir)) { throw "找不到版本目录: $versionDir" }

$clientJar = First-Existing @(
    (Join-Path $versionDir "$VersionName.jar"),
    "D:\mc26work\client.jar"
)
if (-not $clientJar) { throw "找不到 Minecraft 26.1 客户端 jar。" }

$loaderJar = First-Existing @(
    (Find-Jar (Join-Path $MinecraftHome "libraries\net\fabricmc\fabric-loader\0.19.3") "fabric-loader-*.jar"),
    (Find-Jar (Join-Path $MinecraftHome "libraries\net\fabricmc\fabric-loader") "fabric-loader-*.jar")
)
if (-not $loaderJar) { throw "找不到 fabric-loader jar。" }

$gsonJar = First-Existing @(
    (Find-Jar (Join-Path $MinecraftHome "libraries\com\google\code\gson\gson\2.13.2") "gson-*.jar"),
    (Find-Jar (Join-Path $MinecraftHome "libraries\com\google\code\gson\gson") "gson-*.jar")
)
$slf4jJar = First-Existing @(
    (Find-Jar (Join-Path $MinecraftHome "libraries\org\slf4j\slf4j-api\2.0.17") "slf4j-api-*.jar"),
    (Find-Jar (Join-Path $MinecraftHome "libraries\org\slf4j\slf4j-api") "slf4j-api-*.jar")
)
$glfwJar = First-Existing @(
    (Find-Jar (Join-Path $MinecraftHome "libraries\org\lwjgl\lwjgl-glfw\3.4.1") "lwjgl-glfw-*.jar"),
    (Find-Jar (Join-Path $MinecraftHome "libraries\org\lwjgl\lwjgl-glfw") "lwjgl-glfw-*.jar")
)
$jspecifyJar = Find-Jar (Join-Path $MinecraftHome "libraries\org\jspecify\jspecify") "jspecify-*.jar"
$fastutilJar = Find-Jar (Join-Path $MinecraftHome "libraries\it\unimi\dsi\fastutil") "fastutil-*.jar"
$brigadierJar = Find-Jar (Join-Path $MinecraftHome "libraries\com\mojang\brigadier") "brigadier-*.jar"

foreach ($pair in @(
    @("gson", $gsonJar), @("slf4j-api", $slf4jJar), @("lwjgl-glfw", $glfwJar), @("jspecify", $jspecifyJar),
    @("fastutil", $fastutilJar), @("brigadier", $brigadierJar)
)) {
    if (-not $pair[1]) { throw "找不到依赖: $($pair[0])" }
}

$apiJar = First-Existing @(
    (Get-ChildItem (Join-Path $versionDir "mods") -File -Filter "fabric-api-*.jar" -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName),
    (Get-ChildItem (Join-Path $MinecraftHome "mods") -File -Filter "fabric-api-*.jar" -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending | Select-Object -First 1 -ExpandProperty FullName)
)
if (-not $apiJar) { throw "找不到 fabric-api-*.jar（请先安装 Fabric API）。" }

$jSerialJar = First-Existing @(
    (Join-Path $root "libs\jSerialComm-2.11.4.jar"),
    (Find-Jar (Join-Path $root "libs") "jSerialComm-*.jar")
)
if (-not $jSerialJar) { throw "找不到 libs\jSerialComm-2.11.4.jar。" }

Write-Host "Minecraft: $MinecraftHome"
Write-Host "Version  : $VersionName"
Write-Host "Client   : $clientJar"
Write-Host "FabricAPI: $apiJar"

# 1. 解出 Fabric API 的嵌套模块（编译时需要 KeyMappingHelper / ClientTickEvents 等）
$apiTmp = Join-Path $build "api-extract"
if (Test-Path $apiTmp) { Remove-Item -Recurse -Force $apiTmp }
New-Item -ItemType Directory -Force $apiTmp | Out-Null
Push-Location $apiTmp
& jar xf $apiJar
Pop-Location
$nested = Get-ChildItem (Join-Path $apiTmp "META-INF\jars") -File -Filter "*.jar"
if (-not $nested) { throw "Fabric API 中没有找到嵌套模块。" }

# 2. 编译
$classes = Join-Path $build "classes"
if (Test-Path $classes) { Remove-Item -Recurse -Force $classes }
New-Item -ItemType Directory -Force $classes | Out-Null

$cp = @($clientJar, $loaderJar, $gsonJar, $slf4jJar, $glfwJar, $jspecifyJar, $fastutilJar, $brigadierJar, $jSerialJar) + $nested.FullName
$cpString = $cp -join ";"
$sources = (Get-ChildItem (Join-Path $root "src\main\java") -Recurse -File -Filter "*.java").FullName

Write-Host "Compiling $($sources.Count) source files..."
& javac -J-Xmx2G -proc:none --release 25 -encoding UTF-8 -cp "$cpString" -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw "javac 失败。" }

# 3. 资源 + jSerialComm 打包进同一个 jar
Copy-Item (Join-Path $root "src\main\resources\*") $classes -Recurse -Force
Push-Location $classes
& jar xf $jSerialJar
Pop-Location
Remove-Item (Join-Path $classes "META-INF") -Recurse -Force -ErrorAction SilentlyContinue
Get-ChildItem $classes -Recurse -File -Filter "module-info.class" | Remove-Item -Force
Get-ChildItem $classes -Recurse -File -Filter "*.SF" | Remove-Item -Force
Get-ChildItem $classes -Recurse -File -Filter "*.RSA" | Remove-Item -Force
Get-ChildItem $classes -Recurse -File -Filter "*.DSA" | Remove-Item -Force

$libs = Join-Path $build "libs"
New-Item -ItemType Directory -Force $libs | Out-Null
$jarOut = Join-Path $libs "scs225_arm-1.3.0+26.1.jar"
if (Test-Path $jarOut) { Remove-Item -Force $jarOut }
& jar --create --file $jarOut -C $classes .
if ($LASTEXITCODE -ne 0) { throw "打包失败。" }
Write-Host "Built: $jarOut"

# 4. 离线协议自检
$testClasses = Join-Path $build "test-classes"
if (Test-Path $testClasses) { Remove-Item -Recurse -Force $testClasses }
New-Item -ItemType Directory -Force $testClasses | Out-Null
$testSource = Join-Path $root "src\test\java\com\scs225\arm\ProtocolTest.java"
& javac -proc:none --release 25 -encoding UTF-8 -cp "$classes;$cpString" -d $testClasses $testSource
if ($LASTEXITCODE -ne 0) { throw "测试编译失败。" }
& java -cp "$testClasses;$classes;$cpString" com.scs225.arm.ProtocolTest
if ($LASTEXITCODE -ne 0) { throw "协议自检失败。" }

# 5. 放到桌面
if (-not $Desktop) { $Desktop = [Environment]::GetFolderPath("Desktop") }
$desktopJar = Join-Path $Desktop "SCS225-ArmControl-1.3.0+26.1.jar"
Copy-Item $jarOut $desktopJar -Force
$readme = Join-Path $root "README.md"
if (Test-Path $readme) {
    Copy-Item $readme (Join-Path $Desktop "SCS225-使用说明.md") -Force
}

Write-Host ""
Write-Host "Done."
Write-Host "Jar    : $jarOut"
Write-Host "Desktop: $desktopJar"
