// 런처 · 인스턴스 자동 감지: 마인크래프트 런처 · Prism/PolyMC · Modrinth 앱 · CurseForge · (안내만) Feather · Lunar
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;

namespace LobbyLinkInstaller
{
	/// <summary>Windows 에 기본으로 들어 있는 winsqlite3.dll 로 SQLite 파일을 읽기 전용으로 열어요 (Modrinth 앱 정보용)</summary>
	static class Sqlite
	{
		[DllImport("winsqlite3.dll", CallingConvention = CallingConvention.Cdecl)] static extern int sqlite3_open_v2([MarshalAs(UnmanagedType.LPStr)] string f, out IntPtr db, int flags, IntPtr vfs);
		[DllImport("winsqlite3.dll", CallingConvention = CallingConvention.Cdecl)] static extern int sqlite3_prepare_v2(IntPtr db, [MarshalAs(UnmanagedType.LPStr)] string sql, int n, out IntPtr st, IntPtr tail);
		[DllImport("winsqlite3.dll", CallingConvention = CallingConvention.Cdecl)] static extern int sqlite3_step(IntPtr st);
		[DllImport("winsqlite3.dll", CallingConvention = CallingConvention.Cdecl)] static extern int sqlite3_column_count(IntPtr st);
		[DllImport("winsqlite3.dll", CallingConvention = CallingConvention.Cdecl)] static extern IntPtr sqlite3_column_text(IntPtr st, int i);
		[DllImport("winsqlite3.dll", CallingConvention = CallingConvention.Cdecl)] static extern int sqlite3_finalize(IntPtr st);
		[DllImport("winsqlite3.dll", CallingConvention = CallingConvention.Cdecl)] static extern int sqlite3_close(IntPtr db);

		static string U(IntPtr p)
		{
			if (p == IntPtr.Zero) return "";
			int n = 0; while (Marshal.ReadByte(p, n) != 0) n++;
			var b = new byte[n]; Marshal.Copy(p, b, 0, n);
			return Encoding.UTF8.GetString(b);
		}

		/// <summary>조회 결과를 문자열 행들로. 실패하면 null</summary>
		public static List<string[]> Query(string file, string sql)
		{
			IntPtr db = IntPtr.Zero, st = IntPtr.Zero;
			try
			{
				// SQLITE_OPEN_READONLY (1): 앱이 켜져 있어도 읽을 수 있고, 아무것도 바꾸지 않아요
				if (sqlite3_open_v2(file, out db, 1, IntPtr.Zero) != 0) return null;
				if (sqlite3_prepare_v2(db, sql, -1, out st, IntPtr.Zero) != 0) return null;
				int cc = sqlite3_column_count(st);
				var rows = new List<string[]>();
				while (sqlite3_step(st) == 100)
				{
					var r = new string[cc];
					for (int i = 0; i < cc; i++) r[i] = U(sqlite3_column_text(st, i));
					rows.Add(r);
				}
				return rows;
			}
			catch (Exception) { return null; }
			finally
			{
				try { if (st != IntPtr.Zero) sqlite3_finalize(st); if (db != IntPtr.Zero) sqlite3_close(db); } catch (Exception) { }
			}
		}
	}

	static class Detector
	{
		public static Action<string> Log = delegate { };

		/// <summary>모든 런처를 훑어서 설치 대상 목록을 만듦 (실패한 런처는 건너뛰고 로그만 남김)</summary>
		public static List<Target> All()
		{
			var list = new List<Target>();
			Run("마인크래프트 런처", delegate { Vanilla(list); });
			Run("Prism/PolyMC", delegate { Prism(list); });
			Run("Modrinth 앱", delegate { Modrinth(list); });
			Run("CurseForge", delegate { CurseForge(list); });
			Run("Feather/Lunar", delegate { Others(list); });
			// 같은 곳이 두 번 잡히면 하나만
			var seen = new HashSet<string>(); var res = new List<Target>();
			foreach (var t in list) if (seen.Add(t.Key)) res.Add(t);
			return res;
		}

		static void Run(string name, Action a)
		{
			try { a(); } catch (Exception e) { Log("[" + name + "] 찾는 중 문제가 생겨 건너뛰었어요: " + e.Message); }
		}

		static string Combine(params string[] p) { return Path.Combine(p); }

