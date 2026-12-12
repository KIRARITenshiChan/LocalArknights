using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Net.NetworkInformation;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace DevLauncher;

internal record Profile(string Title, string Jar);
internal record Options(Profile Profile, bool Voice, bool Compact, bool AutoDb);
internal record Ports(int Db, int Http, int Main, int Room, int Battle)
{
    public int[] Server => [Http, Main, Room, Battle];

    public static Ports Read(string run)
    {
        static int Port(JsonElement e, string key, int fallback = 0)
        {
            if (fallback != 0 && (e.ValueKind != JsonValueKind.Object || !e.TryGetProperty(key, out _)))
                return fallback;
            if (!int.TryParse(e.GetProperty(key).ToString(), out int port) || port is < 1 or > 65535)
                throw new InvalidDataException($"请检查 config.json 中的 {key} 端口。");
            return port;
        }

        try
        {
            using var json = JsonDocument.Parse(File.ReadAllText(Path.Combine(run, "config.json")));
            var db = json.RootElement.GetProperty("database");
            var server = json.RootElement.GetProperty("server");
            server.TryGetProperty("autochess", out var chess);
            if (db.GetProperty("host").GetString() is not ("localhost" or "127.0.0.1"))
                throw new InvalidDataException("开发启动器仅管理本机数据库，请检查 database.host。");
            var ports = new Ports(Port(db, "port"), Port(server, "http"), Port(server, "https"),
                                  Port(chess, "room", 6001), Port(chess, "multiServer", 6101));
            if (ports.Server.Append(ports.Db).Distinct().Count() != 5)
                throw new InvalidDataException("config.json 中的服务端口重复，请检查配置。");
            return ports;
        }
        catch (Exception ex) when (ex is JsonException or KeyNotFoundException or InvalidOperationException)
        {
            throw new InvalidDataException("config.json 格式异常，请检查 server 和 database 配置。");
        }
    }

    public static HashSet<int> Listening() => IPGlobalProperties.GetIPGlobalProperties()
        .GetActiveTcpListeners().Where(p => p.Address.Equals(System.Net.IPAddress.Any)
            || p.Address.Equals(System.Net.IPAddress.IPv6Any) || System.Net.IPAddress.IsLoopback(p.Address))
        .Select(p => p.Port).ToHashSet();
}

internal record Layout(string Repo, string Run, string Mysql, string? Jdk)
{
    public Profile[] Profiles => [
        new("上游原版", Path.Combine(Run, "server-upstream.jar")),
        new("Fork 仓库版", Path.Combine(Run, "server-fork.jar")),
        new("开发构建", Path.Combine(Repo, "target", "server.jar"))];
    public string Client => Path.GetFullPath(Path.Combine(Repo, @"..\Arknights Official\Hypergryph Launcher\Launcher.exe"));
    public string Java => Path.Combine(Jdk ?? "", @"bin\java.exe");
    public string? Version => Jdk == null ? null : JavaVersion(Jdk);

    static string? JavaVersion(string home)
    {
        var release = Path.Combine(home, "release");
        if (!File.Exists(release) || !File.Exists(Path.Combine(home, @"bin\javac.exe"))) return null;
        return Regex.Match(File.ReadAllText(release), "(?m)^JAVA_VERSION=\"(17|21)\\b").Groups[1].Value;
    }

