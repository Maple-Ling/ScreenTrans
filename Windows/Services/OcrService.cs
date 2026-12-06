using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Threading.Tasks;
using Windows.Globalization;
using Windows.Graphics.Imaging;
using Windows.Media.Ocr;
using Windows.Storage.Streams;

namespace ScreenTrans;

/// <summary>一行识别结果，坐标是相对输入图像的像素</summary>
public sealed record OcrTextLine(string Text, double X, double Y, double W, double H)
{
    public double Bottom => Y + H;
    public double Right => X + W;
}

/// <summary>
/// Windows 自带 OCR（Windows.Media.Ocr）。
/// 免费、离线、零模型体积 —— 这是 Win 端相比 Android 的最大优势。
/// 需要系统装有对应语言的 OCR 语言包（Win10/11 中文简体和英文一般自带）。
/// </summary>
public static class OcrService
{
    private static OcrEngine? _engine;
    private static string _engineLang = "";

    public static bool Available => _engine != null;

    public static void Init(string langTag = "zh-Hans")
    {
        if (_engine != null && _engineLang == langTag) return;
        try
        {
            _engine = OcrEngine.TryCreateFromLanguage(new Language(langTag))
                   ?? OcrEngine.TryCreateFromUserProfileLanguages();
            _engineLang = langTag;
        }
        catch
        {
            _engine = OcrEngine.TryCreateFromUserProfileLanguages();
        }
    }

    public static async Task<List<OcrTextLine>> RecognizeAsync(Bitmap bmp, string langTag = "zh-Hans")
    {
        if (_engine == null) Init(langTag);
        if (_engine == null) throw new InvalidOperationException("系统没有可用的 OCR 语言包");

        // Bitmap -> SoftwareBitmap（走内存流，避免依赖 AsRandomAccessStream 扩展）
        byte[] bytes;
        using (var ms = new MemoryStream())
        {
            bmp.Save(ms, ImageFormat.Bmp);   // BMP 无压缩，比 PNG 快一个数量级
            bytes = ms.ToArray();
        }

        var ras = new InMemoryRandomAccessStream();
        var writer = new DataWriter(ras);
        writer.WriteBytes(bytes);
        await writer.StoreAsync();
        writer.DetachStream();
        ras.Seek(0);

        var decoder = await BitmapDecoder.CreateAsync(ras);
        using var sb = await decoder.GetSoftwareBitmapAsync();
        var result = await _engine.RecognizeAsync(sb);

        var list = new List<OcrTextLine>();
        foreach (var line in result.Lines)
        {
            // OcrLine 本身没有 BoundingRect，用所有 word 的包围盒求并集
            double l = double.MaxValue, t = double.MaxValue, r = double.MinValue, b = double.MinValue;
            foreach (var w in line.Words)
            {
                var br = w.BoundingRect;
                if (br.Width <= 0 || br.Height <= 0) continue;
                l = Math.Min(l, br.X);
                t = Math.Min(t, br.Y);
                r = Math.Max(r, br.X + br.Width);
                b = Math.Max(b, br.Y + br.Height);
            }
            if (l == double.MaxValue) continue;
            list.Add(new OcrTextLine(line.Text, l, t, r - l, b - t));
        }
        return list;
    }
}