		// =============================================================== 마인크래프트 공식 런처
		static void Vanilla(List<Target> list)
		{
			string root = Combine(Env.AppData, ".minecraft");
			string lp = Combine(root, "launcher_profiles.json");
			if (!File.Exists(lp)) return;
			var prof = J.D(J.G(J.ParseFile(lp), "profiles"));
			if (prof == null) return;
			string latestRelease = "", latestSnap = "";
			var vm = J.ParseFile(Combine(root, "versions", "version_manifest_v2.json"));
			if (vm != null) { latestRelease = J.S(J.G(vm, "latest"), "release"); latestSnap = J.S(J.G(vm, "latest"), "snapshot"); }
			if (latestRelease.Length == 0)
			{   // 목록 파일이 없으면 versions 폴더에서 가장 높은 정식 버전
				string best = "";
				string vd = Combine(root, "versions");
				if (Directory.Exists(vd))
					foreach (var d in Directory.GetDirectories(vd)) { string n = Path.GetFileName(d); if (Ver.IsRelease(n) && (best.Length == 0 || Ver.Cmp(n, best) > 0)) best = n; }
				latestRelease = best;
			}
			foreach (var kv in prof)
			{
				var p = kv.Value;
				string type = J.S(p, "type"), vid = J.S(p, "lastVersionId"), name = J.S(p, "name");
				if (vid.Length == 0) continue;
				if (name.Length == 0) name = type == "latest-release" ? "최신 정식 버전" : (type == "latest-snapshot" ? "최신 스냅샷" : "(이름 없음)");
				if (vid == "latest-release") vid = latestRelease;
				else if (vid == "latest-snapshot") vid = latestSnap;
				if (vid.Length == 0) continue;
				string gd = J.S(p, "gameDir");
				if (gd.Length == 0 || !Directory.Exists(gd)) gd = root;
				var t = new Target { Client = "마인크래프트 런처", Name = name, GameDir = gd, LauncherRoot = root, Source = "launcher_profiles.json" };
				ResolveVanillaVersion(root, vid, t);
				t.CanInstallLoader = t.Loader == "vanilla";
				list.Add(t);
			}
			// 같은 폴더·같은 마크 버전에 이미 Fabric 프로필이 있으면, 바닐라 프로필의 '로더 설치' 제안은 빼요
			var fabricKeys = new HashSet<string>(list.Where(x => x.Loader == "fabric").Select(x => (x.GameDir + "|" + x.Mc).ToLowerInvariant()));
			list.RemoveAll(x => x.Client == "마인크래프트 런처" && x.Loader == "vanilla" && fabricKeys.Contains((x.GameDir + "|" + x.Mc).ToLowerInvariant()));
		}

		static void ResolveVanillaVersion(string root, string vid, Target t)
		{
			t.Mc = null; t.Loader = "vanilla";
			string jf = Combine(root, "versions", vid, vid + ".json");
			string parent = "";
			if (File.Exists(jf)) parent = J.S(J.ParseFile(jf), "inheritsFrom");
			Match m;
			if ((m = Regex.Match(vid, @"^fabric-loader-([^-]+)-(.+)$")).Success) { t.Loader = "fabric"; t.LoaderVer = m.Groups[1].Value; t.Mc = parent.Length > 0 ? parent : m.Groups[2].Value; }
			else if ((m = Regex.Match(vid, @"^quilt-loader-([^-]+)-(.+)$")).Success) { t.Loader = "quilt"; t.LoaderVer = m.Groups[1].Value; t.Mc = parent.Length > 0 ? parent : m.Groups[2].Value; }
			else if (vid.IndexOf("neoforge", StringComparison.OrdinalIgnoreCase) >= 0) { t.Loader = "neoforge"; t.Mc = parent.Length > 0 ? parent : null; }
			else if (vid.IndexOf("forge", StringComparison.OrdinalIgnoreCase) >= 0) { t.Loader = "forge"; t.Mc = parent.Length > 0 ? parent : null; }
			else if (parent.Length > 0) { t.Loader = "vanilla"; t.Mc = parent; }   // 옵티파인 등 — 부모 버전 기준 (로더는 없는 것으로)
			else t.Mc = vid;
		}

