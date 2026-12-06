using System;
using System.Runtime.InteropServices;
using System.Windows.Interop;

namespace ScreenTrans;

/// <summary>全局热键（RegisterHotKey）。用独立隐藏窗口收 WM_HOTKEY，不受主窗口显示状态影响。</summary>
public sealed class HotkeyService : IDisposable
{
    private const int WM_HOTKEY = 0x0312;
    private const int HotkeyId = 0x53_54; // 'ST'

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool RegisterHotKey(IntPtr hWnd, int id, uint fsModifiers, uint vk);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool UnregisterHotKey(IntPtr hWnd, int id);

    private HwndSource? _source;
    private bool _registered;

    public event Action? Pressed;

    /// <summary>注册热键；失败一般是因为组合已被别的程序占用</summary>
    public bool Register(uint modifiers, uint key)
    {
        EnsureWindow();
        Unregister();

        if (_source == null) return false;
        _registered = RegisterHotKey(_source.Handle, HotkeyId, modifiers, key);
        return _registered;
    }

    public void Unregister()
    {
        if (_registered && _source != null)
        {
            UnregisterHotKey(_source.Handle, HotkeyId);
            _registered = false;
        }
    }

    private void EnsureWindow()
    {
        if (_source != null) return;
        var p = new HwndSourceParameters("ScreenTransHotkeyHost")
        {
            Width = 0,
            Height = 0,
            PositionX = 0,
            PositionY = 0,
            WindowStyle = 0,
        };
        _source = new HwndSource(p);
        _source.AddHook(WndProc);
    }

    private IntPtr WndProc(IntPtr hwnd, int msg, IntPtr wParam, IntPtr lParam, ref bool handled)
    {
        if (msg == WM_HOTKEY && wParam.ToInt32() == HotkeyId)
        {
            Pressed?.Invoke();
            handled = true;
        }
        return IntPtr.Zero;
    }

    public void Dispose()
    {
        Unregister();
        _source?.Dispose();
        _source = null;
    }

    // ------------------------------------------------------------ 显示辅助
    public static string Describe(uint modifiers, uint key)
    {
        var parts = new System.Collections.Generic.List<string>();
        if ((modifiers & HotkeyDefaults.ModControl) != 0) parts.Add("Ctrl");
        if ((modifiers & HotkeyDefaults.ModAlt) != 0) parts.Add("Alt");
        if ((modifiers & HotkeyDefaults.ModShift) != 0) parts.Add("Shift");
        if ((modifiers & HotkeyDefaults.ModWin) != 0) parts.Add("Win");
        parts.Add(KeyName(key));
        return string.Join(" + ", parts);
    }

    private static string KeyName(uint vk) => vk switch
    {
        >= 0x41 and <= 0x5A => ((char)vk).ToString(),
        >= 0x30 and <= 0x39 => ((char)vk).ToString(),
        0x70 => "F1", 0x71 => "F2", 0x72 => "F3", 0x73 => "F4",
        0x74 => "F5", 0x75 => "F6", 0x76 => "F7", 0x77 => "F8",
        0x78 => "F9", 0x79 => "F10", 0x7A => "F11", 0x7B => "F12",
        0x20 => "Space", 0x0D => "Enter", 0x1B => "Esc",
        0x25 => "←", 0x26 => "↑", 0x27 => "→", 0x28 => "↓",
        _ => $"0x{vk:X2}",
    };
}
