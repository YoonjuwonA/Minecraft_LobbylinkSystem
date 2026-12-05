# Backrooms Lobby Link — 배포 파일 만들기
#   모드를 지원하는 마인크래프트 버전마다 빌드해서, 설치 프로그램(.exe)과 함께 ..\mod-releases 폴더에 모아 줘요.
#   서버(server.js)가 이 폴더를 /lobbylink/ 로 내려줍니다 (설치 프로그램은 거기서 manifest.json 을 읽고 맞는 모드를 받아요).
#
#   사용:  powershell -ExecutionPolicy Bypass -File .\release.ps1            (전부)
#          powershell -ExecutionPolicy Bypass -File .\release.ps1 -OnlyInstaller   (설치 프로그램만 다시 컴파일)
#
#   새 마인크래프트 버전을 지원하려면 아래 $Matrix 에 한 줄 추가하고 다시 실행하세요.
#     mc     : 마크 버전 (26.3.1 같은 패치 버전은 26.3 용을 자동으로 써요)
#     api    : 그 버전의 Fabric API (https://modrinth.com/mod/fabric-api/versions 에서 확인)
#     loader : 그 버전을 지원하는 Fabric Loader 최소 버전 (https://fabricmc.net/develop)
#   ※ 새 버전에서 코드가 안 맞으면 빌드가 실패해요 — 그때는 src 를 고친 뒤 다시 실행하세요.
param([switch]$OnlyInstaller)

$ErrorActionPreference = 'Stop'
$Matrix = @(
	@{ mc = '26.2'; api = '0.161.0+26.2'; loader = '0.19.5' },
	@{ mc = '26.3'; api = '0.167.0+26.3'; loader = '0.20.1' }
)

$root = $PSScriptRoot
$out = Join-Path (Split-Path $root -Parent) 'mod-releases'
New-Item -ItemType Directory -Force $out | Out-Null
$utf8 = New-Object System.Text.UTF8Encoding($false)

# 모드 버전 · 규격 번호
$ver = ((Get-Content (Join-Path $root 'gradle.properties') -Encoding UTF8) | Where-Object { $_ -match '^version=' } | Select-Object -First 1) -replace '^version=', ''
$ver = $ver.Trim()
$protoLine = Select-String -Path (Join-Path $root 'src\client\java\com\yoon\lobbylink\LobbyLinkClient.java') -Pattern 'PROTO\s*=\s*(\d+)' | Select-Object -First 1
$proto = if ($protoLine) { [int]$protoLine.Matches[0].Groups[1].Value } else { 0 }

if (-not $OnlyInstaller) {
	# JDK 25 찾기
	$jdk = $env:JAVA_HOME
	if (-not $jdk -or -not (Test-Path (Join-Path $jdk 'bin\java.exe')) -or ((& (Join-Path $jdk 'bin\java.exe') -version 2>&1 | Out-String) -notmatch '"2[5-9]')) {
		$jdk = Join-Path $env:USERPROFILE '.jdks\temurin-25'
	}
	if (-not (Test-Path (Join-Path $jdk 'bin\java.exe'))) { throw 'JDK 25 를 찾지 못했어요. JAVA_HOME 을 JDK 25 로 지정하세요.' }
	$env:JAVA_HOME = $jdk; $env:Path = "$jdk\bin;$env:Path"

	$builds = @()
	Push-Location $root
	try {
		foreach ($m in $Matrix) {
			$tag = 'mc' + $m.mc
			Write-Host "== 마크 $($m.mc) 빌드"
			& .\gradlew.bat build --console=plain -q "-Pminecraft_version=$($m.mc)" "-Pfabric_api_version=$($m.api)" "-Ploader_version=$($m.loader)" "-Ploader_min=$($m.loader)" "-Pmc_dep=~$($m.mc)" "-Pjar_tag=$tag" 2>&1 | ForEach-Object { "$_" }
			if ($LASTEXITCODE -ne 0) { throw "마크 $($m.mc) 빌드 실패" }
			$name = "lobbylink-$tag-$ver.jar"
			$src = Join-Path $root "build\libs\$name"
			if (-not (Test-Path $src)) { throw "빌드 결과를 찾지 못했어요: $src" }
			Copy-Item $src (Join-Path $out $name) -Force
			$hash = (Get-FileHash (Join-Path $out $name) -Algorithm SHA256).Hash.ToLower()
			$builds += [ordered]@{ mc = $m.mc; version = $ver; file = $name; sha256 = $hash; size = (Get-Item (Join-Path $out $name)).Length }
		}
	} finally { Pop-Location }

	# 목록에 없는 예전 jar 정리
	Get-ChildItem $out -Filter 'lobbylink-*.jar' | Where-Object { $builds.file -notcontains $_.Name } | ForEach-Object { Write-Host "정리: $($_.Name)"; Remove-Item $_.FullName -Force }

	$manifest = [ordered]@{ name = 'lobbylink'; version = $ver; proto = $proto; generated = (Get-Date).ToString('s'); builds = $builds }
	[IO.File]::WriteAllText((Join-Path $out 'manifest.json'), ($manifest | ConvertTo-Json -Depth 5), $utf8)
	Copy-Item (Join-Path $root 'installer\index.html') (Join-Path $out 'index.html') -Force
	Write-Host "manifest.json 작성: 모드 $ver · 규격 $proto · 마크 $(($Matrix | ForEach-Object { $_.mc }) -join ', ')"
}

# 설치 프로그램 컴파일 (Windows 에 기본으로 들어 있는 .NET Framework 컴파일러 — 따로 설치할 게 없어요)
$csc = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
if (-not (Test-Path $csc)) { $csc = Join-Path $env:WINDIR 'Microsoft.NET\Framework\v4.0.30319\csc.exe' }
if (-not (Test-Path $csc)) { throw '.NET Framework 4 컴파일러(csc.exe)를 찾지 못했어요.' }
$exe = Join-Path $out 'LobbyLinkInstaller.exe'
$srcs = Get-ChildItem (Join-Path $root 'installer') -Filter '*.cs' | ForEach-Object { $_.FullName }
$refs = 'System.dll', 'System.Core.dll', 'System.Drawing.dll', 'System.Windows.Forms.dll', 'System.Web.Extensions.dll', 'System.Management.dll', 'System.IO.Compression.dll', 'System.IO.Compression.FileSystem.dll'
$cscArgs = @('/nologo', '/target:winexe', '/optimize+', '/codepage:65001', "/win32icon:$(Join-Path $root 'installer\icon.ico')", "/out:$exe") + ($refs | ForEach-Object { "/r:$_" }) + $srcs
Write-Host '== 설치 프로그램 컴파일'
& $csc @cscArgs
if ($LASTEXITCODE -ne 0) { throw '설치 프로그램 컴파일 실패' }
Write-Host "완료: $out"
Get-ChildItem $out | Select-Object Name, Length | Format-Table -AutoSize
