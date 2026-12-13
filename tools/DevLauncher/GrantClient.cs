using System.IO;
using System.Net.Http;
using System.Text.Json;

namespace DevLauncher;

internal record Player(int Uid, string? Nickname)
{
    public string Label => $"{Nickname ?? "未命名"}    ·    UID {Uid}";
}
internal record Order(int Uid, string ItemId, int Count, Guid RequestId);
internal record Receipt(string RequestId, string ItemId, string? Name, int Amount, string Created, int Sent);

internal sealed class GrantClient(Layout files, LocalServer host)
{
    internal bool Ready => host.Running && host.Ready && host.SupportsGm;
    static readonly HttpClient GmHttp = new(new HttpClientHandler { UseProxy = false, AllowAutoRedirect = false })
        { Timeout = TimeSpan.FromSeconds(15) };
    internal static readonly JsonSerializerOptions JsonOptions = new(JsonSerializerDefaults.Web);

    internal async Task<JsonElement> Request(string endpoint, Order? order = null, object? edit = null)
    {
        if (!Ready || host.ActivePorts == null) throw new InvalidOperationException("请在服务管理页启动「开发构建」。");
        using var cfg = JsonDocument.Parse(File.ReadAllText(Path.Combine(files.Run, "config.json")));
        string? key = cfg.RootElement.GetProperty("server").GetProperty("GMKey").GetString();
        if (string.IsNullOrWhiteSpace(key)) throw new InvalidOperationException("本机未配置 GMKey，请检查配置。");
        using var request = new HttpRequestMessage(order == null && edit == null ? HttpMethod.Get : HttpMethod.Post,
            $"http://127.0.0.1:{host.ActivePorts.Http}/admin/gm/{endpoint}");
        request.Headers.Add("GMKey", key);
        if (order != null)
            request.Content = new FormUrlEncodedContent(new Dictionary<string, string> {
                ["uid"] = order.Uid.ToString(), ["itemId"] = order.ItemId, ["count"] = order.Count.ToString(),
                ["requestId"] = order.RequestId.ToString()
            });
        if (edit != null)
            request.Content = new StringContent(JsonSerializer.Serialize(edit, JsonOptions), System.Text.Encoding.UTF8, "application/json");
        using var response = await GmHttp.SendAsync(request);
        response.EnsureSuccessStatusCode();
        using var json = await JsonDocument.ParseAsync(await response.Content.ReadAsStreamAsync());
        var result = json.RootElement;
        var code = result.GetProperty("code").GetInt32();
        if (code is >= 400 and < 500)
            throw new Rejected(result.GetProperty("msg").GetString() ?? "请求未通过校验");
        if (code != 200) throw new HttpRequestException("请求未确认");
        return result.Clone();
    }

    internal sealed class Rejected(string message) : Exception(message);
    internal static string Error(Exception ex) => ex switch
    {
        Rejected => ex.Message,
        InvalidOperationException when ex.Message.StartsWith("请在") || ex.Message.StartsWith("本机") => ex.Message,
        _ => "无法读取 GM 接口，请检查服务状态和配置后刷新。"
    };
}
