using System.Drawing;
using System.Drawing.Imaging;
using System.Windows.Forms;

namespace ScreenTrans;

/// <summary>GDI 截屏。不需要任何授权，比 Android 的 MediaProjection 干净得多。</summary>
public static class ScreenCapture
{
    /// <summary>截取整个虚拟桌面（支持多显示器）</summary>
    public static Bitmap CaptureAll()
    {
        var b = SystemInformation.VirtualScreen;
        var bmp = new Bitmap(b.Width, b.Height, PixelFormat.Format32bppArgb);
        using var g = Graphics.FromImage(bmp);
        g.CopyFromScreen(b.Left, b.Top, 0, 0, b.Size, CopyPixelOperation.SourceCopy);
        return bmp;
    }

    /// <summary>截取主显示器</summary>
    public static Bitmap CapturePrimary()
    {
        var b = Screen.PrimaryScreen!.Bounds;
        var bmp = new Bitmap(b.Width, b.Height, PixelFormat.Format32bppArgb);
        using var g = Graphics.FromImage(bmp);
        g.CopyFromScreen(b.Left, b.Top, 0, 0, b.Size, CopyPixelOperation.SourceCopy);
        return bmp;
    }

    public static (int X, int Y, int W, int H) VirtualBounds()
    {
        var b = SystemInformation.VirtualScreen;
        return (b.Left, b.Top, b.Width, b.Height);
    }
}
