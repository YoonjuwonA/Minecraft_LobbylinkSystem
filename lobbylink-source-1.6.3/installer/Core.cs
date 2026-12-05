// 설치 · 삭제 · 파일만 받기 — 화면(GUI)과 명령줄(CLI)이 같이 쓰는 핵심 동작
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

namespace LobbyLinkInstaller
{
	class Options
	{
		public string Key = "";        // 사이트에서 받은 연동 키 (없어도 됨)
		public bool SetUrl = true;     // 모드 설정(config/lobbylink.json)에 사이트 주소를 저장
	}

	class ApiFile { public string File, Url, Sha512, Version; }

	static class Core
	{
		public static Action<string> Log = delegate { };
		/// <summary>진행률(0~100, 모르면 -1)과 한 줄 설명</summary>
		public static Action<int, string> Progress = delegate { };

		static void Step(string text) { Log(text); Progress(-1, text); }

		// ---------------------------------------------------------------- 실행 중인 게임 · 런처 확인
		static List<string> GameCommandLines()
		{
			var r = new List<string>();
			try
			{
				using (var s = new System.Management.ManagementObjectSearcher("SELECT Name, CommandLine FROM Win32_Process WHERE Name='javaw.exe' OR Name='java.exe'"))
					foreach (System.Management.ManagementObject o in s.Get())
					{
						string c = Convert.ToString(o["CommandLine"]);
						if (c.IndexOf("net.minecraft", StringComparison.OrdinalIgnoreCase) >= 0 || c.IndexOf("KnotClient", StringComparison.OrdinalIgnoreCase) >= 0 || c.IndexOf("minecraft", StringComparison.OrdinalIgnoreCase) >= 0) r.Add(c);
					}
			}
			catch (Exception) { }
			return r;
		}
		static string Norm(string p) { return (p ?? "").Replace('/', '\\').TrimEnd('\\').ToLowerInvariant(); }
		public static bool GameRunningIn(string gameDir)
		{
			string g = Norm(gameDir);
			return g.Length > 0 && GameCommandLines().Any(c => Norm(c).Contains(g));
		}
		public static bool AnyGameRunning() { return GameCommandLines().Count > 0; }
		public static bool LauncherRunning()
		{
			try { return Process.GetProcessesByName("MinecraftLauncher").Length > 0; } catch (Exception) { return false; }
		}

		// ---------------------------------------------------------------- Fabric API (Modrinth)
		public static ApiFile FindFabricApi(string mc)
		{
			var tries = new List<string> { mc };
			var p = mc.Split('.');
			if (p.Length > 2) tries.Add(p[0] + "." + p[1]);   // 26.3.1 → 26.3 도 찾아봄
			foreach (string q in tries)
			{
				string url = "https://api.modrinth.com/v2/project/fabric-api/version?loaders=" + Uri.EscapeDataString("[\"fabric\"]") + "&game_versions=" + Uri.EscapeDataString("[\"" + q + "\"]");
				var arr = J.L(J.Parse(Net.GetString(url)));
				if (arr == null || arr.Count == 0) continue;
				object pick = arr.FirstOrDefault(x => J.S(x, "version_type") == "release") ?? arr[0];
				var files = J.L(J.G(pick, "files"));
				if (files == null || files.Count == 0) continue;
				object file = files.FirstOrDefault(f => J.S(f, "primary").ToLowerInvariant() == "true") ?? files[0];
				var a = new ApiFile { File = J.S(file, "filename"), Url = J.S(file, "url"), Sha512 = J.S(J.G(file, "hashes"), "sha512").ToLowerInvariant(), Version = J.S(pick, "version_number") };
				if (!Regex.IsMatch(a.File, @"^[A-Za-z0-9._+\-]+\.jar$") || !a.Url.StartsWith("https://cdn.modrinth.com/", StringComparison.Ordinal))
					throw new Exception("Modrinth 가 알려 준 Fabric API 파일 정보가 이상해서 받지 않았어요.");
				return a;
			}
			throw new Exception("Fabric API 를 찾지 못했어요 (마크 " + mc + " 용이 아직 없을 수 있어요).");
		}