		// =============================================================== Prism / PolyMC / MultiMC
		static void Prism(List<Target> list)
		{
			foreach (var folder in new[] { "PrismLauncher", "PolyMC", "ShatteredPrismLauncher" })
			{
				string root = Combine(Env.AppData, folder);
				if (!Directory.Exists(root)) continue;
				string inst = Combine(root, "instances");
				string cfgFile = Combine(root, folder == "PolyMC" ? "polymc.cfg" : "prismlauncher.cfg");
				if (File.Exists(cfgFile))
				{
					var m = Regex.Match(File.ReadAllText(cfgFile, Encoding.UTF8), @"^InstanceDir=(.+)$", RegexOptions.Multiline);
					if (m.Success)
					{
						string d = m.Groups[1].Value.Trim();
						inst = Path.IsPathRooted(d) ? d : Combine(root, d);
					}
				}
				if (!Directory.Exists(inst)) continue;
				string client = folder == "PolyMC" ? "PolyMC" : "Prism Launcher";
				foreach (var dir in Directory.GetDirectories(inst))
				{
					string icfg = Combine(dir, "instance.cfg"), pack = Combine(dir, "mmc-pack.json");
					if (!File.Exists(icfg) || !File.Exists(pack)) continue;
					string name = Path.GetFileName(dir);
					var nm = Regex.Match(File.ReadAllText(icfg, Encoding.UTF8), @"^name=(.+)$", RegexOptions.Multiline);
					if (nm.Success && nm.Groups[1].Value.Trim().Length > 0) name = nm.Groups[1].Value.Trim();
					var t = new Target { Client = client, Name = name, Source = "mmc-pack.json" };
					t.GameDir = Directory.Exists(Combine(dir, "minecraft")) ? Combine(dir, "minecraft") : (Directory.Exists(Combine(dir, ".minecraft")) ? Combine(dir, ".minecraft") : Combine(dir, "minecraft"));
					t.Loader = "vanilla";
					var comps = J.L(J.G(J.ParseFile(pack), "components"));
					if (comps != null)
						foreach (var c in comps)
						{
							string uid = J.S(c, "uid"), v = J.S(c, "version");
							if (uid == "net.minecraft") t.Mc = v;
							else if (uid == "net.fabricmc.fabric-loader") { t.Loader = "fabric"; t.LoaderVer = v; }
							else if (uid == "org.quiltmc.quilt-loader") { t.Loader = "quilt"; t.LoaderVer = v; }
							else if (uid == "net.neoforged") { t.Loader = "neoforge"; t.LoaderVer = v; }
							else if (uid == "net.minecraftforge") { t.Loader = "forge"; t.LoaderVer = v; }
						}
					list.Add(t);
				}
			}
		}

		// =============================================================== Modrinth 앱
		static void Modrinth(List<Target> list)
		{
			foreach (var folder in new[] { "ModrinthApp", "com.modrinth.theseus" })
			{
				string root = Combine(Env.AppData, folder);
				string profiles = Combine(root, "profiles"), db = Combine(root, "app.db");
				if (!Directory.Exists(profiles)) continue;
				var rows = Sqlite.Query(db,   // 새 구조 (인스턴스 + 콘텐츠 세트)
					"select i.path, i.name, s.game_version, s.loader, s.loader_version from instances i join instance_content_sets s on s.id = i.applied_content_set_id");
				if (rows == null) rows = Sqlite.Query(db, "select path, name, game_version, mod_loader, mod_loader_version from profiles");   // 옛 구조
				var known = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
				if (rows != null)
					foreach (var r in rows)
					{
						string dir = Combine(profiles, r[0]);
						if (!Directory.Exists(dir)) continue;
						known.Add(r[0]);
						string loader = r[3].ToLowerInvariant();
						if (loader.Length == 0) loader = "vanilla";
						list.Add(new Target { Client = "Modrinth 앱", Name = r[1].Length > 0 ? r[1] : r[0], GameDir = dir, Mc = r[2].Length > 0 ? r[2] : null, Loader = loader, LoaderVer = r[4], Source = "app.db" });
					}
				// 데이터베이스를 못 읽었거나 목록에 없는 폴더는 버전을 모르는 채로 보여줌
				foreach (var dir in Directory.GetDirectories(profiles))
					if (!known.Contains(Path.GetFileName(dir)))
						list.Add(new Target { Client = "Modrinth 앱", Name = Path.GetFileName(dir), GameDir = dir, Mc = GuessMc(dir), Loader = null, Source = "폴더 (버전 정보 없음)" });
			}
		}

