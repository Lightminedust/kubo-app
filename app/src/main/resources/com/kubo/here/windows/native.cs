using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Text;
using Microsoft.Win32.SafeHandles;

/// <summary>What Windows tells at once when it is asked itself, and in half a second through its management tools. It only reads.</summary>
public static class KuboNative {
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern SafeFileHandle CreateFile(string name, uint access, uint share, IntPtr rights, uint how, uint flags, IntPtr like);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool DeviceIoControl(SafeFileHandle disk, uint code, byte[] given, int size, byte[] said, int most, out int got, IntPtr none);
    [DllImport("ntdll.dll")]
    static extern int NtQuerySystemInformation(int what, IntPtr said, int most, out int needed);
    [DllImport("kernel32.dll")]
    static extern IntPtr OpenProcess(uint access, bool inherit, int id);
    [DllImport("kernel32.dll")]
    static extern bool CloseHandle(IntPtr one);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode)]
    static extern bool QueryFullProcessImageName(IntPtr process, int form, StringBuilder name, ref int size);
    [DllImport("advapi32.dll")]
    static extern bool OpenProcessToken(IntPtr process, uint access, out IntPtr token);
    [DllImport("advapi32.dll")]
    static extern bool GetTokenInformation(IntPtr token, int what, IntPtr said, int most, out int needed);
    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern IntPtr OpenSCManager(string machine, string database, uint access);
    [DllImport("advapi32.dll")]
    static extern bool CloseServiceHandle(IntPtr one);
    [DllImport("advapi32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool EnumServicesStatusEx(IntPtr manager, int level, int kinds, int states, IntPtr said, int most, out int needed, out int count, ref int next, string group);

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
    struct Start {
        public int size; public uint how; public IntPtr window; public string verb; public string file; public string given; public string folder;
        public int show; public IntPtr instance; public IntPtr list; public string kind; public IntPtr key; public uint hot; public IntPtr icon; public IntPtr process;
    }
    [DllImport("shell32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern bool ShellExecuteEx(ref Start what);
    [DllImport("user32.dll")]
    static extern IntPtr GetForegroundWindow();

    /// <summary>Starts a program as the administrator, without a window. Windows asks first, over the window that is in use.</summary>
    public static string Rise(string file, string given) {
        var what = new Start { how = 0x400, window = GetForegroundWindow(), verb = "runas", file = file, given = given };
        what.size = Marshal.SizeOf(what);
        if (ShellExecuteEx(ref what)) return "";
        int why = Marshal.GetLastWin32Error();
        return why == 1223 ? "refused" : new System.ComponentModel.Win32Exception(why).Message;
    }

    static readonly Dictionary<string, string> Users = new Dictionary<string, string>();
    static readonly Dictionary<long, string> Known = new Dictionary<long, string>();

    static string Text(string said) {
        return said == null ? "" : said.Replace('\t', ' ').Replace('\r', ' ').Replace('\n', ' ');
    }

    /// <summary>The processes: number, parent, name, when it started, memory, room asked for, time worked, session, threads, program and whose it is.</summary>
    public static string Processes() {
        if (IntPtr.Size != 8) return null;
        int size = 1 << 20, needed;
        IntPtr said = Marshal.AllocHGlobal(size);
        try {
            while (NtQuerySystemInformation(5, said, size, out needed) != 0) {
                if (size > 1 << 27) return null;
                Marshal.FreeHGlobal(said);
                size = Math.Max(size * 2, needed + (1 << 16));
                said = Marshal.AllocHGlobal(size);
            }
            var all = new StringBuilder();
            var seen = new Dictionary<long, string>();
            for (IntPtr at = said; ; ) {
                long id = Marshal.ReadInt64(at, 80);
                if (id != 0) {
                    int length = Marshal.ReadInt16(at, 56);
                    IntPtr word = Marshal.ReadIntPtr(at, 64);
                    string name = length > 0 && word != IntPtr.Zero ? Marshal.PtrToStringUni(word, length / 2) : id == 4 ? "System" : "";
                    long born = Marshal.ReadInt64(at, 32);
                    long key = born ^ (id << 48);
                    string more;
                    if (!Known.TryGetValue(key, out more)) more = Look((int) id);
                    seen[key] = more;
                    all.Append(id).Append('\t').Append(Marshal.ReadInt64(at, 88)).Append('\t').Append(Text(name)).Append('\t')
                        .Append(born == 0 ? 0 : born / 10000 - 11644473600000L).Append('\t').Append(Marshal.ReadInt64(at, 144)).Append('\t').Append(Marshal.ReadInt64(at, 120))
                        .Append('\t').Append(Marshal.ReadInt64(at, 40) + Marshal.ReadInt64(at, 48)).Append('\t').Append(Marshal.ReadInt32(at, 100)).Append('\t')
                        .Append(Marshal.ReadInt32(at, 4)).Append('\t').Append(Text(more)).Append('\n');
                }
                int next = Marshal.ReadInt32(at);
                if (next == 0) break;
                at = new IntPtr(at.ToInt64() + next);
            }
            Known.Clear();
            foreach (var one in seen) Known[one.Key] = one.Value;
            return all.ToString().Replace('\u0001', '\t');
        } finally { Marshal.FreeHGlobal(said); }
    }

    static string Look(int id) {
        IntPtr process = OpenProcess(0x1000, false, id);
        if (process == IntPtr.Zero) return "\u0001";
        try {
            var path = new StringBuilder(1024);
            int size = path.Capacity;
            return (QueryFullProcessImageName(process, 0, path, ref size) ? path.ToString() : "") + "\u0001" + Whose(process);
        } finally { CloseHandle(process); }
    }

    static string Whose(IntPtr process) {
        IntPtr token;
        if (!OpenProcessToken(process, 8, out token)) return "";
        IntPtr said = Marshal.AllocHGlobal(256);
        try {
            int needed;
            if (!GetTokenInformation(token, 1, said, 256, out needed)) return "";
            var id = new SecurityIdentifier(Marshal.ReadIntPtr(said));
            string name;
            if (!Users.TryGetValue(id.Value, out name)) {
                // The accounts of Windows itself have a name in each language.
                switch (id.Value) {
                    case "S-1-5-18": name = "NT \\SYSTEM"; break;
                    case "S-1-5-19": name = "NT \\LocalService"; break;
                    case "S-1-5-20": name = "NT \\NetworkService"; break;
                    default: try { name = id.Translate(typeof(NTAccount)).Value; } catch (Exception) { name = id.Value; } break;
                }
                Users[id.Value] = name;
            }
            return name;
        } finally { Marshal.FreeHGlobal(said); CloseHandle(token); }
    }

    /// <summary>The services: name, name in words, state, process, last exit code and kind.</summary>
    public static string Services() {
        IntPtr manager = OpenSCManager(null, null, 4);
        if (manager == IntPtr.Zero) return null;
        IntPtr said = IntPtr.Zero;
        try {
            int needed, count, next = 0;
            EnumServicesStatusEx(manager, 0, 0x30, 3, IntPtr.Zero, 0, out needed, out count, ref next, null);
            var all = new StringBuilder();
            int size = needed + (1 << 16);
            said = Marshal.AllocHGlobal(size);
            next = 0;
            for (bool whole = false; !whole; ) {
                whole = EnumServicesStatusEx(manager, 0, 0x30, 3, said, size, out needed, out count, ref next, null);
                if (!whole && Marshal.GetLastWin32Error() != 234) return null;
                for (int i = 0; i < count; i++) {
                    IntPtr at = new IntPtr(said.ToInt64() + i * (2 * IntPtr.Size + 40));
                    int rest = 2 * IntPtr.Size;
                    all.Append(Marshal.PtrToStringUni(Marshal.ReadIntPtr(at))).Append('\t').Append(Text(Marshal.PtrToStringUni(Marshal.ReadIntPtr(at, IntPtr.Size))))
                        .Append('\t').Append(Marshal.ReadInt32(at, rest + 4)).Append('\t').Append(Marshal.ReadInt32(at, rest + 28)).Append('\t')
                        .Append((uint) Marshal.ReadInt32(at, rest + 12)).Append('\t').Append(Marshal.ReadInt32(at, rest)).Append('\n');
                }
            }
            return all.ToString();
        } finally { if (said != IntPtr.Zero) Marshal.FreeHGlobal(said); CloseServiceHandle(manager); }
    }

    /// <summary>What went through a disk, and how hot it is: asked of the disk itself, without any right on what it holds.</summary>
    public static string Drive(int number) {
        using (var disk = CreateFile("\\\\.\\PhysicalDrive" + number, 0, 3, IntPtr.Zero, 3, 0, IntPtr.Zero)) {
            if (disk.IsInvalid) return null;
            var said = new byte[1024];
            int got;
            var all = new StringBuilder().Append(number);
            bool told = DeviceIoControl(disk, 0x70020, null, 0, said, said.Length, out got, IntPtr.Zero) && got >= 64;
            for (int i = 0; i < 5; i++) all.Append('\t').Append(told ? BitConverter.ToInt64(said, i * 8) : -1);
            all.Append('\t').Append(told ? BitConverter.ToUInt32(said, 40) : 0).Append('\t').Append(told ? BitConverter.ToUInt32(said, 44) : 0);
            all.Append('\t').Append(told ? BitConverter.ToInt64(said, 56) : 0);
            var asked = new byte[12];
            asked[0] = 52;
            bool warm = DeviceIoControl(disk, 0x2D1400, asked, asked.Length, said, said.Length, out got, IntPtr.Zero) && got >= 28 && said[12] > 0;
            all.Append('\t').Append(warm ? BitConverter.ToInt16(said, 26).ToString() : "").Append('\t').Append(warm ? BitConverter.ToInt16(said, 8).ToString() : "")
                .Append('\t').Append(warm ? BitConverter.ToInt16(said, 10).ToString() : "");
            return all.ToString();
        }
    }
}
