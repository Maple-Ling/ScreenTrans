using System;
using System.Drawing;
using System.Windows.Forms;

namespace ScreenTrans;

/// <summary>系统托盘：设置 / 立即翻译 / 退出</summary>
public sealed class TrayService : IDisposable
{
    private readonly NotifyIcon _icon;

    public TrayService(Action onSettings, Action onTranslate, Action onExit)
    {
        var menu = new ContextMenuStrip();
        menu.Items.Add("翻译屏幕", null, (_, _) => onTranslate());
        menu.Items.Add("设置", null, (_, _) => onSettings());
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("退出", null, (_, _) => onExit());

        Icon icon;
        try
        {
            var exe = Environment.ProcessPath;
            icon = exe != null ? Icon.ExtractAssociatedIcon(exe) ?? SystemIcons.Application
                               : SystemIcons.Application;
        }
        catch
        {
            icon = SystemIcons.Application;
        }

        _icon = new NotifyIcon
        {
            Icon = icon,
            Text = "无界翻译",
            Visible = true,
            ContextMenuStrip = menu,
        };
        _icon.DoubleClick += (_, _) => onSettings();
    }

    public void ShowBalloon(string title, string text)
    {
        try
        {
            _icon.BalloonTipTitle = title;
            _icon.BalloonTipText = text;
            _icon.ShowBalloonTip(2500);
        }
        catch
        {
            // 通知失败无所谓
        }
    }

    public void Dispose()
    {
        _icon.Visible = false;
        _icon.Dispose();
    }
}
