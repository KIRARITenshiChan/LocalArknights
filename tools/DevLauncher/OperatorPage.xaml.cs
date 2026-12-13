using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using static DevLauncher.GrantClient;

namespace DevLauncher;

internal record Upgrade(string Id, string Name, int Value, int Max, int Phase, int Level);
internal record Owned(string InstId, string CharId, string Version, string Name, int Stars, int EvolvePhase,
    int Level, int Potential, int PotentialMax, int MainSkillLvl, int FavorPoint, int[] Levels, int[] SkillCaps,
    Upgrade[] Skills, Upgrade[] Modules)
{
    public string Detail => $"{Stars} 星   ·   精 {EvolvePhase}   ·   Lv. {Level}";
}

public partial class OperatorPage : UserControl
{
    GrantClient client = null!;
    internal bool Busy { get; private set; }
    bool updating;
    Owned[] roster = [];
    int[] thresholds = [];
    readonly List<(Upgrade Entry, ComboBox Control, bool Module)> fields = [];
    internal Owned? Current => Roster.SelectedItem as Owned;
    internal Player? Target => Players.SelectedItem as Player;
    const string Help = "编辑不消耗材料。修改精英阶段或等级会清空当前经验，降低培养条件会同步调整专精和模组。";

    public OperatorPage() => InitializeComponent();
    internal void Initialize(GrantClient api) => client = api;

    void SetBusy(bool value)
    {
        Busy = value;
        Body.IsEnabled = !value;
        if (Window.GetWindow(this) is MainWindow window) window.SetNavigationEnabled(!value);
    }

    async void RefreshClick(object sender, RoutedEventArgs e) => await Refresh();

    internal async Task Refresh()
    {
        if (Busy) return;
        int? uid = Target?.Uid;
        SetBusy(true);
        try
        {
            Message.Text = "正在读取账号…";
            var list = (await client.Request("players")).GetProperty("players").Deserialize<Player[]>(JsonOptions)!;
            Players.ItemsSource = list;
            Players.SelectedItem = list.FirstOrDefault(p => p.Uid == uid) ?? (list.Length == 1 && uid == null ? list[0] : null);
            await LoadRoster();
        }
        catch (Exception ex)
        {
            Players.ItemsSource = null;
            ShowRows([]);
            Message.Text = Error(ex);
        }
        finally { SetBusy(false); }
    }

    async void PlayerChanged(object sender, SelectionChangedEventArgs e)
    {
        if (Busy) return;
        SetBusy(true);
        try { Search.Clear(); await LoadRoster(); }
        catch (Exception ex) { ShowRows([]); Message.Text = Error(ex); }
        finally { SetBusy(false); }
    }

    async Task LoadRoster()
    {
        string? keep = Current?.InstId;
        ShowRows([]);
        if (Target == null) { Message.Text = "请选择已初始化的账号。"; return; }
        Message.Text = "正在读取已拥有的干员…";
        var data = await client.Request($"operators?uid={Target.Uid}");
        thresholds = data.GetProperty("thresholds").Deserialize<int[]>()!;
        var rows = data.GetProperty("operators").Deserialize<Owned[]>(JsonOptions)!;
        ShowRows(rows.OrderByDescending(x => x.Stars).ThenByDescending(x => x.EvolvePhase)
            .ThenByDescending(x => x.Level).ThenBy(x => x.Name).ToArray(), keep);
        Message.Text = rows.Length == 0 ? "未找到可以编辑的干员。" : Help;
    }

    void ShowRows(Owned[] rows, string? keep = null)
    {
        roster = rows;
        ApplyFilter(keep);
    }

    void Filter(object sender, TextChangedEventArgs e) => ApplyFilter(Current?.InstId);

    void ApplyFilter(string? keep)
    {
        string q = Search.Text.Trim();
        Hint.Visibility = q.Length == 0 ? Visibility.Visible : Visibility.Hidden;
        var matches = roster.Where(x => x.Name.Contains(q, StringComparison.OrdinalIgnoreCase) ||
            x.CharId.Contains(q, StringComparison.OrdinalIgnoreCase) || x.InstId == q).ToArray();
        Count.Text = $"{matches.Length} / {roster.Length}";
        var selected = matches.FirstOrDefault(x => x.InstId == keep) ?? matches.FirstOrDefault();
        // Keep unsaved changes while narrowing the search to the same operator.
        bool same = selected != null && ReferenceEquals(selected, Current);
        if (same) Roster.SelectionChanged -= SelectOperator;
        Roster.ItemsSource = matches;
        Roster.SelectedItem = selected;
        if (same) Roster.SelectionChanged += SelectOperator;
        if (Current != null) Roster.ScrollIntoView(Current);
        Empty.Text = roster.Length == 0 ? "选择账号与已拥有的干员" : "没有匹配的干员";
    }

