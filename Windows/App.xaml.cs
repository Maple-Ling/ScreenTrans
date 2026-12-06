using System;
using System.Collections.Generic;
using System.Drawing;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;

namespace ScreenTrans;

public partial class App : Application
{
    public static Settings Config { get; private set; } = new();
    public static HotkeyService? Hotkey { get; private set; }
    public static TrayService? Tray { get; private set; }

    private MainWindow? _main;
    private OverlayWindow? _overlay;
    private SelectionWindow? _selection;
    private bool _busy;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);

        Config = Settings.Load();
        OcrService.Init("zh-Hans");

        Hotkey = new HotkeyService();
        Hotkey.Pressed += () => _ = SelectionThenTranslateAsync();
        ApplyHotkey(Config.HotkeyModifiers, Config.HotkeyKey, silent: true);

        Tray = new TrayService(
            onSettings: ShowSettings,
            onTranslate: () => _ = SelectionThenTranslateAsync(),
            onExit: ExitApp);

        bool silent = Array.Exists(e.Args, a => a.Equals("--tray", StringComparison.OrdinalIgnoreCase));
        var firstRun = !System.IO.File.Exists(
            System.IO.Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                "ScreenTrans", "settings.json"));

        if (!OcrService.Available)
        {
            MessageBox.Show(
                "系统没有可用的 OCR 语言包。\n\n" +
                "请到「设置 → 时间和语言 → 语言和区域」，给中文或英文添加「可选功能 → 光学字符识别」，装完重启本程序。",
                "无界翻译", MessageBoxButton.OK, MessageBoxImage.Warning);
        }

        if (!silent && firstRun) ShowSettings();
    }

    // ------------------------------------------------------------ 热键
    public bool ApplyHotkey(uint mods, uint key, bool silent = false)
    {
        if (Hotkey == null) return false;
        bool ok = Hotkey.Register(mods, key);
        if (!ok && !silent)
        {
            MessageBox.Show(
                $"热键 {HotkeyService.Describe(mods, key)} 注册失败，可能已被其他程序占用。",
                "无界翻译", MessageBoxButton.OK, MessageBoxImage.Warning);
        }
        return ok;
    }

    // ------------------------------------------------------------ 设置窗口
    public void ShowSettings()
    {
        if (_main == null || !_main.IsLoaded)
        {
            _main = new MainWindow();
            _main.Closed += (_, _) => _main = null;
        }
        _main.Show();
        _main.WindowState = WindowState.Normal;
        _main.Activate();
    }

    public void ExitApp()
    {
        CloseAll();
        Hotkey?.Dispose();
        Tray?.Dispose();
        Shutdown();
    }

    // ------------------------------------------------------------ 主流程
    public void TriggerTranslate() => _ = SelectionThenTranslateAsync();

    private async Task SelectionThenTranslateAsync()
    {
        if (_busy) return;
        _busy = true;
        try
        {
            CloseOverlay();

            // 设置窗口若可见先藏起来
            if (_main is { IsVisible: true })
            {
                _main.Hide();
                await Task.Delay(120);
            }

            // 1. 框选
            var area = await ShowSelectionAsync();
            if (area == null) return;

            // 2. 等选框窗口彻底消失、屏幕恢复真实画面
            await Task.Delay(120);

            // 3. 截屏并裁剪到选区
            using var full = ScreenCapture.CapturePrimary();
            var rect = ClampRect(area.Value, full.Width, full.Height);
            if (rect.Width < 8 || rect.Height < 8) return;
            using var crop = full.Clone(rect, full.PixelFormat);

            // 4. OCR（坐标是相对 crop 的）
            var raw = await OcrService.RecognizeAsync(crop, "zh-Hans");
            var lines = raw.Where(l => !TextPipeline.IsNoise(l)).ToList();
            var paras = TextPipeline.Merge(lines);

            // 5. 挑要翻译的
            var todo = paras
                .Where(p => !TextPipeline.IsTargetLang(p.Text, Config.TargetLang))
                .Where(p => p.Text.Trim().Length > 1)
                .ToList();
            if (todo.Count == 0)
            {
                Tray?.ShowBalloon("无界翻译", "没识别到需要翻译的文字（可能已经是目标语言）");
                return;
            }

            // 6. 翻译
            var trans = await Translator.TranslateAsync(
                todo.Select(p => p.Text).ToList(), Config.TargetLang, Config.Provider);
            for (int i = 0; i < todo.Count && i < trans.Count; i++)
                todo[i].Trans = trans[i];

            // 7. 只保留真正翻成功的
            var changed = todo
                .Where(p => !string.IsNullOrWhiteSpace(p.Trans) && p.Trans.Trim() != p.Text.Trim())
                .ToList();
            if (changed.Count == 0)
            {
                Tray?.ShowBalloon("无界翻译", "这段没能翻译，可在设置里换个翻译服务再试");
                return;
            }

            // 8. 先取原文字颜色（此时还没擦除），再就地擦除
            var items = changed
                .Select(p => new RenderItem(p, Inpainter.TextColor(crop, p)))
                .ToList();
            var cleaned = Inpainter.Erase(crop, changed);

            // 9. 显示
            ShowOverlay(cleaned, items, rect);
        }
        catch (Exception ex)
        {
            Log.Error("SelectionThenTranslate", ex);
            Tray?.ShowBalloon("无界翻译", $"翻译失败：{ex.Message}");
        }
        finally
        {
            _busy = false;
            // 图片处理会产生较大临时对象，用完主动回收一次，压低峰值占用
            GC.Collect(2, GCCollectionMode.Optimized, blocking: false);
        }
    }

    private static Rectangle ClampRect(Rectangle r, int w, int h)
    {
        int x = Math.Clamp(r.X, 0, Math.Max(0, w - 1));
        int y = Math.Clamp(r.Y, 0, Math.Max(0, h - 1));
        int rw = Math.Clamp(r.Width, 1, w - x);
        int rh = Math.Clamp(r.Height, 1, h - y);
        return new Rectangle(x, y, rw, rh);
    }

    // ------------------------------------------------------------ 选区窗口
    private Task<Rectangle?> ShowSelectionAsync()
    {
        var tcs = new TaskCompletionSource<Rectangle?>();
        var win = new SelectionWindow();
        win.Selected += r => { tcs.TrySetResult(r); win.Close(); };
        win.Cancelled += () => { tcs.TrySetResult(null); win.Close(); };
        win.Closed += (_, _) => tcs.TrySetResult(null);
        _selection = win;
        win.Show();
        return tcs.Task;
    }

    // ------------------------------------------------------------ 覆盖层
    private void ShowOverlay(Bitmap bg, List<RenderItem> items, Rectangle area)
    {
        Dispatcher.Invoke(() =>
        {
            CloseOverlay();
            _overlay = new OverlayWindow(bg, items, area);
            _overlay.Closed += (_, _) => _overlay = null;
            _overlay.Show();
        });
    }

    private void CloseOverlay()
    {
        try { _overlay?.Close(); } catch { }
        _overlay = null;
    }

    private void CloseAll()
    {
        CloseOverlay();
        try { _selection?.Close(); } catch { }
        _selection = null;
    }
}

public sealed record RenderItem(Para Para, System.Drawing.Color Color);
