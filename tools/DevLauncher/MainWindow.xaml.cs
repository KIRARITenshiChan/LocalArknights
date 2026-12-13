using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Threading;

namespace DevLauncher;

public partial class MainWindow : Window
{
    [STAThread]
    public static void Main()
    {
        using var instance = new Mutex(true, @"Local\LocalAK.DevLauncher", out var first);
        if (!first) { MessageBox.Show("开发启动器已打开，请切换到现有窗口。", "LocalArknights"); return; }
        try { new Application().Run(new MainWindow(Layout.Discover())); }
        catch (Exception ex) { MessageBox.Show(ex.Message, "启动器异常", MessageBoxButton.OK, MessageBoxImage.Error); }
    }

    record Settings(int Version, bool Voice = true, bool Compact = true, bool AutoDb = true, int Schema = 0);
    readonly Layout files;
    readonly LocalServer host;
    readonly RadioButton[] choices;
    readonly string preferences;
    readonly DispatcherTimer timer = new() { Interval = TimeSpan.FromSeconds(2) };
    string? operation;
    bool supported, closing;
    int Index => Array.FindIndex(choices, b => b.IsChecked == true);
    Options Selected => new(files.Profiles[Index], supported && Voice.IsChecked == true,
        supported && Compact.IsChecked == true, AutoDb.IsChecked == true);

