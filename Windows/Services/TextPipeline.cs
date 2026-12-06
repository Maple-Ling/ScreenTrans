using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.RegularExpressions;

namespace ScreenTrans;

public sealed class Para
{
    public string Text { get; set; } = "";
    public string Trans { get; set; } = "";
    public double X, Y, W, H;
    public List<OcrTextLine> Lines { get; } = new();
    public double Right => X + W;
    public double Bottom => Y + H;
}

/// <summary>与 Android 版 Ocr.kt 中的逻辑一一对应</summary>
public static class TextPipeline
{
    private static readonly Regex Cjk = new(@"[\u4e00-\u9fff]", RegexOptions.Compiled);
    private static readonly Regex Latin = new("[A-Za-z0-9]", RegexOptions.Compiled);
    private static readonly Regex Letter = new("[A-Za-z]", RegexOptions.Compiled);
    private static readonly Regex Meaningful = new(@"[A-Za-z\u4e00-\u9fff]", RegexOptions.Compiled);

    /// <summary>噪声过滤，挡住图标被识别成文字的情况</summary>
    public static bool IsNoise(OcrTextLine l)
    {
        var t = l.Text.Trim();
        if (t.Length == 0) return true;
        if (!Meaningful.IsMatch(t)) return true;
        if (l.W <= 0 || l.H <= 0) return true;

        bool hasCjk = Cjk.IsMatch(t);
        int letterCount = Letter.Matches(t).Count;

        if (t.Length == 1) return true;

        if (t.Length <= 2 && !hasCjk && l.W / l.H < 1.8 && l.H > 60) return true;

        if (t.Length == 2 && !hasCjk && t.All(char.IsUpper)) return true;

        if (letterCount <= 1 && t.Length <= 3) return true;

        return false;
    }

    /// <summary>行 -> 段落：y 间距接近 + 左边界对齐 + 字号相近</summary>
    public static List<Para> Merge(IEnumerable<OcrTextLine> lines)
    {
        var sorted = lines.OrderBy(l => l.Y).ThenBy(l => l.X).ToList();
        var paras = new List<Para>();
        Para? cur = null;

        foreach (var l in sorted)
        {
            if (cur == null)
            {
                cur = new Para { Text = l.Text, X = l.X, Y = l.Y, W = l.W, H = l.H };
                cur.Lines.Add(l);
                paras.Add(cur);
                continue;
            }

            double ph = Math.Max(1, cur.H);
            double gap = l.Y - cur.Bottom;
            bool sameSize = l.H / ph is >= 0.7 and <= 1.45;
            bool aligned = Math.Abs(l.X - cur.X) <= Math.Max(8, ph * 0.6);
            bool close = gap >= -ph * 0.4 && gap <= ph * 1.15;

            if (sameSize && aligned && close)
            {
                var prev = cur.Text.TrimEnd();
                var next = l.Text.TrimStart();
                bool needSpace = prev.Length > 0 && next.Length > 0
                                 && Latin.IsMatch(prev[^1].ToString())
                                 && Latin.IsMatch(next[..1]);
                cur.Text = prev + (needSpace ? " " : "") + next;
                double x0 = Math.Min(cur.X, l.X);
                double y0 = Math.Min(cur.Y, l.Y);
                double x1 = Math.Max(cur.Right, l.Right);
                double y1 = Math.Max(cur.Bottom, l.Bottom);
                cur.X = x0; cur.Y = y0; cur.W = x1 - x0; cur.H = y1 - y0;
                cur.Lines.Add(l);
            }
            else
            {
                cur = new Para { Text = l.Text, X = l.X, Y = l.Y, W = l.W, H = l.H };
                cur.Lines.Add(l);
                paras.Add(cur);
            }
        }
        return paras;
    }

    /// <summary>
    /// 是否已经是目标语言（是则跳过翻译）。
    /// 目标是中文时要求汉字占比 ≥70%，避免中英混排被误判成"已是中文"。
    /// </summary>
    public static bool IsTargetLang(string text, string target)
    {
        var t = text.Trim();
        if (t.Length == 0) return true;
        int cjk = Cjk.Matches(t).Count;
        int latin = Letter.Matches(t).Count;
        int total = cjk + latin;
        if (total == 0) return true;

        if (target.StartsWith("zh")) return (double)cjk / total >= 0.70;
        if (target is "ja" or "ko") return false;
        return (double)latin / total >= 0.90;
    }
}