    public static Layout Discover()
    {
        var root = new DirectoryInfo(AppContext.BaseDirectory);
        while (root.Parent != null && !File.Exists(Path.Combine(root.FullName, "mvnw.cmd")) &&
               !File.Exists(Path.Combine(root.FullName, "LocalArknights", "mvnw.cmd"))) root = root.Parent;
        var repo = File.Exists(Path.Combine(root.FullName, "mvnw.cmd")) ? root.FullName :
                   Path.Combine(root.FullName, "LocalArknights");
        var run = Path.GetFullPath(Path.Combine(repo, @"..\_research\localak-run"));
        if (!Directory.Exists(run)) run = Path.Combine(repo, "LocalArknights_rootlocation");
        var apps = Path.Combine(Environment.GetEnvironmentVariable("SCOOP") ??
            Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "scoop"), "apps");
        string[] homes = [Environment.GetEnvironmentVariable("LOCALAK_JAVA_HOME") ?? "",
            Path.Combine(apps, @"corretto21-jdk\current"), Environment.GetEnvironmentVariable("JAVA_HOME") ?? "",
            Path.Combine(apps, @"corretto17-jdk\current")];
        var jdk = homes.FirstOrDefault(h => h.Length > 0 && JavaVersion(h) is "21" or "17");
        return new Layout(repo, run, Path.Combine(apps, @"mysql\current"), jdk);
    }

    public static bool HasSwitches(Profile profile)
    {
        using var zip = ZipFile.OpenRead(profile.Jar);
        return zip.GetEntry("BOOT-INF/classes/com/hypergryph/arknights/game/SyncDataCompatibility.class") != null;
    }

    public static bool HasGm(Profile profile)
    {
        using var zip = ZipFile.OpenRead(profile.Jar);
        return zip.GetEntry("BOOT-INF/classes/com/hypergryph/arknights/gm/GrantController.class") != null;
    }

    public ProcessStartInfo Command(string exe, string cwd, params string[] args)
    {
        var info = new ProcessStartInfo(exe) { WorkingDirectory = cwd, UseShellExecute = false,
            CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
            RedirectStandardInput = true, StandardOutputEncoding = Encoding.UTF8, StandardErrorEncoding = Encoding.UTF8 };
        foreach (string arg in args) info.ArgumentList.Add(arg);
        if (Jdk != null)
        {
            info.Environment["JAVA_HOME"] = Jdk;
            info.Environment["PATH"] = Path.Combine(Jdk, "bin") + ";" + info.Environment["PATH"];
        }
        return info;
    }

    public string? Compatibility(Profile profile)
    {
        if (profile == Profiles[2]) {
            var local = Path.Combine(Run, "local-dev-compat.jar");
            return File.Exists(local) ? local : null;
        }
        if (profile != Profiles[0]) return null;
        // Only apply the MySQL major-version fix to the exact upstream binary it was built for.
        var fixes = Path.Combine(Run, "server-upstream.mysql");
        if (!Directory.Exists(fixes)) return null;
        using var jar = File.OpenRead(profile.Jar);
        var fix = Path.Combine(fixes, Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(jar)) + ".jar");
        return File.Exists(fix) ? fix : null;
    }

    public ProcessStartInfo ServerCommand(Options options)
    {
        if (Jdk == null || !File.Exists(Java)) throw new InvalidOperationException("未找到 JDK 21 或 17，请设置 LOCALAK_JAVA_HOME。");
        if (!File.Exists(options.Profile.Jar)) throw new FileNotFoundException("找不到所选 JAR，请切换版本或先构建源码。");
        if (!Directory.Exists(Path.Combine(Run, "data"))) throw new DirectoryNotFoundException("运行目录缺少 data 文件夹。");
        var args = new List<string> { "-Dfile.encoding=UTF-8", "-Dterminal.jline=false" };
        if (HasSwitches(options.Profile))
        {
            if (options.Voice) args.Add("-Dlocalak.sync.fixVoice=true");
            if (options.Compact) args.Add("-Dlocalak.sync.compact=true");
        }
        // Keep machine-specific compatibility classes outside the repository and its build artifacts.
        if (Compatibility(options.Profile) is string compatibility)
            args.AddRange(["-Dloader.path=" + compatibility, "-cp", options.Profile.Jar,
                "org.springframework.boot.loader.PropertiesLauncher"]);
        else
            args.AddRange(["-jar", options.Profile.Jar]);
        return Command(Java, Run, args.ToArray());
    }

    public ProcessStartInfo DatabaseCommand(int port)
    {
        var ini = Path.Combine(Mysql, "my.ini");
        var exe = Path.Combine(Mysql, @"bin\mysqld.exe");
        if (!File.Exists(ini) || !File.Exists(exe))
            throw new InvalidOperationException("未找到 Scoop MySQL 或 my.ini，请手动启动数据库。");
        int configured = 3306;
        bool server = false;
        foreach (var line in File.ReadLines(ini).Select(s => s.Trim()))
        {
            if (line.StartsWith('[')) server = line.Equals("[mysqld]", StringComparison.OrdinalIgnoreCase);
            var match = Regex.Match(line, @"(?i)^port\s*=\s*(\d+)");
            if (server && match.Success) configured = int.Parse(match.Groups[1].Value);
        }
        if (port != configured) throw new InvalidOperationException("my.ini 与数据库端口不一致，请手动启动对应的 MySQL。");
        return Command(exe, Mysql, "--defaults-file=" + ini, "--console", "--bind-address=127.0.0.1", "--mysqlx=OFF");
    }
}

internal sealed class LocalServer(Layout files, Action<string> log)
{
    Process? java, mysql;
    bool stopping;
    public bool Running => java is { HasExited: false };
    public bool OwnDb => mysql is { HasExited: false };
    public bool Ready { get; private set; }
    public bool SupportsGm { get; private set; }
    public Options? Active { get; private set; }
    public Ports? ActivePorts { get; private set; }

