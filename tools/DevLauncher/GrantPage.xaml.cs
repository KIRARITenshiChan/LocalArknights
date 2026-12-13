using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using static DevLauncher.GrantClient;

namespace DevLauncher;

public partial class GrantPage : UserControl
{
    public bool IsMall { get; set; }
    internal bool Busy => fetching || Sending;
    internal bool Sending { get; private set; }
    GrantClient client = null!;
    Func<bool> idle = null!;
    bool CanGm => client != null && idle() && client.Ready;
    bool fetching, polling, waiting, loaded;
    int generation;
    Order? uncertain;
    internal Player? Target => Players.SelectedItem as Player;
    internal Entry? Choice => Rewards.SelectedItem as Entry;
    Button GrantButton => IsMall ? BundleButton : ItemButton;
    int Quantity => IsMall ? 1 : int.TryParse(Amount.Text, out int value) ? value : 0;
    Entry[] catalog = [];
    public GrantPage() => InitializeComponent();

    internal void Initialize(GrantClient api, Func<bool> isIdle)
    {
        client = api;
        idle = isIdle;
        if (IsMall)
        {
            CatalogTitle.Text = "历史礼包";
            Placeholder.Text = "搜索礼包、奖励或 ID";
            Rewards.ItemTemplate = (DataTemplate)Resources["BundleRow"];
            DetailHeight.Height = new GridLength(2.2, GridUnitType.Star);
            ItemDetails.Visibility = Visibility.Collapsed;
            BundleDetails.Visibility = Visibility.Visible;
        }
        SetCatalog(IsMall ? Archive.All : []);
    }

    void SetCatalog(Entry[] entries)
    {
        catalog = entries;
        string? selected = Group;
        string[] priority = IsMall ? ["限定", "周期", "收藏", "签到"] : ["资源", "材料", "养成", "信物", "干员"];
        var available = entries.Select(x => x.Category).ToHashSet();
        string[] groups = [.. IsMall ? new[] { "全部" } : Array.Empty<string>(),
            .. priority.Where(x => entries.Length == 0 || available.Contains(x)), .. available.Except(priority).Order()];
        Groups.Children.Clear();
        foreach (var name in groups)
        {
            var tab = new RadioButton { Content = name, IsChecked = name == (groups.Contains(selected) ? selected : groups[0]) };
            tab.Click += FilterItems;
            Groups.Children.Add(tab);
        }
        FilterItems(this, new RoutedEventArgs());
    }

    string? Group => Groups.Children.OfType<RadioButton>().FirstOrDefault(b => b.IsChecked == true)?.Content as string;

    async void RefreshGmClick(object sender, RoutedEventArgs e) => await Refresh();

    internal async Task Refresh()
    {
        if (Busy) return;
        int? uid = uncertain?.Uid ?? Target?.Uid;
        generation++;
        fetching = true;
        polling = waiting = loaded = false;
        UpdateActions();
        GmMessage.Text = "正在读取本机账号和目录 …";
        try
        {
            var result = await client.Request(IsMall ? "bundles" : "catalog");
            var entries = result.GetProperty(IsMall ? "bundles" : "items").Deserialize<Entry[]>(JsonOptions)!;
            var users = (await client.Request("players")).GetProperty("players").Deserialize<Player[]>(JsonOptions)!;
            SetCatalog(entries);
            Players.ItemsSource = users;
            Players.SelectedItem = users.FirstOrDefault(p => p.Uid == uid)
                ?? (uid == null && users.Length == 1 ? users[0] : null);
            loaded = true;
            GmMessage.Text = users.Length == 0 ? "暂无已初始化存档，请先登录一次。" :
                Target == null ? "请选择发放对象，确认昵称和 UID 后再发放。" : ReadyMessage;
        }
        catch (Exception ex)
        {
            Players.ItemsSource = null;
            SetCatalog(IsMall ? Archive.All : []);
            GmMessage.Text = !CanGm ? OfflineMessage : Error(ex);
        }
        finally { fetching = false; UpdateActions(); }
        await ShowHistory();
    }

