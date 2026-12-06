using System;
using System.Collections.Generic;
using System.Linq;
using System.Drawing;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;

namespace ScreenTrans;

/// <summary>
/// 文字擦除：把要翻译的区域用「外围一圈像素的中位色」整块填掉，
/// 得到"没有原文、其余完全没变"的底图。
/// 与 Android 版 Inpainter.kt 算法完全一致。
/// </summary>
public static class Inpainter
{
    public static Bitmap Erase(Bitmap src, IReadOnlyList<Para> paras)
    {
        if (paras.Count == 0) return src;

        var bmp = src;   // 就地修改，避免再复制一整张位图
        var rect = new Rectangle(0, 0, bmp.Width, bmp.Height);
        var data = bmp.LockBits(rect, ImageLockMode.ReadWrite, PixelFormat.Format32bppArgb);
        try
        {
            int stride = data.Stride;
            int bytes = stride * bmp.Height;
            var buf = new byte[bytes];
            Marshal.Copy(data.Scan0, buf, 0, bytes);

            foreach (var p in paras)
            {
                // 按「行」擦，不按整段擦：多行段落整块填色会糊成一大块色斑
                if (p.Lines.Count == 0)
                {
                    EraseBox(buf, stride, bmp.Width, bmp.Height, p.X, p.Y, p.W, p.H);
                    continue;
                }
                foreach (var l in p.Lines)
                    EraseBox(buf, stride, bmp.Width, bmp.Height, l.X, l.Y, l.W, l.H);
            }

            Marshal.Copy(buf, 0, data.Scan0, bytes);
        }
        finally
        {
            bmp.UnlockBits(data);
        }
        return bmp;
    }

    /// <summary>把一个矩形区域用其外围一圈像素的中位色填满</summary>
    private static void EraseBox(
        byte[] buf, int stride, int width, int height,
        double fx, double fy, double fw, double fh)
    {
        int padX = 3;
        int padY = Math.Clamp((int)(fh * 0.18), 3, 10);

        int l = Math.Clamp((int)Math.Floor(fx) - padX, 0, width - 1);
        int r = Math.Clamp((int)Math.Ceiling(fx + fw) + padX, 0, width - 1);
        int t = Math.Clamp((int)Math.Floor(fy) - padY, 0, height - 1);
        int b = Math.Clamp((int)Math.Ceiling(fy + fh) + padY, 0, height - 1);

        if (r - l < 4 || b - t < 4) return;

        GetBorderMedian(buf, stride, width, height, l, t, r, b,
                        out byte br, out byte bg, out byte bb);

        for (int y = t; y < b; y++)
        {
            int row = y * stride;
            for (int x = l; x < r; x++)
            {
                int i = row + x * 4;
                buf[i] = bb;
                buf[i + 1] = bg;
                buf[i + 2] = br;
                buf[i + 3] = 255;
            }
        }
    }

    /// <summary>取框外围一圈像素的分通道中位数（即背景色）</summary>
    private static void GetBorderMedian(
        byte[] buf, int stride, int w, int h,
        int l, int t, int r, int b,
        out byte mr, out byte mg, out byte mb)
    {
        var rs = new List<byte>(512);
        var gs = new List<byte>(512);
        var bs = new List<byte>(512);

        void Add(int x, int y)
        {
            if (x < 0 || x >= w || y < 0 || y >= h) return;
            int i = y * stride + x * 4;
            bs.Add(buf[i]);
            gs.Add(buf[i + 1]);
            rs.Add(buf[i + 2]);
        }

        for (int x = l; x <= r; x++) { Add(x, t - 1); Add(x, b + 1); }
        for (int y = t; y <= b; y++) { Add(l - 1, y); Add(r + 1, y); }

        if (rs.Count == 0)
        {
            int i = t * stride + l * 4;
            bs.Add(buf[i]); gs.Add(buf[i + 1]); rs.Add(buf[i + 2]);
        }

        rs.Sort(); gs.Sort(); bs.Sort();
        int mid = rs.Count / 2;
        mr = rs[mid]; mg = gs[mid]; mb = bs[mid];
    }

    /// <summary>
    /// 取原文字颜色（框内与背景反差最大的那部分像素的平均色），
    /// 让译文颜色和原文字一致。
    /// </summary>
    public static Color TextColor(Bitmap bmp, Para p)
    {
        int l = Math.Clamp((int)p.X, 0, bmp.Width - 1);
        int t = Math.Clamp((int)p.Y, 0, bmp.Height - 1);
        int w = Math.Min((int)p.W, bmp.Width - l);
        int h = Math.Min((int)p.H, bmp.Height - t);
        if (w <= 0 || h <= 0) return Color.Black;

        var data = bmp.LockBits(new Rectangle(l, t, w, h),
                                ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
        byte[] buf;
        int stride;
        try
        {
            stride = data.Stride;
            buf = new byte[stride * h];
            Marshal.Copy(data.Scan0, buf, 0, buf.Length);
        }
        finally
        {
            bmp.UnlockBits(data);
        }

        var lums = new List<int>(w * h);
        for (int y = t; y < t + h; y++)
            for (int x = 0; x < w; x++)
            {
                int i = (y - t) * stride + x * 4;
                int b0 = buf[i], g0 = buf[i + 1], r0 = buf[i + 2];
                lums.Add((r0 * 299 + g0 * 587 + b0 * 114) / 1000);
            }
        if (lums.Count == 0) return Color.Black;

        var sortedLum = new List<int>(lums);
        sortedLum.Sort();
        int bgLum = sortedLum[sortedLum.Count / 2];

        var idx = Enumerable.Range(0, lums.Count)
            .OrderByDescending(i => Math.Abs(lums[i] - bgLum))
            .Take(Math.Max(1, (int)(lums.Count * 0.12)))
            .ToList();

        long sr = 0, sg = 0, sb = 0;
        foreach (var k in idx)
        {
            int i = (k / w) * stride + (k % w) * 4;
            sb += buf[i]; sg += buf[i + 1]; sr += buf[i + 2];
        }
        int n = idx.Count;
        var color = Color.FromArgb((int)(sr / n), (int)(sg / n), (int)(sb / n));

        int lum = (color.R * 299 + color.G * 587 + color.B * 114) / 1000;
        if (Math.Abs(lum - bgLum) < 60)
            color = bgLum > 140 ? Color.Black : Color.White;

        return color;
    }
}