    // Process callbacks run on worker threads. Never forward arbitrary request bodies or credentials.
    static string? Summary(string line)
    {
        if (line.Length > 2000) return null;
        if (line.Contains("Access denied for user")) return "数据库拒绝登录，请检查 database 配置。";
        if (line.Contains("Unknown database")) return "数据库不存在，请检查 database.dbname。";
        if (line.Contains("Address already in use")) return "端口被占用，请检查监听端口。";
        if (line.Contains("Communications link failure")) return "无法连接 MySQL，请检查数据库状态。";
        if (line.Contains("UnsupportedClassVersionError")) return "Java 版本与 JAR 不兼容。";
        if (line.Contains("OutOfMemoryError")) return "Java 内存不足。";
        if (line.Contains("[syncData]") || line.Contains("[sync-compat]"))
        {
            var m = Regex.Match(line, @"\[sync(?:Data|-compat)\] (响应中补齐 \d+ 个空语音枚举|仅在响应中略去 \d+ 条已过领奖期的零进度模板任务|fixVoice=(true|false) compact=(true|false)|未启用)");
            if (m.Success) return m.Value;
        }
        if (line.Contains("[ERROR]") || line.Contains(" ERROR ") || line.StartsWith("Exception in thread"))
            return "进程报告错误，请查看日志目录中的详细记录。";
        return null;
    }

    Process Launch(ProcessStartInfo cmd, Action<string>? observe = null)
    {
        var p = new Process { StartInfo = cmd };
        string? last = null;
        void Receive(object sender, DataReceivedEventArgs e)
        {
            if (e.Data is not string line) return;
            observe?.Invoke(line);
            if (Summary(line) is string msg && Interlocked.Exchange(ref last, msg) != msg) log(msg);
        }
        p.OutputDataReceived += Receive;
        p.ErrorDataReceived += Receive;
        p.Start();
        p.BeginOutputReadLine();
        p.BeginErrorReadLine();
        return p;
    }

    public void Reap(bool requested = false)
    {
        // A timer tick can run while Stop awaits process exit. Only Stop may dispose
        // its process handles until that await has completed.
        if (stopping && !requested) return;
        if (java is { HasExited: true })
        {
            log(requested && java.ExitCode is 0 or 130 ? "服务端已停止。" : $"服务端已退出，退出码 {java.ExitCode}。");
            java.Dispose();
            java = null;
            Ready = false;
            Active = null;
        }
        if (mysql is { HasExited: true })
        {
            log($"MySQL 已退出，退出码 {mysql.ExitCode}。");
            mysql.Dispose();
            mysql = null;
        }
        if (!Running && !OwnDb) ActivePorts = null;
    }

    public async Task Start(Options options)
    {
        var ports = Ports.Read(files.Run);
        var cmd = files.ServerCommand(options);
        bool gm = Layout.HasGm(options.Profile);
        if (OwnDb && ports.Db != ActivePorts?.Db) throw new InvalidOperationException("数据库端口已修改，请先停止再启动。");
        if (Running) await Stop(false);
        Reap();
        var used = Ports.Listening();
        var conflicts = ports.Server.Where(used.Contains).ToArray();
        if (conflicts.Length > 0) throw new InvalidOperationException($"端口 {string.Join("、", conflicts)} 已被占用，未启动服务端。");
        if (!used.Contains(ports.Db))
        {
            if (!options.AutoDb) throw new InvalidOperationException("请先启动 MySQL，或勾选自动启动。");
            if (!OwnDb)
            {
                log($"正在启动 MySQL，等待端口 {ports.Db} …");
                mysql = Launch(files.DatabaseCommand(ports.Db));
                ActivePorts = ports;
            }
            var timer = Stopwatch.StartNew();
            while (!Ports.Listening().Contains(ports.Db))
            {
                if (!OwnDb) throw new InvalidOperationException("MySQL 启动失败，请检查 my.ini 和数据目录。");
                if (timer.Elapsed.TotalSeconds > 30) throw new TimeoutException("MySQL 等待超时，可停止后重试。");
                await Task.Delay(300);
            }
        }
        log(OwnDb ? "本次启动的 MySQL 已就绪。" : "复用已监听的数据库端口，停止时将保留该实例。");
        var started = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        log($"正在启动{options.Profile.Title}  ·  {Path.GetFileName(options.Profile.Jar)}");
        if (options.Voice || options.Compact)
            log($"同步设置  ·  补齐空语音 {(options.Voice ? "开" : "关")}  /  精简过期任务 {(options.Compact ? "开" : "关")}");
        java = Launch(cmd, line => { if (line.Contains("启动完成!")) started.TrySetResult(); });
        ActivePorts = ports;
        Active = options;
        SupportsGm = gm;
        var done = await Task.WhenAny(started.Task, java.WaitForExitAsync(), Task.Delay(60000));
        if (!Running) throw new InvalidOperationException("服务端未能启动，请检查服务端日志。");
        if (done != started.Task) throw new TimeoutException("服务端未报告就绪，请查看日志或停止后重试。");
        Ready = true;
        log($"服务端已就绪  ·  HTTP {ports.Http}  ·  PID {java.Id}");
    }