		static string DownloadVerified(string url, string dest, string hash, bool sha512, string label)
		{
			Step(label + " 내려받는 중…");
			Net.Download(url, dest, delegate (long got, long total) { if (total > 0) Progress((int)(got * 100 / total), label + " 내려받는 중…"); });
			if (!string.IsNullOrEmpty(hash))
			{
				string h = sha512 ? Hash.File512(dest) : Hash.File256(dest);
				if (!string.Equals(h, hash, StringComparison.OrdinalIgnoreCase))
					throw new Exception(label + " 파일이 손상됐어요 (확인용 값이 달라요). 인터넷 상태를 확인하고 다시 시도하세요.");
			}
			return dest;
		}

		// ---------------------------------------------------------------- 마인크래프트 런처에 Fabric 로더 설치
		static void InstallFabricLoader(Target t)
		{
			if (LauncherRunning()) throw new Exception("마인크래프트 런처가 켜져 있어요. 런처를 완전히 끄고(작업표시줄 아이콘까지) 다시 눌러 주세요. 켜 둔 채로 바꾸면 런처가 되돌려 버려요.");
			string mc = t.Mc, root = t.LauncherRoot;
			Step("Fabric 로더 정보 확인 중…");
			var arr = J.L(J.Parse(Net.GetString("https://meta.fabricmc.net/v2/versions/loader/" + Uri.EscapeDataString(mc))));
			if (arr == null || arr.Count == 0) throw new Exception("Fabric 이 마크 " + mc + " 을(를) 아직 지원하지 않아요.");
			object pick = arr.FirstOrDefault(x => J.S(J.G(x, "loader"), "stable").ToLowerInvariant() == "true") ?? arr[0];
			string lv = J.S(J.G(pick, "loader"), "version");
			if (!Regex.IsMatch(lv, @"^[0-9A-Za-z.\-+]+$")) throw new Exception("Fabric 로더 버전 정보가 이상해요.");
			string json = Net.GetString("https://meta.fabricmc.net/v2/versions/loader/" + Uri.EscapeDataString(mc) + "/" + Uri.EscapeDataString(lv) + "/profile/json");
			string id = J.S(J.Parse(json), "id");
			if (!Regex.IsMatch(id, @"^fabric-loader-[0-9A-Za-z.\-+]+$")) throw new Exception("Fabric 프로필 정보가 이상해요.");
			string vdir = Path.Combine(root, "versions", id);
			Directory.CreateDirectory(vdir);
			File.WriteAllText(Path.Combine(vdir, id + ".json"), json, new UTF8Encoding(false));

			string lp = Path.Combine(root, "launcher_profiles.json");
			var prof = J.D(J.ParseFile(lp));
			var profiles = prof == null ? null : J.D(J.G(prof, "profiles"));
			if (profiles == null) throw new Exception("launcher_profiles.json 을 읽지 못했어요. 런처를 한 번 켰다 끈 뒤 다시 시도하세요.");
			File.Copy(lp, lp + ".lobbylink-backup", true);   // 만약을 위해 원본 백업
			string key = "lobbylink-fabric-" + mc;
			if (!profiles.ContainsKey(key))
			{
				string now = DateTime.UtcNow.ToString("yyyy-MM-dd'T'HH:mm:ss.fff'Z'");
				var np = new Dictionary<string, object>();
				np["created"] = now; np["icon"] = "Furnace"; np["lastUsed"] = now; np["lastVersionId"] = id; np["name"] = "fabric-loader-" + mc; np["type"] = "custom";
				profiles[key] = np;
				File.WriteAllText(lp, J.Pretty(J.Dump(prof)), new UTF8Encoding(false));
			}
			t.Loader = "fabric"; t.LoaderVer = lv;
			Log("Fabric 로더 " + lv + " 를 설치했어요 → 런처에 'fabric-loader-" + mc + "' 프로필이 생겼어요.");
		}

