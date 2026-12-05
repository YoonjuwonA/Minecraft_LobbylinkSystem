// 진입점: 인자가 없으면 화면(GUI), 있으면 명령줄(CLI — 테스트 · 자동화용)
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;

namespace LobbyLinkInstaller
{
	static class Program
	{
		// 서버가 설치 프로그램을 내려줄 때 이 문자열을 사이트 주소로 바꿔 넣어요 (길이는 그대로). 바꾸지 않은 채면 '~' 만 남아 있어요.
		// ※ 이 줄의 글자 수(8 + 160)를 바꾸면 server.js 의 INSTALLER_URL_MARK 도 같이 바꿔야 해요.
		static readonly string UrlMark = "@@LURL@@~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~";

		static string Embedded()
		{
			string s = UrlMark;
			if (!s.StartsWith("@@LURL@@", StringComparison.Ordinal)) return "";
			string r = s.Substring(8).Trim();
			return r.Replace("~", "").Length == 0 ? "" : r;
		}

		[DllImport("kernel32.dll")] static extern bool AttachConsole(int pid);

		[STAThread]
		static int Main(string[] args)
		{
			string server = null, logFile = null, key = "", install = null, uninstall = null, download = null, dir = null;
			bool list = false, all = false, noUrl = false, printServer = false, cli = false;
			for (int i = 0; i < args.Length; i++)
			{
				string a = args[i]; string next = i + 1 < args.Length ? args[i + 1] : null;
				switch (a)
				{
					case "--server": server = next; i++; break;
					case "--log": logFile = next; i++; cli = true; break;
					case "--key": key = next ?? ""; i++; break;
					case "--list": list = true; cli = true; break;
					case "--all": all = true; break;
					case "--install": install = next; i++; cli = true; break;
					case "--uninstall": uninstall = next; i++; cli = true; break;
					case "--download": download = next; i++; cli = true; break;
					case "--dir": dir = next; i++; break;
					case "--no-url": noUrl = true; break;
					case "--print-server": printServer = true; cli = true; break;
				}
			}
			string url = !string.IsNullOrEmpty(server) ? server : (Embedded().Length > 0 ? Embedded() : Settings.LoadServer());

			if (!cli)
			{
				Application.EnableVisualStyles();
				Application.SetCompatibleTextRenderingDefault(false);
				Application.Run(new MainForm(url));
				return 0;
			}

			// ---- 명령줄
			AttachConsole(-1);
			StreamWriter lw = null;
			if (logFile != null) lw = new StreamWriter(logFile, false, new UTF8Encoding(false)) { AutoFlush = true };
			Action<string> say = delegate (string s) { try { Console.WriteLine(s); } catch (Exception) { } if (lw != null) lw.WriteLine(s); };
			Core.Log = say; Detector.Log = say;
			int code = 0;
			try
			{
				if (printServer) { say("embedded=[" + Embedded() + "] resolved=[" + url + "]"); return 0; }
				Manifest man = null;
				if (!string.IsNullOrEmpty(url))
				{
					try { man = Manifest.Load(url); say("manifest: " + man.Base + " v" + man.Version + " 지원=" + man.Supported()); }
					catch (Exception e) { say("manifest 실패: " + Net.Describe(e)); }
				}
				if (download != null) { Core.DownloadOnly(download, man); return 0; }
				var targets = Detector.All();
				if (dir != null)
				{
					var t = new Target { Client = "직접 고른 폴더", Name = Path.GetFileName(dir.TrimEnd('\\')), GameDir = dir, Loader = "fabric", Mc = Detector.GuessMc(dir) };
					targets.Add(t);
				}
				foreach (var t in targets) t.Evaluate(man);
				if (list || all)
				{
					for (int i = 0; i < targets.Count; i++)
					{
						var t = targets[i];
						say(string.Format("[{0}] {1} | {2} | mc={3} | loader={4}{5} | {6} | {7}", i, t.Client, t.Name, t.Mc ?? "?", t.Loader ?? "?", t.LoaderVer.Length > 0 ? " " + t.LoaderVer : "", t.State, t.Status));
						say("      dir=" + t.GameDir);
					}
				}
				var opts = new Options { Key = key, SetUrl = !noUrl };
				if (install != null)
				{
					var idx = install == "auto" ? targets.Select((t, i) => new { t, i }).Where(x => x.t.Recommended).Select(x => x.i).ToList() : install.Split(',').Select(x => int.Parse(x)).ToList();
					foreach (int i in idx)
					{
						try { Core.Install(targets[i], man, opts); }
						catch (Exception e) { say("✖ " + targets[i].Name + ": " + Net.Describe(e)); code = 2; }
					}
				}
				if (uninstall != null)
					foreach (int i in uninstall.Split(',').Select(x => int.Parse(x)))
					{
						try { Core.Uninstall(targets[i]); }
						catch (Exception e) { say("✖ " + targets[i].Name + ": " + Net.Describe(e)); code = 2; }
					}
			}
			catch (Exception e) { say("오류: " + e); code = 1; }
			finally { if (lw != null) lw.Close(); }
			return code;
		}
	}
}
