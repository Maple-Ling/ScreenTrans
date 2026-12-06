using System;
using System.IO;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace ScreenTrans;

/// <summary>设置持久化，存 %APPDATA%\ScreenTrans\settings.json</summary>
public sealed class Settings
{
    /// <summary>翻译服务：edge / google / mymemory</summary>
    public string Provider { get; set; } = "edge";

    /// <summary>目标语言（BCP-47）</summary>
    public string TargetLang { get; set; } = "zh-Hans";

    /// <summary>热键：修饰符 + 虚拟键</summary>
    public uint HotkeyModifiers { get; set; } = HotkeyDefaults.ModControl | HotkeyDefaults.ModAlt;
    public uint HotkeyKey { get; set; } = 0x54; // T

    /// <summary>开机自启</summary>
    public bool AutoStart { get; set; }

    /// <summary>翻译模式：full 全屏 / selection 选框</summary>
    public string Mode { get; set; } = "full";

    /// <summary>擦除后写入的字号缩放（调试用）</summary>
    public float FontScale { get; set; } = 0.92f;

    [JsonIgnore]
    private static string Dir =>
        Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "ScreenTrans");

    [JsonIgnore]
    private static string FilePath => Path.Combine(Dir, "settings.json");

    private static readonly JsonSerializerOptions JsonOpt = new()
    {
        WriteIndented = true,
        Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
    };

    public static Settings Load()
    {
        try
        {
            if (File.Exists(FilePath))
            {
                var json = File.ReadAllText(FilePath);
                return JsonSerializer.Deserialize<Settings>(json) ?? new Settings();
            }
        }
        catch
        {
            // 配置坏了就用默认值，不要让程序起不来
        }
        return new Settings();
    }

    public void Save()
    {
        try
        {
            Directory.CreateDirectory(Dir);
            File.WriteAllText(FilePath, JsonSerializer.Serialize(this, JsonOpt));
        }
        catch
        {
            // 保存失败不影响使用
        }
    }
}

public static class HotkeyDefaults
{
    public const uint ModAlt = 0x0001;
    public const uint ModControl = 0x0002;
    public const uint ModShift = 0x0004;
    public const uint ModWin = 0x0008;
}
