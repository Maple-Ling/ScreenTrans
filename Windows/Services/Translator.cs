using System;
using System.Collections.Generic;
using System.Linq;
using System.Net.Http;
using System.Text;
using System.Text.Json.Nodes;
using System.Threading.Tasks;

namespace ScreenTrans;

/// <summary>
/// 翻译服务，和 Android 版用完全相同的接口协议。
///   edge     Microsoft Edge 免费接口（稳定，批量）
///   google   Google 免费接口（易被 429）
///   mymemory MyMemory（匿名额度小）
/// </summary>
public static class Translator
{
    private static readonly HttpClient Http = new()
    {
        Timeout = TimeSpan.FromSeconds(20),
    };

    static Translator()
    {
        Http.DefaultRequestHeaders.TryAddWithoutValidation(
            "User-Agent",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36");
    }

    public static async Task<List<string>> TranslateAsync(
        IReadOnlyList<string> texts, string target, string provider)
    {
        if (texts.Count == 0) return new List<string>();
        return provider switch
        {
            "google" => await GoogleAsync(texts, target),
            "mymemory" => await MyMemoryAsync(texts, target),
            _ => await EdgeAsync(texts, target),
        };
    }

    // ---------------------------------------------------------------- Edge
    private static async Task<List<string>> EdgeAsync(IReadOnlyList<string> texts, string target)
    {
        var result = new List<string>(texts.Count);
        foreach (var chunk in texts.Chunk(40))
            result.AddRange(await EdgeBatchAsync(chunk, target));
        return result;
    }

    private static async Task<List<string>> EdgeBatchAsync(IReadOnlyList<string> texts, string target)
    {
        var url = $"https://edge.microsoft.com/translate/translatetext?from=&to={target}";
        var arr = new JsonArray();
        foreach (var t in texts) arr.Add(Escape(t));

        using var req = new HttpRequestMessage(HttpMethod.Post, url)
        {
            Content = new StringContent(arr.ToJsonString(), Encoding.UTF8, "application/json"),
        };
        req.Headers.TryAddWithoutValidation("Origin", "https://edge.microsoft.com");

        using var resp = await Http.SendAsync(req);
        if (!resp.IsSuccessStatusCode)
            throw new InvalidOperationException($"Edge 接口返回 {(int)resp.StatusCode}（可能被限流）");

        var body = await resp.Content.ReadAsStringAsync();
        var payload = JsonNode.Parse(body)?.AsArray()
                      ?? throw new InvalidOperationException("Edge 返回格式异常");

        if (payload.Count != texts.Count)
        {
            // 一条坏数据不拖垮整批，逐条重试
            if (texts.Count <= 1) return texts.ToList();
            var retried = new List<string>(texts.Count);
            foreach (var t in texts)
            {
                try { retried.Add((await EdgeBatchAsync(new[] { t }, target))[0]); }
                catch { retried.Add(t); }
            }
            return retried;
        }

        var outList = new List<string>(texts.Count);
        for (int i = 0; i < texts.Count; i++)
        {
            var item = payload[i];
            var txt = item?["translations"]?[0]?["text"]?.GetValue<string>();
            outList.Add(Unescape(txt ?? texts[i]));
        }
        return outList;
    }

    // ---------------------------------------------------------------- Google
    private static async Task<List<string>> GoogleAsync(IReadOnlyList<string> texts, string target)
    {
        var result = new List<string>(texts.Count);
        foreach (var chunk in texts.Chunk(20))
        {
            var joined = string.Join("\n", chunk.Select(t => t.Replace("\n", " ")));
            string whole;
            try
            {
                var url = "https://translate.googleapis.com/translate_a/single?client=gtx" +
                          $"&sl=auto&tl={target}&dt=t&q={Uri.EscapeDataString(joined)}";
                var body = await Http.GetStringAsync(url);
                var arr = JsonNode.Parse(body)!.AsArray();
                var segs = arr[0]!.AsArray();
                var sb = new StringBuilder();
                foreach (var seg in segs)
                {
                    var s = seg?[0]?.GetValue<string>();
                    if (s != null) sb.Append(s);
                }
                whole = sb.ToString();
            }
            catch
            {
                // 整批失败就逐条重来
                foreach (var t in chunk) result.Add(await GoogleOneAsync(t, target));
                continue;
            }

            var lines = whole.Split('\n');
            if (lines.Length >= chunk.Length)
            {
                for (int i = 0; i < chunk.Length; i++) result.Add(lines[i].Trim());
            }
            else
            {
                foreach (var t in chunk) result.Add(await GoogleOneAsync(t, target));
            }
        }
        return result;
    }

    private static async Task<string> GoogleOneAsync(string text, string target)
    {
        try
        {
            var url = "https://translate.googleapis.com/translate_a/single?client=gtx" +
                      $"&sl=auto&tl={target}&dt=t&q={Uri.EscapeDataString(text)}";
            var body = await Http.GetStringAsync(url);
            var segs = JsonNode.Parse(body)![0]!.AsArray();
            var sb = new StringBuilder();
            foreach (var seg in segs)
            {
                var s = seg?[0]?.GetValue<string>();
                if (s != null) sb.Append(s);
            }
            return sb.ToString().Trim();
        }
        catch
        {
            return text;
        }
    }

    // ---------------------------------------------------------------- MyMemory
    private static async Task<List<string>> MyMemoryAsync(IReadOnlyList<string> texts, string target)
    {
        var lang = target is "zh-Hans" or "zh-CN" ? "zh-CN" : target;
        var result = new List<string>(texts.Count);
        foreach (var t in texts)
        {
            try
            {
                var url = "https://api.mymemory.translated.net/get?q=" +
                          Uri.EscapeDataString(t) + $"&langpair=auto|{lang}";
                var body = await Http.GetStringAsync(url);
                var node = JsonNode.Parse(body);
                var txt = node?["responseData"]?["translatedText"]?.GetValue<string>();
                result.Add(Unescape(txt ?? t));
            }
            catch
            {
                result.Add(t);
            }
        }
        return result;
    }

    // ---------------------------------------------------------------- 工具
    private static string Escape(string s) =>
        s.Replace("&", "&amp;").Replace("<", "&lt;").Replace(">", "&gt;");

    private static string Unescape(string s) =>
        s.Replace("&amp;", "&").Replace("&lt;", "<").Replace("&gt;", ">");
}
