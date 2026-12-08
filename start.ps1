# 会议智记 · 一键启动脚本（Windows PowerShell）
# 建议通过同目录的 start.bat 调用，避免执行策略限制：
#   start.bat            启动
#   start.bat restart    重启
#   start.bat stop       停止
#   start.bat status     查看状态
#   start.bat logs       实时查看日志

param([string]$Action = "start")

$ErrorActionPreference = "Continue"

$Root = if ($PSScriptRoot) { $PSScriptRoot } else { Split-Path -Parent $MyInvocation.MyCommand.Path }
$Backend = Join-Path $Root "backend"
$Jar = Join-Path $Backend "target\meeting-ai-0.0.1-SNAPSHOT.jar"
$Port = 8080
$RunDir = Join-Path $Root ".run"
$LogDir = Join-Path $Root "logs"
$AppPidFile = Join-Path $RunDir "app.pid"
$AppOut = Join-Path $LogDir "app.out.log"
$AppErr = Join-Path $LogDir "app.err.log"
$BuildLog = Join-Path $LogDir "build.log"
$OllamaLog = Join-Path $LogDir "ollama.out.log"
$OllamaErr = Join-Path $LogDir "ollama.err.log"
$Step = 0
$Total = 7
$JavaBin = $null

function Write-Info($m) { Write-Host "[信息] $m" -ForegroundColor Cyan }
function Write-Ok($m) { Write-Host "[成功] $m" -ForegroundColor Green }
function Write-Warn($m) { Write-Host "[注意] $m" -ForegroundColor Yellow }
function Write-Err($m) { Write-Host "[错误] $m" -ForegroundColor Red }
function Write-Step($m) { $script:Step++; Write-Host ""; Write-Host "[$script:Step/$Total] $m" -ForegroundColor Cyan }
function Die($msg, [string[]]$tips) {
  Write-Err $msg
  foreach ($t in $tips) { Write-Host "        -> $t" -ForegroundColor DarkGray }
  exit 1
}

New-Item -ItemType Directory -Force -Path $RunDir, $LogDir | Out-Null

# ---------- 通用工具 ----------

function Get-HealthUrl { "http://localhost:$Port/api/health" }
function Get-HomeUrl { "http://localhost:$Port" }

function Test-Health {
  try {
    $r = Invoke-RestMethod -Uri (Get-HealthUrl) -TimeoutSec 3 -ErrorAction Stop
    return ($r.code -eq 0)
  } catch { return $false }
}

function Get-DbTables {
  try {
    $r = Invoke-RestMethod -Uri (Get-HealthUrl) -TimeoutSec 3 -ErrorAction Stop
    return $r.data.db
  } catch { return "?" }
}

function Test-TcpPort([int]$p) {
  $client = New-Object System.Net.Sockets.TcpClient
  try {
    $ar = $client.BeginConnect("127.0.0.1", $p, $null, $null)
    if ($ar.AsyncWaitHandle.WaitOne(800) -and $client.Connected) { $client.EndConnect($ar); return $true }
    return $false
  } catch { return $false } finally { $client.Close() }
}

function Get-PortPid([int]$p) {
  try {
    $conn = Get-NetTCPConnection -LocalPort $p -State Listen -ErrorAction Stop | Select-Object -First 1
    if ($conn) { return [int]$conn.OwningProcess }
  } catch { }
  return $null
}

function Resolve-Java {
  if ($env:JAVA_HOME) {
    $j = Join-Path $env:JAVA_HOME "bin\java.exe"
    if (Test-Path $j) { return $j }
  }
  $c = Get-Command java.exe -ErrorAction SilentlyContinue
  if ($c) { return $c.Source }
  return $null
}

function Resolve-Mvn {
  foreach ($name in @("mvn.cmd", "mvn.exe", "mvn")) {
    $c = Get-Command $name -ErrorAction SilentlyContinue
    if ($c) { return $c.Source }
  }
  return $null
}

