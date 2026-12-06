using System;
using System.Drawing;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Forms;

namespace ScreenTrans;

/// <summary>
/// 框选界面：全屏压暗，拖拽出的选区保持透明（能看清要翻的内容）。
/// 松开鼠标后把「物理像素」坐标交回给 App。
/// </summary>
public partial class SelectionWindow : Window
{
    public event Action<System.Drawing.Rectangle>? Selected;
    public event Action? Cancelled;

    private readonly double _scale;
    private System.Windows.Point _start;
    private bool _dragging;

    public SelectionWindow()
    {
        InitializeComponent();
        _scale = GetDpiScale();

        Loaded += (_, _) => LayoutFullScreen();
        MouseDown += OnMouseDown;
        MouseMove += OnMouseMove;
        MouseUp += OnMouseUp;
        KeyDown += OnKeyDown;
    }

    private static double GetDpiScale()
    {
        try
        {
            using var g = Graphics.FromHwnd(IntPtr.Zero);
            return g.DpiX / 96.0;
        }
        catch
        {
            return 1.0;
        }
    }

    private void LayoutFullScreen()
    {
        var b = Screen.PrimaryScreen!.Bounds;
        Left = b.Left / _scale;
        Top = b.Top / _scale;
        Width = b.Width / _scale;
        Height = b.Height / _scale;

        UpdateShade(_start, _start);
        Activate();
        Focus();
    }

    private System.Windows.Point Clamp(System.Windows.Point p) => new(
        Math.Clamp(p.X, 0, Math.Max(0, ActualWidth)),
        Math.Clamp(p.Y, 0, Math.Max(0, ActualHeight)));

    // ------------------------------------------------------------ 交互
    private void OnMouseDown(object sender, MouseButtonEventArgs e)
    {
        _start = Clamp(e.GetPosition(this));
        _dragging = true;
        SelectionBorder.Visibility = Visibility.Visible;
        UpdateShade(_start, _start);
    }

    private void OnMouseMove(object sender, System.Windows.Input.MouseEventArgs e)
    {
        if (!_dragging) return;
        UpdateShade(_start, Clamp(e.GetPosition(this)));
    }

    private void OnMouseUp(object sender, MouseButtonEventArgs e)
    {
        if (!_dragging) return;
        _dragging = false;

        var cur = Clamp(e.GetPosition(this));
        double x0 = Math.Min(_start.X, cur.X);
        double y0 = Math.Min(_start.Y, cur.Y);
        double x1 = Math.Max(_start.X, cur.X);
        double y1 = Math.Max(_start.Y, cur.Y);

        if (x1 - x0 < 12 || y1 - y0 < 12)
        {
            Cancelled?.Invoke();
            return;
        }

        // DIP -> 物理像素（截图坐标系）
        var rect = new System.Drawing.Rectangle(
            (int)Math.Round(x0 * _scale),
            (int)Math.Round(y0 * _scale),
            (int)Math.Round((x1 - x0) * _scale),
            (int)Math.Round((y1 - y0) * _scale));

        Selected?.Invoke(rect);
    }

    private void OnKeyDown(object sender, System.Windows.Input.KeyEventArgs e)
    {
        if (e.Key == Key.Escape) Cancelled?.Invoke();
    }

    // ------------------------------------------------------------ 蒙版
    private void UpdateShade(System.Windows.Point a, System.Windows.Point b)
    {
        double w = ActualWidth;
        double h = ActualHeight;
        if (w <= 0 || h <= 0) return;

        double x0 = Math.Min(a.X, b.X);
        double y0 = Math.Min(a.Y, b.Y);
        double x1 = Math.Max(a.X, b.X);
        double y1 = Math.Max(a.Y, b.Y);

        Place(ShadeTop, 0, 0, w, y0);
        Place(ShadeBottom, 0, y1, w, Math.Max(0, h - y1));
        Place(ShadeLeft, 0, y0, x0, Math.Max(0, y1 - y0));
        Place(ShadeRight, x1, y0, Math.Max(0, w - x1), Math.Max(0, y1 - y0));

        Canvas.SetLeft(SelectionBorder, x0);
        Canvas.SetTop(SelectionBorder, y0);
        SelectionBorder.Width = Math.Max(0, x1 - x0);
        SelectionBorder.Height = Math.Max(0, y1 - y0);
    }

    private static void Place(FrameworkElement el, double x, double y, double w, double h)
    {
        Canvas.SetLeft(el, x);
        Canvas.SetTop(el, y);
        el.Width = Math.Max(0, w);
        el.Height = Math.Max(0, h);
    }
}