		// =============================================================== CurseForge
		static void CurseForge(List<Target> list)
		{
			var roots = new List<string>();
			string st = Combine(Env.AppData, "CurseForge", "storage.json");
			if (File.Exists(st))
			{
				var ms = J.G(J.ParseFile(st), "minecraft-settings");
				object parsed = ms is string ? J.Parse((string)ms) : ms;
				string r = J.S(parsed, "minecraftRoot");
				if (r.Length > 0) roots.Add(r);
			}
			roots.Add(Combine(Env.Home, "curseforge", "minecraft"));
			roots.Add(Combine(Env.Docs, "curseforge", "minecraft"));
			foreach (var root in roots.Distinct(StringComparer.OrdinalIgnoreCase))
			{
				string inst = Combine(root, "Instances");
				if (!Directory.Exists(inst)) continue;
				foreach (var dir in Directory.GetDirectories(inst))
				{
					string mf = Combine(dir, "minecraftinstance.json");
					if (!File.Exists(mf)) continue;
					var j = J.ParseFile(mf);
					if (j == null) continue;
					var t = new Target { Client = "CurseForge", Name = J.S(j, "name").Length > 0 ? J.S(j, "name") : Path.GetFileName(dir), GameDir = dir, Source = "minecraftinstance.json" };
					t.Mc = J.S(j, "gameVersion"); if (t.Mc.Length == 0) t.Mc = J.S(J.G(j, "baseModLoader"), "minecraftVersion");
					string bl = J.S(J.G(j, "baseModLoader"), "name").ToLowerInvariant();
					if (bl.Length == 0) t.Loader = "vanilla";
					else if (bl.StartsWith("fabric")) { t.Loader = "fabric"; t.LoaderVer = Regex.Match(bl, @"fabric-(\d[\d.]*)").Groups[1].Value; }
					else if (bl.StartsWith("quilt")) t.Loader = "quilt";
					else if (bl.StartsWith("neoforge")) t.Loader = "neoforge";
					else if (bl.StartsWith("forge")) t.Loader = "forge";
					else t.Loader = null;
					list.Add(t);
				}
			}
		}

		// =============================================================== Feather · Lunar (자동 설치 못 함 → 안내만)
		static void Others(List<Target> list)
		{
			string fe = Combine(Env.AppData, ".feather");
			if (Directory.Exists(fe))
			{
				string sel = J.S(J.ParseFile(Combine(fe, "mods", "feather-mods.json")), "selectedVersion");
				var t = new Target { Client = "Feather Client", Name = "(런처에서 고른 버전" + (sel.Length > 0 ? ": " + sel : "") + ")", Info = true, GameDir = fe };
				t.Note = "자동 설치는 지원하지 않아요 → 아래 [모드 파일만 받기] 로 jar 를 받아 Feather 의 모드 추가 기능으로 넣어 주세요";
				list.Add(t);
			}
			string lu = Combine(Env.Home, ".lunarclient");
			if (Directory.Exists(lu))
				list.Add(new Target { Client = "Lunar Client", Name = "(런처에서 고른 버전)", Info = true, GameDir = lu, Note = "자동 설치는 지원하지 않아요 → 아래 [모드 파일만 받기] 로 jar 를 받아 Lunar 의 모드 폴더 버튼으로 연 폴더에 넣어 주세요" });
		}

		/// <summary>버전 정보가 없는 폴더에서 마크 버전 추측: 최근 로그 · Fabric API 파일 이름</summary>
		public static string GuessMc(string gameDir)
		{
			try
			{
				string log = Combine(gameDir, "logs", "latest.log");
				if (File.Exists(log))
				{
					using (var fs = new FileStream(log, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete))
					using (var rd = new StreamReader(fs, Encoding.UTF8))
					{
						for (int i = 0; i < 60; i++)
						{
							string line = rd.ReadLine(); if (line == null) break;
							var m = Regex.Match(line, @"Loading Minecraft (\d+(?:\.\d+)+)");
							if (m.Success) return m.Groups[1].Value;
						}
					}
				}
				string mods = Combine(gameDir, "mods");
				if (Directory.Exists(mods))
					foreach (var f in Directory.GetFiles(mods, "fabric-api-*.jar"))
					{
						var m = Regex.Match(Path.GetFileName(f), @"\+(?:mc)?(\d+(?:\.\d+)+)");
						if (m.Success) return m.Groups[1].Value;
					}
			}
			catch (Exception) { }
			return null;
		}
	}
}