function Get-JavaMajor($java) {
  $line = (& $java -version 2>&1 | Select-Object -First 1) -as [string]
  if ($line -match '"(\d+)') { return [int]$matches[1] }
  return 0
}

function Get-ServicePid {
  if (Test-Path $AppPidFile) {
    $saved = Get-Content $AppPidFile -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($saved) {
      $p = Get-Process -Id $saved -ErrorAction SilentlyContinue
      if ($p) { return [int]$saved }
    }
  }
  $portPid = Get-PortPid $Port
  if ($portPid) {
    $cmdLine = (Get-CimInstance Win32_Process -Filter "ProcessId=$portPid" -ErrorAction SilentlyContinue).CommandLine
    if ($cmdLine -like "*meeting-ai*") { return $portPid }
  }
  return $null
}

function Import-EnvFile {
  $f = Join-Path $Root ".env"
  if (Test-Path $f) {
    Get-Content $f | ForEach-Object {
      if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$') {
        [Environment]::SetEnvironmentVariable($matches[1], $matches[2].Trim('"'), "Process")
      }
    }
    Write-Info "已加载环境变量：$f"
  }
  if (-not $env:HF_ENDPOINT) { $env:HF_ENDPOINT = "https://hf-mirror.com" }
}

# ---------- 各启动阶段 ----------

function Invoke-CheckRuntime {
  if (-not (Get-Command curl.exe -ErrorAction SilentlyContinue)) {
    Die "缺少 curl.exe，无法做健康检查" @("Windows 10/11 自带 curl，请确认系统 PATH 正常")
  }
  $script:JavaBin = Resolve-Java
  if (-not $script:JavaBin) {
    Die "未找到 Java" @("安装 JDK 17：winget install Microsoft.OpenJDK.17", "或设置 JAVA_HOME 指向 JDK 17 安装目录")
  }
  $major = Get-JavaMajor $script:JavaBin
  if ($major -lt 17) {
    Die "Java 版本过低（当前 $major），需要 17 及以上" @("安装 JDK 17：winget install Microsoft.OpenJDK.17", "设置 JAVA_HOME 后重试")
  }
  Write-Ok "Java 17 就绪：$($script:JavaBin)"

  if (-not (Test-Path (Join-Path $Backend "pom.xml"))) {
    Die "未找到 backend\pom.xml，项目结构不完整" @("请在项目根目录执行 start.bat")
  }
  Write-Ok "项目结构校验通过"
}

function Invoke-CheckConfig {
  $cfg = Join-Path $Backend "application-local.yml"
  if (-not (Test-Path $cfg)) {
    Die "缺少数据库配置文件 backend\application-local.yml" @(
      "copy backend\application-local.yml.example backend\application-local.yml",
      "编辑该文件，把 <LOCAL_DB_PASSWORD> 换成 MySQL 中 meeting 账号的密码"
    )
  }
  $content = Get-Content $cfg -Raw
  if ($content -match '(?m)^\s*password:\s*(<[^>]*>)?\s*$') {
    Die "backend\application-local.yml 中数据库密码为空或仍是占位符" @("编辑 $cfg，把 spring.datasource.password 改成真实密码")
  }

  $appYml = Join-Path $Backend "src\main\resources\application.yml"
  if (Test-Path $appYml) {
    $m = Select-String -Path $appYml -Pattern '^\s*port:\s*(\d+)' | Select-Object -First 1
    if ($m -and [int]$m.Matches[0].Groups[1].Value -ne $Port) {
      $script:Port = [int]$m.Matches[0].Groups[1].Value
      Write-Warn "application.yml 配置端口为 $($script:Port)，检测端口已同步"
    }
  }
  Write-Ok "配置文件校验通过"
}