    string OfflineMessage => IsMall ? "可离线浏览历史礼包。发放请在服务管理中启动「开发构建」。" :
        "请在服务管理中启动「开发构建」以使用 GM 发放。";
    string ReadyMessage => IsMall ? "每次下发一份完整礼包，不扣费，不计入游戏内限购。物品随下次游戏请求同步。" :
        "物品写入存档后，随下次游戏请求同步。已发送表示服务端已返回增量。";

    async void PlayerChanged(object sender, SelectionChangedEventArgs e)
    {
        generation++;
        polling = waiting = false;
        History.ItemsSource = null;
        NoHistory.Visibility = Visibility.Visible;
        UpdateActions();
        if (!fetching && Target != null)
        {
            GmMessage.Text = ReadyMessage;
            await ShowHistory();
        }
    }

    void FilterItems(object sender, RoutedEventArgs e)
    {
        if (Groups == null || Rewards == null) return;
        var previous = uncertain?.ItemId ?? Choice?.Id;
        string query = Search.Text.Trim();
        Placeholder.Visibility = query.Length == 0 ? Visibility.Visible : Visibility.Hidden;
        var category = Group;
        var list = catalog.Where(i => (category == "全部" || i.Category == category) && i.Matches(query)).ToArray();
        Matches.Text = $"{list.Length} 项";
        NoResults.Visibility = list.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
        NoResults.Text = catalog.Length == 0 ? "目录未加载" : "没有匹配的条目";
        Rewards.ItemsSource = list;
        Rewards.SelectedItem = list.FirstOrDefault(i => i.Id == previous) ?? list.FirstOrDefault();
        if (Choice != null) Rewards.ScrollIntoView(Choice);
    }

    void RewardChanged(object sender, SelectionChangedEventArgs e)
    {
        if (IsMall)
        {
            var bundle = Choice;
            int length = bundle?.Items?.Length ?? 0;
            DetailHeight.MaxHeight = length <= 3 ? 145 + length * 25 + (bundle?.Note == null ? 0 : 38) : double.PositiveInfinity;
            BundleName.Text = bundle?.Name ?? "请选择礼包";
            BundleName.ToolTip = bundle?.Id;
            BundleDates.Text = bundle?.Dates ?? "";
            BundleDates.ToolTip = bundle?.Source;
            BundleNote.Text = bundle?.Note;
            BundleNote.Visibility = string.IsNullOrEmpty(bundle?.Note) ? Visibility.Collapsed : Visibility.Visible;
            Contents.ItemsSource = bundle?.Items;
            BundleScroll.ScrollToTop();
            BundleAmount.Text = bundle == null ? "" : $"共 {bundle.Items!.Length} 项   ·   1 份";
        }
        else
        {
            SelectedName.Text = Choice?.Name ?? "请选择物品";
            SelectedName.ToolTip = Choice?.Id;
            Limit.Text = Choice == null ? "每次选择一种物品" : Choice.Limit == 1 ?
                "一次一位，重复获取将按游戏规则折算" : $"单次上限  {Choice.Limit:N0}";
            Amount.Text = "1";
            Amount.IsReadOnly = Choice?.Limit == 1;
        }
        UpdateActions();
    }

    void QuantityChanged(object sender, TextChangedEventArgs e) => UpdateActions();

    void UpdateActions()
    {
        if (client == null) return;
        bool free = !Busy && uncertain == null;
        GmRefresh.IsEnabled = !Busy;
        Players.IsEnabled = Amount.IsEnabled = free && loaded && CanGm;
        Rewards.IsEnabled = Search.IsEnabled = Groups.IsEnabled = free && (IsMall || loaded && CanGm);
        GrantButton.Content = uncertain != null ? "核对重试" : IsMall ? "整包发放" : "确认发放";
        GrantButton.IsEnabled = !Busy && CanGm && loaded && Target != null &&
            (uncertain != null ? Target.Uid == uncertain.Uid :
             Choice != null && Quantity > 0 && (IsMall ? Choice.Items?.Length > 0 : Quantity <= Choice.Limit));
        if (Window.GetWindow(this) is MainWindow window) window.SetNavigationEnabled(!Busy);
    }