		// ---------------------------------------------------------------- 모드 설정 파일 (config/lobbylink.json)
		static void WriteConfig(Target t, Manifest man, Options o)
		{
			string key = (o.Key ?? "").Trim();
			bool wantKey = key.Length > 0;
			if (!o.SetUrl && !wantKey) return;
			if (wantKey && (key.Length > 200 || Regex.IsMatch(key, @"[\x00-\x1f]"))) throw new Exception("연동 키 모양이 이상해요. 사이트 '모드 연동' 창에서 복사한 키를 그대로 붙여 넣어 주세요.");
			string dir = Path.Combine(t.GameDir, "config"), f = Path.Combine(dir, "lobbylink.json");
			Directory.CreateDirectory(dir);
			Dictionary<string, object> cfg = null;
			if (File.Exists(f))
			{
				cfg = J.D(J.ParseFile(f));
				if (cfg == null) { File.Copy(f, f + ".broken", true); Log("기존 설정 파일을 읽지 못해서 lobbylink.json.broken 으로 남겨 두고 새로 만들었어요."); }
			}
			if (cfg == null) cfg = new Dictionary<string, object>();
			if (o.SetUrl) cfg["serverUrl"] = man.Base;
			if (wantKey) cfg["modKey"] = key;
			File.WriteAllText(f, J.Pretty(J.Dump(cfg)), new UTF8Encoding(false));
			Log("모드 설정에 " + (o.SetUrl ? "사이트 주소" : "") + (o.SetUrl && wantKey ? " · " : "") + (wantKey ? "연동 키" : "") + " 를 저장했어요. (" + f + ")");
		}

		// ---------------------------------------------------------------- 설치
		public static void Install(Target t, Manifest man, Options o)
		{
			var b = man.Pick(t.Mc);
			if (b == null) throw new Exception("마크 " + t.Mc + " 용 모드가 없어요.");
			Log("──────── " + t.Client + " · " + t.Name + " (마크 " + t.Mc + ")");
			if (t.Loader == "vanilla")
			{
				if (!t.CanInstallLoader) throw new Exception("Fabric 이 아니에요. 런처에서 모드 로더를 Fabric 으로 만든 뒤 다시 시도하세요.");
				InstallFabricLoader(t);
			}
			else if (t.Loader != null && t.Loader != "fabric") throw new Exception(Target.LoaderText(t.Loader) + " 용이라 설치하지 않았어요. 이 모드는 Fabric 전용이에요.");

			if (GameRunningIn(t.GameDir)) throw new Exception("이 게임이 실행 중이에요. 마인크래프트를 끈 뒤 다시 눌러 주세요. (켜 둔 채로는 모드 파일을 바꿀 수 없어요)");
			string tmp = Path.Combine(Path.GetTempPath(), "LobbyLinkInstaller-" + Guid.NewGuid().ToString("N").Substring(0, 8));
			try
			{
				// 1) 필요한 파일을 먼저 전부 받아서 확인 (중간에 실패해도 모드 폴더는 그대로)
				string modTmp = DownloadVerified(man.Url(b), Path.Combine(tmp, b.File), b.Sha256, false, "Lobby Link 모드");
				var ji = JarInfo.Read(modTmp);
				if (!ji.Ok || ji.Id != "lobbylink") throw new Exception("받은 파일이 Lobby Link 모드가 아니에요. 사이트의 mod-releases 폴더를 확인하세요.");
				var apis = t.FindFabricApi();
				bool apiOk = apis.Any(a => Target.ApiMatches(a, t.Mc));
				ApiFile api = null; string apiTmp = null;
				if (!apiOk)
				{
					Step("Fabric API 찾는 중…");
					api = FindFabricApi(t.Mc);
					apiTmp = DownloadVerified(api.Url, Path.Combine(tmp, api.File), api.Sha512, true, "Fabric API " + api.Version);
				}

				// 2) 모드 폴더에 적용
				Step("모드 폴더에 적용 중…");
				Directory.CreateDirectory(t.ModsDir);
				if (api != null)
				{
					foreach (var a in apis)   // 다른 마크 버전용 Fabric API 는 지우지 않고 .disabled 로 바꿔 둠 (되돌릴 수 있게)
					{
						string dis = a.Path + ".disabled";
						if (File.Exists(dis)) File.Delete(dis);
						File.Move(a.Path, dis);
						Log("맞지 않는 Fabric API 를 꺼 뒀어요: " + Path.GetFileName(a.Path) + " → .disabled");
					}
					File.Copy(apiTmp, Path.Combine(t.ModsDir, api.File), true);
					Log("Fabric API " + api.Version + " 설치 완료 (" + api.File + ")");
				}
				else Log("Fabric API 는 이미 있어요. (" + Path.GetFileName(apis.First(a => Target.ApiMatches(a, t.Mc)).Path) + ")");

				string dest = Path.Combine(t.ModsDir, b.File), staged = dest + ".new";
				File.Copy(modTmp, staged, true);
				try
				{
					foreach (var old in t.FindMods()) { File.Delete(old.Path); Log("이전 모드 파일을 지웠어요: " + Path.GetFileName(old.Path)); }
					if (File.Exists(dest)) File.Delete(dest);
					File.Move(staged, dest);
				}
				catch (IOException)
				{
					try { if (File.Exists(staged)) File.Delete(staged); } catch (Exception) { }
					throw new Exception("모드 파일이 다른 프로그램에서 쓰이고 있어요. 마인크래프트와 런처를 끄고 다시 시도하세요.");
				}
				catch (UnauthorizedAccessException)
				{
					try { if (File.Exists(staged)) File.Delete(staged); } catch (Exception) { }
					throw new Exception("모드 폴더에 쓸 권한이 없어요: " + t.ModsDir);
				}
				Log("Lobby Link 모드 " + b.Version + " 설치 완료 (" + b.File + ")");

				// 3) 모드 설정
				WriteConfig(t, man, o);
				Log("✔ 끝났어요. 마인크래프트를 (켜져 있었다면 껐다가) 실행하세요.");
			}
			finally { try { if (Directory.Exists(tmp)) Directory.Delete(tmp, true); } catch (Exception) { } }
		}