function Invoke-EnsureMysql {
  if (Test-TcpPort 3306) { Write-Ok "MySQL 已运行（127.0.0.1:3306）"; return }
  Write-Warn "MySQL 未运行，尝试自动启动…"
  $svc = Get-Service -ErrorAction SilentlyContinue | Where-Object {
    $_.Name -match 'mysql|mariadb' -and $_.Status -ne "Running"
  } | Select-Object -First 1
  if ($svc) {
    try { Start-Service -Name $svc.Name -ErrorAction Stop; Write-Info "已启动服务：$($svc.Name)" }
    catch { Write-Warn "自动启动失败（可能需要管理员权限）：$($_.Exception.Message)" }
  } else {
    Write-Warn "未找到可启动的 MySQL 服务"
  }
  for ($i = 0; $i -lt 40; $i++) {
    if (Test-TcpPort 3306) { Write-Ok "MySQL 已启动"; return }
    Start-Sleep -Seconds 1
  }
  Die "MySQL 启动失败" @(
    "以管理员身份打开 PowerShell 后执行：Start-Service mysql*",
    "或通过 services.msc 手动启动 MySQL 服务",
    "确认 3306 端口未被占用"
  )
}

function Invoke-EnsureOllama {
  try {
    Invoke-RestMethod -Uri "http://127.0.0.1:11434/api/tags" -TimeoutSec 2 -ErrorAction Stop | Out-Null
    Write-Ok "Ollama 已运行（127.0.0.1:11434）"
    return
  } catch { }
  $bin = Get-Command ollama.exe -ErrorAction SilentlyContinue
  if (-not $bin) {
    Write-Warn "未找到 Ollama，AI 生成功能不可用（纯业务功能不受影响）"
    return
  }
  Write-Warn "Ollama 未运行，后台拉起…"
  try {
    Start-Process -FilePath $bin.Source -ArgumentList "serve" -WindowStyle Hidden `
      -RedirectStandardOutput $OllamaLog -RedirectStandardError $OllamaErr | Out-Null
  } catch { Write-Warn "Ollama 启动失败：$($_.Exception.Message)"; return }
  for ($i = 0; $i -lt 20; $i++) {
    try {
      Invoke-RestMethod -Uri "http://127.0.0.1:11434/api/tags" -TimeoutSec 2 -ErrorAction Stop | Out-Null
      Write-Ok "Ollama 已启动（日志：$OllamaLog）"
      return
    } catch { Start-Sleep -Seconds 1 }
  }
  Write-Warn "Ollama 启动超时，AI 功能可能不可用；日志：$OllamaLog"
}

function Invoke-CheckOptional {
  $asrPython = $env:AI_ASR_PYTHON
  if ($asrPython -and (Test-Path $asrPython)) {
    Write-Ok "ASR 解释器就绪：$asrPython"
  } else {
    Write-Warn "未找到 ASR 解释器（AI_ASR_PYTHON），录音转写不可用；文字稿与纯业务功能不受影响"
  }
  $ffmpeg = $env:AI_ASR_FFMPEG
  if (-not ($ffmpeg -and (Test-Path $ffmpeg)) -and -not (Get-Command ffmpeg.exe -ErrorAction SilentlyContinue)) {
    Write-Warn "未找到 ffmpeg，音频转码会失败（可选组件）"
  }
}

function Invoke-EnsurePortFree {
  if (Test-Health) { return }
  $portPid = Get-PortPid $Port
  if ($portPid) {
    $cmdLine = (Get-CimInstance Win32_Process -Filter "ProcessId=$portPid" -ErrorAction SilentlyContinue).CommandLine
    if ($cmdLine -like "*meeting-ai*") {
      Write-Warn "检测到本项目的旧进程（PID $portPid），先停止…"
      Stop-Process -Id $portPid -Force -ErrorAction SilentlyContinue
      Start-Sleep -Seconds 3
    } else {
      Die "端口 $Port 被其它程序占用（PID $portPid）" @(
        "查看占用：netstat -ano | findstr :$Port",
        "结束占用：taskkill /PID $portPid /F",
        "或修改 backend\src\main\resources\application.yml 的 server.port 后重试"
      )
    }
  } elseif (Test-TcpPort $Port) {
    Die "端口 $Port 已被占用（无法识别进程）" @("查看占用：netstat -ano | findstr :$Port", "结束占用后重试")
  }
  Write-Ok "端口 $Port 可用"
}

function Test-BootJar {
  if (-not (Test-Path $Jar)) { return $false }
  try {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($Jar)
    try {
      $entry = $zip.GetEntry('META-INF/MANIFEST.MF')
      if (-not $entry) { return $false }
      $reader = New-Object System.IO.StreamReader($entry.Open())
      try { $manifest = $reader.ReadToEnd() } finally { $reader.Dispose() }
      return $manifest -match 'Main-Class:\s*org\.springframework\.boot\.loader'
    } finally { $zip.Dispose() }
  } catch { return $false }
}

function Invoke-BuildIfNeeded {
  $needBuild = $false
  if (-not (Test-Path $Jar)) {
    $needBuild = $true
  } elseif (-not (Test-BootJar)) {
    Write-Warn "jar 缺少 Spring Boot 启动清单（IDE 打包或 repackage 被文件锁中断会留下瘦 jar），强制重新打包"
    $needBuild = $true
  } else {
    $jarTime = (Get-Item $Jar).LastWriteTime
    $newer = Get-ChildItem -Path (Join-Path $Backend "src") -Recurse -File -ErrorAction SilentlyContinue |
      Where-Object { $_.LastWriteTime -gt $jarTime } | Select-Object -First 1
    $pom = Join-Path $Backend "pom.xml"
    if (-not $newer -and (Test-Path $pom) -and ((Get-Item $pom).LastWriteTime -gt $jarTime)) { $newer = Get-Item $pom }
    if ($newer) { $needBuild = $true }
  }
  if (-not $needBuild) { Write-Ok "构建产物为最新，跳过编译"; return }

  $mvn = Resolve-Mvn
  if (-not $mvn) {
    if (Test-Path $Jar) { Write-Warn "源码比 jar 新，但未找到 Maven，继续使用已有 jar"; return }
    Die "未找到 Maven，且 jar 不存在" @("安装 Maven：winget install Apache.Maven", "或用 IDE 打包后重试")
  }
  Write-Info "检测到源码变更，开始构建（日志：$BuildLog）…"
  Push-Location $Backend
  & $mvn -B -DskipTests package *> $BuildLog
  $code = $LASTEXITCODE
  Pop-Location
  if ($code -ne 0) {
    Write-Err "构建失败，最后 30 行日志："
    Get-Content $BuildLog -Tail 30 | Write-Host
    Die "请根据上面的 Maven 报错修复后重试" @("完整日志：$BuildLog")
  }
  Write-Ok "构建完成"
}

function Write-Summary($servicePid) {
  Write-Host ""
  Write-Host "----------------------------------------------------------------" -ForegroundColor DarkGray
  Write-Host " 启动完成  PID $servicePid  系统 Windows"
  Write-Host " 访问地址：$(Get-HomeUrl)"
  Write-Host " 健康检查：$(Get-HealthUrl)"
  Write-Host " 演示账号：chen / 123456"
  Write-Host " 运行日志：$AppOut"
  Write-Host " 停止服务：start.bat stop"
  Write-Host "----------------------------------------------------------------" -ForegroundColor DarkGray
}

function Invoke-StartApp {
  if (Test-Health) {
    $runningPid = Get-ServicePid
    if (-not $runningPid) { $runningPid = "未知" }
    Write-Ok "服务已在运行（PID $runningPid）"
    Write-Summary $runningPid
    return
  }

  Write-Info "启动服务（日志：$AppOut）…"
  Add-Content -Path $AppOut -Value "`n===== $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') 启动 ====="
  $javaArgs = @("-jar", "`"$Jar`"")
  $proc = Start-Process -FilePath $JavaBin -ArgumentList $javaArgs -WorkingDirectory $Backend `
    -RedirectStandardOutput $AppOut -RedirectStandardError $AppErr -WindowStyle Hidden -PassThru
  if (-not $proc) { Die "进程创建失败" @("检查 JDK 是否完整", "尝试在命令行手动执行：java -jar $Jar") }
  $proc.Id | Set-Content -Path $AppPidFile -Encoding ascii

  for ($i = 0; $i -lt 120; $i++) {
    if (Test-Health) { break }
    Start-Sleep -Seconds 1
  }

  if (Test-Health) {
    $tables = Get-DbTables
    if ($tables -eq 0) {
      Write-Warn "服务已启动，但数据库表数量为 0"
      Write-Host "        -> 导入表结构：mysql -uroot -p < $Root\db\schema.sql" -ForegroundColor DarkGray
    }
    Write-Ok "健康检查通过（数据库表 $tables 张）"
    Write-Summary $proc.Id
    Start-Process (Get-HomeUrl) | Out-Null
    return
  }

  Write-Err "启动超时或失败，最后 40 行日志："
  if (Test-Path $AppOut) { Get-Content $AppOut -Tail 40 | Write-Host }
  if (Test-Path $AppErr) { Get-Content $AppErr -Tail 20 | Write-Host }
  Die "请根据上面的日志排查" @("常见原因：数据库密码错误、3306 未启动、jar 损坏", "完整日志：$AppOut")
}

function Invoke-StopApp {
  $servicePid = Get-ServicePid
  if (-not $servicePid) {
    Write-Info "服务未在运行"
    Remove-Item $AppPidFile -ErrorAction SilentlyContinue
    return
  }
  Write-Info "停止服务（PID $servicePid）…"
  Stop-Process -Id $servicePid -Force -ErrorAction SilentlyContinue
  for ($i = 0; $i -lt 20; $i++) {
    if (-not (Get-Process -Id $servicePid -ErrorAction SilentlyContinue)) { break }
    Start-Sleep -Seconds 1
  }
  Remove-Item $AppPidFile -ErrorAction SilentlyContinue
  Write-Ok "已停止"
}

function Invoke-ShowStatus {
  $java = Resolve-Java
  Write-Host "运行环境：Windows / Java $(if ($java) { Get-JavaMajor $java } else { '未安装' })"
  if (Test-Health) {
    $servicePid = Get-ServicePid
    if (-not $servicePid) { $servicePid = "未知" }
    Write-Ok "服务运行中（PID $servicePid，端口 $Port，数据库表 $(Get-DbTables) 张）"
    Write-Host "    访问地址：$(Get-HomeUrl)"
  } else {
    Write-Warn "服务未运行或健康检查失败"
    if (Test-Path $AppOut) {
      Write-Host "    最近日志："
      Get-Content $AppOut -Tail 5 | ForEach-Object { Write-Host "      $_" }
    }
    Write-Host "    启动命令：start.bat"
  }
}

function Invoke-StartFlow {
  Import-EnvFile
  Write-Step "检查运行环境与项目结构"; Invoke-CheckRuntime
  Write-Step "校验配置文件与端口配置"; Invoke-CheckConfig
  Write-Step "检查并启动 MySQL"; Invoke-EnsureMysql
  Write-Step "检查并启动 Ollama（可选）"; Invoke-EnsureOllama
  Write-Step "检查转写与转码组件（可选）"; Invoke-CheckOptional
  Write-Step "检测端口 $Port 占用"; Invoke-EnsurePortFree
  Write-Step "构建并启动服务"
  Invoke-BuildIfNeeded
  Invoke-StartApp
}

# ---------- 入口 ----------

Write-Host ""
Write-Host "================================" -ForegroundColor Cyan
Write-Host " 会议智记 · 一键启动"
Write-Host "================================" -ForegroundColor Cyan

switch ($Action.ToLower()) {
  "start" { Invoke-StartFlow }
  "restart" { Invoke-StopApp; Write-Step "重新启动"; $script:Step = 0; Invoke-StartFlow }
  "stop" { Invoke-StopApp }
  "status" { Invoke-ShowStatus }
  "logs" {
    if (Test-Path $AppOut) { Get-Content $AppOut -Tail 50 -Wait }
    else { Write-Warn "日志文件不存在：$AppOut" }
  }
  default {
    Write-Host "用法：start.bat [start|stop|restart|status|logs]"
    exit 1
  }
}
