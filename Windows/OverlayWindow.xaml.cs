using System;
using System.Collections.Generic;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace ScreenTrans;

/// <summary>
/// 覆盖层：只盖在用户框选的区域上，铺一张「原文已擦除」的截图，
/// 在原位置直接画译文。效果就是选区截图置顶。
///
/// 交互：左键按住可拖动整块，右键关闭，左键单击不关闭，Esc 关闭。
/// </summary>
public partial class OverlayWindow : Window
{
    private readonly System.Drawing.Bitmap _background;
    private readonly List<RenderItem> _items;
    private readonly System.Drawing.Rectangle _area;
    private readonly double _scale;

    public OverlayWindow(System.Drawing.Bitmap background, List<RenderItem> items, System.Drawing.Rectangle area)
    {
        InitializeComponent();
        _background = background;
        _items = items;
        _area = area;
        _scale = GetDpiScale();

        // 位置/尺寸在 Show 之前就定好，避免 Loaded 里再挪导致闪一下或者干脆没显示
        Left = _area.Left / _scale;
        Top = _area.Top / _scale;
        Width = Math.Max(1, _area.Width / _scale);
        Height = Math.Max(1, _area.Height / _scale);

        Loaded += (_, _) => RenderAll();
        Closed += (_, _) => DisposeBg();
        KeyDown += (_, e) =>
        {
            if (e.Key == Key.Escape) Close();
        };
    }

    private void DisposeBg()
    {
        try { _background.Dispose(); } catch { }
    }

    private static double GetDpiScale()
    {
        try
        {
            using var g = System.Drawing.Graphics.FromHwnd(IntPtr.Zero);
            return g.DpiX / 96.0;
        }
        catch
        {
            return 1.0;
        }
    }

    private void RenderAll()
    {
        BgImage.Source = ToBitmapSource(_background);
        BgImage.Width = Width;
        BgImage.Height = Height;
        Canvas.SetLeft(BgImage, 0);
        Canvas.SetTop(BgImage, 0);

        foreach (var item in _items)
        {
            Root.Children.Add(BuildText(item));
        }

        // 不要 Activate()：抢焦点会让覆盖层失去“纯展示”语义
    }

    /// <summary>把一段译文画在原段落的位置上，字号跟随原文单行高度，超长自动缩字</summary>
    private FrameworkElement BuildText(RenderItem item)
    {
        var p = item.Para;

        // 关键：字号按「单行高」算，不是整段高（多行段落会变成巨型字）
        double lineH = p.Lines.Count > 0
            ? p.Lines.Select(l => l.H).OrderBy(v => v).ElementAt(p.Lines.Count / 2)
            : p.H;
        if (lineH <= 0) lineH = Math.Max(8, p.H);

        double availW = Math.Max(8, p.W / _scale);
        double availH = Math.Max(8, p.H / _scale);
        // FontScale 是设置里的字号缩放（默认 0.92，因为 OCR 包围盒比字形本身高一点）
        double fontScale = Math.Clamp(App.Config.FontScale, 0.5, 1.2);
        double fontSize = Math.Clamp(lineH * fontScale / _scale, 6, availH);
        fontSize = ShrinkToFit(item.Para.Trans, availW, availH, fontSize);

        var tb = new TextBlock
        {
            Text = p.Trans,
            Foreground = new SolidColorBrush(
                Color.FromRgb(item.Color.R, item.Color.G, item.Color.B)),
            FontFamily = new FontFamily("Segoe UI, Microsoft YaHei UI, Microsoft YaHei, SimSun"),
            FontSize = fontSize,
            TextWrapping = TextWrapping.Wrap,
            TextTrimming = TextTrimming.None,
            IsHitTestVisible = false,
        };

        // 用 Border 做区域裁剪，译文不会画到段落框外面去
        var host = new Border
        {
            Child = tb,
            Width = availW,
            Height = availH,
            ClipToBounds = true,
            IsHitTestVisible = false,
            Background = null,
        };
        Canvas.SetLeft(host, p.X / _scale);
        Canvas.SetTop(host, p.Y / _scale);
        return host;
    }