    internal MainWindow(Layout layout, string? settingsFile = null)
    {
        InitializeComponent();
        files = layout;
        host = new LocalServer(files, Log);
        preferences = settingsFile ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
            "LocalArknights", "launcher.json");
        var grantsApi = new GrantClient(files, host);
        foreach (FrameworkElement page in Pages.Children)
        {
            if (page is OperatorPage roster) roster.Initialize(grantsApi);
            if (page is GrantPage grants) grants.Initialize(grantsApi, () => operation == null);
            var tab = new RadioButton { Content = page.Tag, Tag = page, MinWidth = 74, IsChecked = page.Visibility == Visibility.Visible };
            tab.Click += async (_, _) => await ShowPage(page);
            Navigation.Children.Add(tab);
        }
        choices = Versions.Children.Cast<RadioButton>().ToArray();
        Settings? saved = null;
        try { if (File.Exists(preferences)) saved = JsonSerializer.Deserialize<Settings>(File.ReadAllText(preferences)); }
        catch (Exception ex) when (ex is IOException or JsonException or UnauthorizedAccessException) { Log("未能读取启动偏好，已使用默认设置。"); }
        if (saved is { Schema: 0 }) saved = saved with { Version = saved.Version == 1 ? 0 : 2 };
        saved ??= new Settings(File.Exists(files.Profiles[2].Jar) ? 2 : File.Exists(files.Profiles[0].Jar) ? 0 : 2);
        choices[Math.Clamp(saved.Version, 0, choices.Length - 1)].IsChecked = true;
        Voice.IsChecked = saved.Voice;
        Compact.IsChecked = saved.Compact;
        AutoDb.IsChecked = saved.AutoDb;
        ClientButton.Visibility = File.Exists(files.Client) ? Visibility.Visible : Visibility.Collapsed;
        EnvironmentLabel.Text = "开发启动器   /   " + (files.Version is string v ? "JDK " + v : "未找到 JDK");
        EnvironmentLabel.ToolTip = files.Jdk;
        Log("工作目录  " + files.Run);
        try
        {
            var ports = Ports.Read(files.Run);
            Log($"HTTP {ports.Http}   主端口 {ports.Main}   房间 {ports.Room}   对战 {ports.Battle}");
        }
        catch (Exception ex) { Log(ex.Message); }
        UpdateSelection();
        timer.Tick += (_, _) => { RefreshState(); (CurrentPage as GrantPage)?.Poll(); };
        timer.Start();
        Closed += (_, _) => timer.Stop();
    }

    internal void SetNavigationEnabled(bool enabled) => Navigation.IsEnabled = enabled && operation == null;

    FrameworkElement CurrentPage => Pages.Children.Cast<FrameworkElement>().Single(p => p.Visibility == Visibility.Visible);

    async Task ShowPage(FrameworkElement next)
    {
        if (CurrentPage == next) return;
        CurrentPage.Visibility = Visibility.Collapsed;
        next.Visibility = Visibility.Visible;
        if (next is GrantPage page) await page.Refresh();
        if (next is OperatorPage roster) await roster.Refresh();
    }

    void Log(string message)
    {
        if (message.Length == 0) return;
        if (!Dispatcher.CheckAccess()) { Dispatcher.InvokeAsync(() => Log(message)); return; }
        var follow = ConsoleLog.VerticalOffset + ConsoleLog.ViewportHeight >= ConsoleLog.ExtentHeight - 3;
        if (ConsoleLog.Text.Length > 50000) ConsoleLog.Text = ConsoleLog.Text[10000..];
        ConsoleLog.AppendText($"{DateTime.Now:HH:mm:ss}   {message}\n");
        if (follow) ConsoleLog.ScrollToEnd();
    }

    void SelectionChanged(object sender, RoutedEventArgs e) => UpdateSelection();

    void UpdateSelection()
    {
        var profile = files.Profiles[Index];
        supported = false;
        var label = Path.GetRelativePath(Index == 2 ? files.Repo : files.Run, profile.Jar);
        if (!File.Exists(profile.Jar)) label += Index == 2 ? "    ·    请先构建并测试" : "    ·    文件不存在";
        else
        {
            try
            {
                supported = Layout.HasSwitches(profile);
                if (Index == 0 && files.Compatibility(profile) != null) label += "    ·    MySQL 版本兼容";
                label += $"    ·    {File.GetLastWriteTime(profile.Jar):MM-dd HH:mm}    ·    " +
                    (supported ? "支持同步选项" : "此版本不支持同步选项") +
                    (Layout.HasGm(profile) ? "    ·    支持在线 GM" : "");
            }
            catch (Exception ex) when (ex is IOException or InvalidDataException or UnauthorizedAccessException)
            { label += "    ·    无法读取此 JAR"; }
        }
        JarLabel.Text = label;
        JarLabel.ToolTip = profile.Jar;
        RefreshState();
    }

    void SaveSettings()
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(preferences)!);
            File.WriteAllText(preferences, JsonSerializer.Serialize(new Settings(Index, Voice.IsChecked == true,
                Compact.IsChecked == true, AutoDb.IsChecked == true, Schema: 1)));
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { Log("无法保存启动偏好。"); }
    }

    void RefreshState()
    {
        bool idle = operation == null;
        Navigation.IsEnabled = idle && CurrentPage is not (GrantPage { Busy: true } or OperatorPage { Busy: true });
        if (idle) host.Reap();
        bool running = host.Running;
        Versions.IsEnabled = AutoDb.IsEnabled = idle;
        Voice.IsEnabled = Compact.IsEnabled = idle && supported;
        StartButton.IsEnabled = idle && !running;
        RestartButton.IsEnabled = idle && running;
        StopButton.IsEnabled = idle && (running || host.OwnDb);
        BuildButton.IsEnabled = idle && !running;
        ConfigButton.IsEnabled = idle;
        string status = operation ?? (running ? (host.Ready ? "运行中" : "未就绪") : "未启动");
        Hint.Text = running && host.Active != null ? "当前运行 · " + host.Active.Profile.Title +
            (host.Active != Selected ? "    /    重启后应用所选设置" : "") : "";
        try
        {
            var ports = host.ActivePorts ?? Ports.Read(files.Run);
            var used = Ports.Listening();
            Database.Text = $"MySQL  ·  {ports.Db}  /  " + (used.Contains(ports.Db) ?
                (host.OwnDb ? "已启动" : "已监听") : (host.OwnDb ? "等待中" : "未启动"));
            if (!running && idle && ports.Server.Any(used.Contains))
            {
                status = "端口占用";
                Hint.Text = "请检查端口  " + string.Join("、", ports.Server.Where(used.Contains));
            }
        }
        catch (Exception) { Database.Text = "请检查 config.json 或本机端口"; }
        Status.Text = status;
        var color = status switch
        {
            "运行中" => ("#066E59", "#D7F2E8"), "未启动" => ("#516478", "#E5EAF0"),
            _ => ("#8E5914", "#FFF0D4")
        };
        Status.Foreground = (Brush)new BrushConverter().ConvertFromString(color.Item1)!;
        Badge.Background = (Brush)new BrushConverter().ConvertFromString(color.Item2)!;
    }

    async Task RunAction(string label, Func<Task> action)
    {
        if (operation != null) return;
        operation = label;
        SaveSettings();
        RefreshState();
        try { await action(); }
        catch (Exception ex) { Log(ex.Message); ConsoleLog.ScrollToEnd(); }
        finally { operation = null; UpdateSelection(); }
    }

    async void StartClick(object sender, RoutedEventArgs e) =>
        await RunAction(host.Running ? "重启中" : "启动中", () => host.Start(Selected));

    async void BuildClick(object sender, RoutedEventArgs e) => await RunAction("构建中", async () =>
    {
        await host.Build();
        choices[2].IsChecked = true;
        SaveSettings();
    });

    Task Stop() => RunAction("停止中", () => host.Stop(true, () => MessageBox.Show(this,
        "服务端没有正常退出。要强制结束本次启动的 Java 进程吗？未保存的修改可能丢失。",
        "停止服务端", MessageBoxButton.YesNo, MessageBoxImage.Warning, MessageBoxResult.No) == MessageBoxResult.Yes));

    async void StopClick(object sender, RoutedEventArgs e) => await Stop();
    void ClearClick(object sender, RoutedEventArgs e) => ConsoleLog.Clear();

    void OpenClick(object sender, RoutedEventArgs e)
    {
        try
        {
            if (sender == ConfigButton)
            {
                var path = Path.Combine(files.Run, "config.json");
                if (!File.Exists(path)) { Log("请先将 config.example.json 复制为 config.json。"); return; }
                Process.Start(new ProcessStartInfo(Path.Combine(Environment.SystemDirectory, "notepad.exe")) { ArgumentList = { path } });
                return;
            }
            var target = sender == ClientButton ? files.Client : sender == LogButton ? Path.Combine(files.Run, "logs") : files.Run;
            if (sender == LogButton && !Directory.Exists(target)) { Log("还没有生成日志目录。"); return; }
            Process.Start(new ProcessStartInfo(target) { UseShellExecute = true,
                WorkingDirectory = sender == ClientButton ? Path.GetDirectoryName(target)! : files.Run });
        }
        catch (Exception ex) { Log("打开失败，" + ex.Message); }
    }

    async void OnClosing(object? sender, CancelEventArgs e)
    {
        if (closing) return;
        if (operation != null || CurrentPage is GrantPage { Sending: true } or OperatorPage { Busy: true }) { e.Cancel = true; Log("请等当前操作结束后再关闭窗口。"); return; }
        SaveSettings();
        if (!host.Running && !host.OwnDb) return;
        e.Cancel = true;
        if (MessageBox.Show(this, "要停止本窗口启动的服务并退出吗？已在运行的外部数据库会保留。",
            "退出开发启动器", MessageBoxButton.YesNo, MessageBoxImage.Question) != MessageBoxResult.Yes) return;
        await Task.Yield();
        await Stop();
        if (host.Running || host.OwnDb) return;
        closing = true;
        Close();
    }
}