    public async Task Build()
    {
        if (files.Jdk == null) throw new InvalidOperationException("构建需要 JDK 21 或 17。");
        if (!File.Exists(Path.Combine(files.Repo, "mvnw.cmd"))) throw new FileNotFoundException("找不到 mvnw.cmd。");
        var cmd = files.Command(Path.Combine(Environment.SystemDirectory, "cmd.exe"), files.Repo,
                                "/d", "/c", "mvnw.cmd", "-B", "-ntp", "clean", "verify");
        var path = Path.Combine(files.Run, "logs", "build.log");
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        using var output = TextWriter.Synchronized(new StreamWriter(path, false) { AutoFlush = true });
        log("正在构建并测试源码，完整记录见 logs\\build.log。");
        using var build = Launch(cmd, line => {
            try { output.WriteLine(line); } catch (IOException) { /* Keep draining Maven output. */ }
            if (line.StartsWith("[INFO] Tests run:") && !line.Contains(" -- "))
                log(Regex.Match(line, @"Tests run: \d+, Failures: \d+, Errors: \d+, Skipped: \d+").Value);
        });
        await build.WaitForExitAsync();
        if (build.ExitCode != 0 || !File.Exists(files.Profiles[2].Jar))
            throw new InvalidOperationException("构建失败，请检查 logs\\build.log。");
        log("构建成功，已选中新的 target\\server.jar。");
    }

    [DllImport("kernel32.dll")] static extern bool AttachConsole(uint pid);
    [DllImport("kernel32.dll")] static extern bool FreeConsole();
    [DllImport("kernel32.dll")] static extern bool SetConsoleCtrlHandler(IntPtr handler, bool ignore);
    [DllImport("kernel32.dll")] static extern bool GenerateConsoleCtrlEvent(uint code, uint group);
    [DllImport("kernel32.dll")] static extern uint GetConsoleProcessList([Out] uint[] ids, uint size);

    // Ctrl+C is console-wide. Only send it to our own isolated Java console.
    static async Task Interrupt(Process p)
    {
        if (!AttachConsole((uint)p.Id)) return;
        try
        {
            uint[] ids = new uint[2];
            if (GetConsoleProcessList(ids, 2) != 2 || !ids.Contains((uint)p.Id)) return;
            if (!SetConsoleCtrlHandler(IntPtr.Zero, true) || !GenerateConsoleCtrlEvent(0, 0)) return;
            // Delivery is asynchronous. Keep ignoring our copy until Java has exited.
            await Task.WhenAny(p.WaitForExitAsync(), Task.Delay(12000));
        }
        finally { FreeConsole(); SetConsoleCtrlHandler(IntPtr.Zero, false); }
    }

    public async Task Stop(bool includeDb, Func<bool>? confirmForce = null)
    {
        if (stopping) throw new InvalidOperationException("服务端正在停止，请稍候。");
        stopping = true;
        try { await StopProcesses(includeDb, confirmForce); }
        finally { stopping = false; Reap(requested: true); }
    }

    async Task StopProcesses(bool includeDb, Func<bool>? confirmForce)
    {
        if (java is { HasExited: false })
        {
            log("正在停止服务端 …");
            await Interrupt(java);
            if (!java.HasExited)
            {
                if (confirmForce?.Invoke() != true) throw new InvalidOperationException("服务端仍在运行，请点击停止后重试。");
                java.Kill();
                await java.WaitForExitAsync();
            }
        }
        Reap(requested: true);
        if (includeDb && mysql is { HasExited: false })
        {
            log("正在等待 MySQL 保存并退出 …");
            // Windows MySQL names its clean shutdown event after the monitor or standalone PID.
            if (EventWaitHandle.TryOpenExisting($"mysqld{mysql.Id}_shutdown", out var evt) ||
                EventWaitHandle.TryOpenExisting("MYSQLShutdown" + mysql.Id, out evt))
                using (evt) evt.Set();
            else throw new InvalidOperationException("MySQL 暂时无法正常退出，已保留进程，请稍后重试。");
            await Task.WhenAny(mysql.WaitForExitAsync(), Task.Delay(30000));
            if (!mysql.HasExited) throw new TimeoutException("MySQL 正在退出，请稍后检查状态。");
        }
    }
}
