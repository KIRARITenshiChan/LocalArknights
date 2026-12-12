using System.Text.Json;

namespace DevLauncher;

internal record BundleItem(string Id, string Name, string Type, int Count)
{
    public string Quantity => $"× {Count:N0}";
}

internal record Entry(string Id, string Name, string Category, int Limit = 1, BundleItem[]? Items = null,
    long? Start = null, long? End = null, string? Source = null, string? Note = null)
{
    static DateTimeOffset Local(long ts) => DateTimeOffset.FromUnixTimeSeconds(ts).ToOffset(TimeSpan.FromHours(8));
    public string Period => Start is long s ? Local(s).ToString("yyyy.MM") : Category == "签到" ? "七日" : "";
    public string Subtitle => $"{Id}   ·   {Items?.Length} 项";
    public string Dates => Category == "签到"
        ? Start is long start ? $"七日合计   ·   {Local(start):yyyy.MM.dd} 起触发" : "回归签到   ·   七日合计"
        : Start is long s && End is long e ? $"原售期   {Local(s):yyyy.MM.dd} — {Local(e):yyyy.MM.dd}" : Id;
    public bool Matches(string q) => Id.Contains(q, StringComparison.OrdinalIgnoreCase) ||
        Name.Contains(q, StringComparison.OrdinalIgnoreCase) || Period.Contains(q, StringComparison.OrdinalIgnoreCase) ||
        Items?.Any(i => i.Name.Contains(q, StringComparison.OrdinalIgnoreCase) ||
                        i.Id.Contains(q, StringComparison.OrdinalIgnoreCase)) == true;
}

internal static class Archive
{
    // The embedded copy is only for offline browsing. A running server supplies its own catalog.
    internal static readonly Entry[] All = Read();

    static Entry[] Read()
    {
        using var stream = typeof(Archive).Assembly.GetManifestResourceStream("history-bundles.json");
        return JsonSerializer.Deserialize<Entry[]>(stream!, GrantClient.JsonOptions)!;
    }
}