    void SelectOperator(object sender, SelectionChangedEventArgs e)
    {
        Editor.Visibility = Current == null ? Visibility.Collapsed : Visibility.Visible;
        Empty.Visibility = Current == null ? Visibility.Visible : Visibility.Collapsed;
        if (Current != null) Populate(Current);
    }

    void ResetClick(object sender, RoutedEventArgs e)
    {
        if (Current != null) Populate(Current);
    }

    void Populate(Owned op)
    {
        updating = true;
        try
        {
            Title.Text = op.Name;
            Identity.Text = op.CharId;
            Phase.ItemsSource = Enumerable.Range(0, op.Levels.Length).Select(i => i == 0 ? "未精英化" : $"精英 {i}");
            Phase.SelectedIndex = Math.Clamp(op.EvolvePhase, 0, op.Levels.Length - 1);
            Limit(Level, op.Levels[Phase.SelectedIndex], op.Level);
            Limit(Potential, op.PotentialMax, op.Potential);
            Limit(Skill, op.SkillCaps[Phase.SelectedIndex], op.MainSkillLvl);
            TrustBar.Maximum = thresholds.Length - 1;
            Trust.ToolTip = $"信赖点数  0–{thresholds[^1]}";
            Trust.Text = Math.Clamp(op.FavorPoint, 0, thresholds[^1]).ToString();
            fields.Clear();
            AddRows(Skills, op.Skills, false);
            AddRows(Modules, op.Modules, true);
            Scroll.ScrollToTop();
            Message.Text = Help;
        }
        finally { updating = false; }
        UpdateLimits(this, EventArgs.Empty);
        TrustChanged(this, EventArgs.Empty);
    }

    static void Limit(ComboBox box, int max, int value)
    {
        if (box.Items.Count != max) box.ItemsSource = Enumerable.Range(1, max);
        box.SelectedIndex = Math.Clamp(value, 1, max) - 1;
        box.IsEnabled = max > 1;
    }

    void AddRows(StackPanel panel, Upgrade[] entries, bool module)
    {
        panel.Children.Clear();
        if (entries.Length == 0) panel.Children.Add(new TextBlock { Text = module ? "暂无可编辑模组" : "暂无技能",
            Foreground = Brushes.SlateGray, FontSize = 13 });
        foreach (var entry in entries)
        {
            var line = new DockPanel { Margin = new Thickness(0, 2, 0, 2), ToolTip = entry.Id };
            var selector = new ComboBox { Width = 106, FontSize = 13, Padding = new Thickness(7, 3, 7, 3),
                ItemsSource = Enumerable.Range(0, entry.Max + 1).Select(i => module
                    ? (i == 0 ? "未解锁" : $"等级 {i}") : (i == 0 ? "未专精" : $"专精 {i}")),
                SelectedIndex = Math.Clamp(entry.Value, 0, entry.Max) };
            selector.SelectionChanged += Edited;
            DockPanel.SetDock(selector, Dock.Right);
            line.Children.Add(selector);
            line.Children.Add(new TextBlock { Text = entry.Name, VerticalAlignment = VerticalAlignment.Center,
                TextTrimming = TextTrimming.CharacterEllipsis, FontSize = 13, Margin = new Thickness(0, 0, 8, 0) });
            panel.Children.Add(line);
            fields.Add((entry, selector, module));
        }
    }

    void UpdateLimits(object sender, EventArgs e)
    {
        if (updating || Current is not Owned op || Phase.SelectedIndex < 0) return;
        updating = true;
        try
        {
            int p = Phase.SelectedIndex;
            Limit(Level, op.Levels[p], Level.SelectedIndex + 1);
            Limit(Skill, op.SkillCaps[p], Skill.SelectedIndex + 1);
            foreach (var (entry, box, module) in fields)
            {
                bool eligible = p > entry.Phase || p == entry.Phase && Level.SelectedIndex + 1 >= entry.Level;
                // The whole form is disabled during a reload. Only the operator's limits may reset values.
                bool allowed = entry.Max > 0 && eligible && (module || Skill.SelectedIndex == 6);
                box.IsEnabled = allowed;
                if (!allowed) box.SelectedIndex = 0;
                ((DockPanel)box.Parent).ToolTip = allowed ? entry.Id : entry.Max == 0 ? "不可专精" :
                    module ? $"需要精英 {entry.Phase}，等级 {entry.Level}" : "需要精英 2，技能等级 7";
            }
        }
        finally { updating = false; }
        Edited(sender, e);
    }

