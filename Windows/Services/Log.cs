using System;
using System.IO;

namespace ScreenTrans;

/// <summary>
/// 极简日志：%APPDATA%\ScreenTrans\log.txt
/// 只在关键节点与异常处写入，超过 512KB 自动截断重来。
/// </summary>
public static class Log
{
    private static readonly object Gate = new();

    public static string DirPath =>
        Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "ScreenTrans");

    private static string Dir => DirPath;

    public static string FilePath => Path.Combine(Dir, "log.txt");

    public static void Write(string msg)
    {
        try
        {
            lock (Gate)
            {
                Directory.CreateDirectory(Dir);
                var fi = new FileInfo(FilePath);
                if (fi.Exists && fi.Length > 512 * 1024) fi.Delete();
                File.AppendAllText(FilePath, $"{DateTime.Now:HH:mm:ss.fff}  {msg}\r\n");
            }
        }
        catch
        {
            // 日志失败绝不能影响主流程
        }
    }

    public static void Error(string where, Exception ex) =>
        Write($"[ERR] {where}: {ex.GetType().Name}: {ex.Message}\r\n{ex.StackTrace}");
}
