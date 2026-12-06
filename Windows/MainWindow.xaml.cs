using System;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using Microsoft.Win32;

namespace ScreenTrans;

public partial class MainWindow : Window
{
    private bool _capturingHotkey;

    public MainWindow()
    {
        InitializeComponent();
        LoadFromConfig();
        SetHint("关闭此窗口后会缩到托盘，热键依然有效");
    }

    // ------------------------------------------------------------ 加载
    private void LoadFromConfig()
    {
        var cfg = App.Config;
        TxtHotkey.Text = HotkeyService.Describe(cfg.HotkeyModifiers, cfg.HotkeyKey);
        SelectByTag(CbProvider, cfg.Provider);
        SelectByTag(CbLang, cfg.TargetLang);
        ChkAutoStart.IsChecked = cfg.AutoStart;
    }

    private static void SelectByTag(ComboBox cb, string tag)
    {
        foreach (var item in cb.Items.OfType<ComboBoxItem>())
        {
            if ((item.Tag as string)?.Equals(tag, StringComparison.OrdinalIgnoreCase) == true)
            {
                cb.SelectedItem = item;
                return;
            }
        }
        if (cb.Items.Count > 0) cb.SelectedIndex = 0;
    }

    private static string SelectedTag(ComboBox cb) =>
        (cb.SelectedItem as ComboBoxItem)?.Tag as string ?? "";

    private void SetHint(string text) => TxtHint.Text = text;

    // ------------------------------------------------------------ 热键
    private void BtnHotkey_Click(object sender, RoutedEventArgs e)
    {
        _capturingHotkey = true;
        BtnHotkey.Content = "按下…";
        SetHint("现在按下新的组合键（必须含 Ctrl / Alt / Shift / Win 之一）");
    }

    private void Window_PreviewKeyDown(object sender, KeyEventArgs e)
    {
        if (!_capturingHotkey) return;
        e.Handled = true;

        var key = e.Key == Key.System ? e.SystemKey : e.Key;
        if (key is Key.LeftCtrl or Key.RightCtrl or Key.LeftAlt or Key.RightAlt
            or Key.LeftShift or Key.RightShift or Key.LWin or Key.RWin)
            return;

        if (key == Key.Escape)
        {
            _capturingHotkey = false;
            BtnHotkey.Content = "修改";
            SetHint("已取消");
            return;
        }

        uint mods = 0;
        if (Keyboard.Modifiers.HasFlag(ModifierKeys.Control)) mods |= HotkeyDefaults.ModControl;
        if (Keyboard.Modifiers.HasFlag(ModifierKeys.Alt)) mods |= HotkeyDefaults.ModAlt;
        if (Keyboard.Modifiers.HasFlag(ModifierKeys.Shift)) mods |= HotkeyDefaults.ModShift;
        if (Keyboard.Modifiers.HasFlag(ModifierKeys.Windows)) mods |= HotkeyDefaults.ModWin;

        if (mods == 0)
        {
            SetHint("必须包含 Ctrl / Alt / Shift / Win 之一，请重按");
            return;
        }

        uint vk = (uint)KeyInterop.VirtualKeyFromKey(key);
        if (vk == 0) return;

        _capturingHotkey = false;
        BtnHotkey.Content = "修改";

        if ((App.Current as App)?.ApplyHotkey(mods, vk) == true)
        {
            App.Config.HotkeyModifiers = mods;
            App.Config.HotkeyKey = vk;
            App.Config.Save();
            TxtHotkey.Text = HotkeyService.Describe(mods, vk);
            SetHint("热键已更新");
        }
        else
        {
            SetHint("这个组合被占用了，换一个试试");
        }
    }

    // ------------------------------------------------------------ 下拉
    private void CbProvider_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        var tag = SelectedTag(CbProvider);
        if (string.IsNullOrEmpty(tag) || tag == App.Config.Provider) return;
        App.Config.Provider = tag;
        App.Config.Save();
    }

    private void CbLang_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        var tag = SelectedTag(CbLang);
        if (string.IsNullOrEmpty(tag) || tag == App.Config.TargetLang) return;
        App.Config.TargetLang = tag;
        App.Config.Save();
    }

    // ------------------------------------------------------------ 自启
    private void ChkAutoStart_Click(object sender, RoutedEventArgs e)
    {
        bool on = ChkAutoStart.IsChecked == true;
        ApplyAutoStart(on);
        App.Config.AutoStart = on;
        App.Config.Save();
        SetHint(on ? "已设为开机启动" : "已取消开机启动");
    }

    private static void ApplyAutoStart(bool on)
    {
        try
        {
            using var key = Registry.CurrentUser.OpenSubKey(
                @"Software\Microsoft\Windows\CurrentVersion\Run", writable: true);
            if (key == null) return;

            if (on)
            {
                var exe = Environment.ProcessPath;
                if (!string.IsNullOrEmpty(exe))
                    key.SetValue("ScreenTrans", $"\"{exe}\" --tray");
            }
            else
            {
                key.DeleteValue("ScreenTrans", throwOnMissingValue: false);
            }
        }
        catch
        {
            // 注册表写失败不影响其他功能
        }
    }

    // ------------------------------------------------------------ 翻译
    private void BtnTranslate_Click(object sender, RoutedEventArgs e)
    {
        (App.Current as App)?.TriggerTranslate();
    }
}