    void TrustChanged(object sender, EventArgs e)
    {
        if (updating || Current == null) return;
        if (ValidPoints(out var points))
        {
            int index = Array.BinarySearch(thresholds, points);
            updating = true;
            TrustBar.Value = index < 0 ? ~index - 1 : index;
            updating = false;
            Percent.Text = $"{TrustBar.Value}%";
        }
        else Percent.Text = "—";
        Edited(sender, e);
    }

    bool ValidPoints(out int points) => int.TryParse(Trust.Text, out points) && points >= 0 && points <= thresholds[^1];

    void PercentChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (!updating && Current != null) Trust.Text = thresholds[(int)e.NewValue].ToString();
    }

    List<string> Changes(Owned op)
    {
        List<string> lines = [];
        void Add(string name, int old, int next)
        {
            if (old != next) lines.Add($"{name}    {old} → {next}");
        }
        Add("精英阶段", op.EvolvePhase, Phase.SelectedIndex);
        Add("等级", op.Level, Level.SelectedIndex + 1);
        Add("潜能", op.Potential, Potential.SelectedIndex + 1);
        Add("技能等级", op.MainSkillLvl, Skill.SelectedIndex + 1);
        if (ValidPoints(out var points)) Add("信赖点数", op.FavorPoint, points);
        foreach (var (entry, control, module) in fields)
            Add((module ? "模组  " : "专精  ") + entry.Name, entry.Value, control.SelectedIndex);
        return lines;
    }

    void Edited(object sender, EventArgs e)
    {
        if (updating || Current == null) return;
        int count = Changes(Current).Count;
        bool valid = ValidPoints(out _);
        Pending.Text = !valid ? $"信赖应为 0–{thresholds[^1]}" : count == 0 ? "尚未修改" : $"已修改 {count} 项";
        Save.IsEnabled = valid && count > 0;
    }

    internal object Payload(Owned op) => new {
        op.InstId, op.CharId, op.Version, evolvePhase = Phase.SelectedIndex, level = Level.SelectedIndex + 1,
        potential = Potential.SelectedIndex + 1, mainSkillLvl = Skill.SelectedIndex + 1, favorPoint = int.Parse(Trust.Text),
        skills = fields.Where(x => !x.Module).ToDictionary(x => x.Entry.Id, x => x.Control.SelectedIndex),
        modules = fields.Where(x => x.Module).ToDictionary(x => x.Entry.Id, x => x.Control.SelectedIndex)
    };

    async void SaveClick(object sender, RoutedEventArgs e)
    {
        if (Busy || Current is not Owned op || Target is not Player target || !Save.IsEnabled) return;
        var lines = Changes(op);
        if (op.EvolvePhase != Phase.SelectedIndex || op.Level != Level.SelectedIndex + 1) lines.Add("当前等级经验将归零");
        var confirm = target.Label + "\n" + op.Name + "\n\n" + string.Join("\n", lines) +
            "\n\n将直接写入本地存档并同步到游戏。确认保存？";
        if (MessageBox.Show(Window.GetWindow(this), confirm, "确认干员修改", MessageBoxButton.OKCancel,
                MessageBoxImage.Question, MessageBoxResult.Cancel) != MessageBoxResult.OK) return;
        await Persist(target, op);
    }

    internal async Task Persist(Player target, Owned op)
    {
        SetBusy(true);
        try
        {
            await client.Request($"operator?uid={target.Uid}", edit: Payload(op));
            await LoadRoster();
            Message.Text = $"已保存 {op.Name} 的修改。下次游戏请求时同步，必要时重新打开干员详情。";
        }
        catch (Exception ex)
        {
            Message.Text = ex is Rejected ? Error(ex) : "未能确认保存结果，请刷新核对存档。";
        }
        finally { SetBusy(false); }
    }
}