    /// <summary>估算译文需要的行高，放不下就等比缩字号</summary>
    private static double ShrinkToFit(string text, double width, double height, double fontSize)
    {
        if (string.IsNullOrEmpty(text)) return fontSize;

        double units = 0;
        foreach (var c in text)
            units += IsWide(c) ? 1.0 : 0.55;
        if (units <= 0) return fontSize;

        double perLine = Math.Max(1.0, width / fontSize);   // 每行可容纳的「宽字符」数
        double lines = Math.Ceiling(units / perLine);
        double need = lines * fontSize * 1.35;              // 行距按 1.35

        if (need <= height) return fontSize;
        return Math.Max(6, fontSize * (height / need));
    }

    private static bool IsWide(char c) =>
        c >= 0x1100 && (
            c <= 0x115F ||
            (c >= 0x2E80 && c <= 0xA4CF) ||
            (c >= 0xAC00 && c <= 0xD7A3) ||
            (c >= 0xF900 && c <= 0xFAFF) ||
            (c >= 0xFE30 && c <= 0xFE6F) ||
            (c >= 0xFF00 && c <= 0xFF60) ||
            (c >= 0xFFE0 && c <= 0xFFE6));

    private static BitmapSource ToBitmapSource(System.Drawing.Bitmap bmp)
    {
        // 直接用位图数据构造，避免 PNG 编解码（省内存也快得多）
        using var ms = new MemoryStream();
        bmp.Save(ms, ImageFormat.Bmp);
        ms.Position = 0;
        var img = new BitmapImage();
        img.BeginInit();
        img.CacheOption = BitmapCacheOption.OnLoad;
        img.StreamSource = ms;
        img.EndInit();
        img.Freeze();
        return img;
    }

    // ------------------------------------------------------------ 交互
    // 不用 DragMove()：它会阻塞消息循环，单击时窗口会短暂不重绘（译文“消失”）。
    // 改成自己跟踪鼠标位置改 Left/Top，单击不移动也不闪烁。

    [System.Runtime.InteropServices.StructLayout(System.Runtime.InteropServices.LayoutKind.Sequential)]
    private struct POINT { public int X, Y; }

    [System.Runtime.InteropServices.DllImport("user32.dll")]
    private static extern bool GetCursorPos(out POINT p);

    private bool _dragging;
    private POINT _dragCursor;
    private double _dragLeft, _dragTop;

    /// <summary>左键按住开始拖动（单击不移动、也不关闭）</summary>
    protected override void OnMouseLeftButtonDown(MouseButtonEventArgs e)
    {
        base.OnMouseLeftButtonDown(e);
        e.Handled = true;

        if (!GetCursorPos(out _dragCursor)) return;
        _dragLeft = Left;
        _dragTop = Top;
        _dragging = true;
        CaptureMouse();
    }

    protected override void OnMouseMove(MouseEventArgs e)
    {
        base.OnMouseMove(e);
        if (!_dragging) return;
        if (!GetCursorPos(out var cur)) return;

        Left = _dragLeft + (cur.X - _dragCursor.X) / _scale;
        Top = _dragTop + (cur.Y - _dragCursor.Y) / _scale;
    }

    protected override void OnMouseLeftButtonUp(MouseButtonEventArgs e)
    {
        base.OnMouseLeftButtonUp(e);
        e.Handled = true;
        if (!_dragging) return;
        _dragging = false;
        ReleaseMouseCapture();
    }

    /// <summary>右键关闭：必须在 UP 阶段关闭，并把消息吃掉，否则右键会漏给桌面/下层窗口</summary>
    protected override void OnMouseRightButtonDown(MouseButtonEventArgs e)
    {
        base.OnMouseRightButtonDown(e);
        e.Handled = true;
        Mouse.Capture(this);
    }

    protected override void OnMouseRightButtonUp(MouseButtonEventArgs e)
    {
        base.OnMouseRightButtonUp(e);
        e.Handled = true;
        Mouse.Capture(null);
        // 等这轮鼠标消息处理完再关，避免窗口一消失右键就透传到底部弹出菜单
        Dispatcher.BeginInvoke(new Action(Close),
            System.Windows.Threading.DispatcherPriority.Background);
    }
}