		// ---------------------------------------------------------------- 삭제
		public static void Uninstall(Target t)
		{
			if (GameRunningIn(t.GameDir)) throw new Exception("이 게임이 실행 중이에요. 마인크래프트를 끈 뒤 다시 눌러 주세요.");
			var mods = t.FindMods();
			if (mods.Count == 0) { Log("[" + t.Client + " · " + t.Name + "] 설치된 Lobby Link 모드가 없어요."); return; }
			foreach (var m in mods)
			{
				try { File.Delete(m.Path); Log("[" + t.Client + " · " + t.Name + "] 삭제: " + Path.GetFileName(m.Path)); }
				catch (IOException) { throw new Exception("모드 파일이 다른 프로그램에서 쓰이고 있어요. 마인크래프트와 런처를 끄고 다시 시도하세요."); }
			}
			Log("설정 파일(config/lobbylink.json)은 그대로 뒀어요. 필요 없으면 직접 지우세요.");
		}

		// ---------------------------------------------------------------- 모드 파일만 받기 (자동 설치를 못 하는 런처용)
		public static string DownloadOnly(string mc, Manifest man)
		{
			var b = man.Pick(mc);
			if (b == null) throw new Exception("마크 " + mc + " 용 모드가 없어요. (지원: " + man.Supported() + ")");
			string dir = Path.Combine(Env.Downloads, "LobbyLink-마크" + mc);
			Directory.CreateDirectory(dir);
			Log("──────── 파일만 받기 (마크 " + mc + ") → " + dir);
			DownloadVerified(man.Url(b), Path.Combine(dir, b.File), b.Sha256, false, "Lobby Link 모드");
			var api = FindFabricApi(mc);
			DownloadVerified(api.Url, Path.Combine(dir, api.File), api.Sha512, true, "Fabric API " + api.Version);
			Log("✔ 받았어요: " + b.File + " · " + api.File);
			Log("→ 이 두 파일을 쓰는 런처의 모드 폴더(또는 '모드 추가' 기능)에 넣으세요. 모드 로더는 Fabric 이어야 해요.");
			return dir;
		}
	}
}