    internal async void Poll()
    {
        if (Busy || polling) return;
        UpdateActions();
        if (!CanGm) GmMessage.Text = OfflineMessage;
        else if (waiting) await ShowHistory();
    }

    async Task ShowHistory()
    {
        if (Target == null || !CanGm) { polling = false; return; }
        int current = ++generation;
        polling = true;
        try
        {
            var json = await client.Request($"history?uid={Target.Uid}");
            if (current != generation) return;
            var rows = json.GetProperty("history").Deserialize<Receipt[]>(JsonOptions)!;
            History.ItemsSource = rows.Select(r => new {
                Detail = $"{r.Created}   ·   {r.ItemId}\n{r.RequestId}",
                Summary = $"{r.Created[6..]}   {r.Name ?? catalog.FirstOrDefault(i => i.Id == r.ItemId)?.Name ?? r.ItemId} × {r.Amount:N0}",
                State = r.Sent == 1 ? "已发送" : "待同步",
                Color = r.Sent == 1 ? "#78E2C0" : "#FFD180"
            }).ToList();
            bool previouslyWaiting = waiting;
            waiting = rows.Any(r => r.Sent != 1);
            if (previouslyWaiting && !waiting && uncertain == null && !Sending)
                GmMessage.Text = "已随游戏响应发送。请在客户端确认到账，部分界面需重新打开。";
            NoHistory.Visibility = rows.Length == 0 ? Visibility.Visible : Visibility.Collapsed;
        }
        catch (Exception) { if (current == generation) GmMessage.Text = "未能读取发放记录，请刷新核对。"; }
        finally { if (current == generation) polling = false; }
    }

    async void GrantClick(object sender, RoutedEventArgs e)
    {
        if (!GrantButton.IsEnabled || Busy) return;
        var order = uncertain ?? new Order(Target!.Uid, Choice!.Id, Quantity, Guid.NewGuid());
        var name = catalog.FirstOrDefault(i => i.Id == order.ItemId)?.Name ?? order.ItemId;
        var nickname = Target?.Uid == order.Uid ? Target.Nickname : "";
        string prompt = $"目标 UID {order.Uid}  ·  {nickname}\n{name}  ×  {order.Count:N0}   ({order.ItemId})\n\n" +
            (uncertain == null ? "确认写入该账号存档吗？" : "将使用相同发放编号重试，已入账的物品不会重复发放。");
        if (IsMall && Choice?.Id == order.ItemId)
            prompt = $"目标 UID {order.Uid}  ·  {nickname}\n{name}  ·  {order.ItemId}\n\n" +
                string.Join("\n", Choice.Items!.Select(i => $"{i.Name}   {i.Quantity}")) +
                $"\n\n{Choice.Note}\n" + (uncertain == null ? "确认发放以上物品吗？" : "使用原编号核对，已入账的物品不会重复发放。");
        if (MessageBox.Show(Window.GetWindow(this), prompt, IsMall ? "确认发放礼包" : "确认 GM 发放", MessageBoxButton.YesNo, MessageBoxImage.Question,
                            MessageBoxResult.No) != MessageBoxResult.Yes) return;
        await SendOrder(order);
    }

    internal async Task SendOrder(Order order)
    {
        Sending = true;
        UpdateActions();
        GmMessage.Text = "正在提交，请稍候 …";
        try
        {
            var response = await client.Request(IsMall ? "bundle" : "grant", order);
            uncertain = null;
            GmMessage.Text = response.GetProperty("duplicate").GetBoolean() ? "已核对原记录，本次未重复发放。" :
                "已写入存档，等待游戏请求同步。可在游戏内切换页面触发请求。";
            Amount.Text = "1";
        }
        catch (Rejected ex) { uncertain = null; GmMessage.Text = ex.Message; }
        catch (Exception)
        {
            uncertain = order;
            GmMessage.Text = $"结果未确认，编号 {order.RequestId}。请使用「核对重试」。";
        }
        finally { Sending = false; UpdateActions(); }
        await ShowHistory();
    }
}
