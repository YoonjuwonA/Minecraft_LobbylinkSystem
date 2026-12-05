// 데이터 모델: 모드 배포 목록(Manifest) · 설치 대상(Target) · 설치된 jar 정보
using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;

namespace LobbyLinkInstaller
{
	/// <summary>사이트가 알려 주는 모드 한 벌 (마크 버전별)</summary>
	class Build
	{
		public string Mc, File, Sha256, Version;
		public long Size;
	}

	class Manifest
	{
		public string Base = "";      // 사이트 주소 (끝 / 없음)
		public string Version = "";
		public int Proto;
		public List<Build> Builds = new List<Build>();

		public static string NormalizeBase(string s)
		{
			s = (s ?? "").Trim();
			if (s.Length == 0) return "";
			if (!Regex.IsMatch(s, @"^[a-zA-Z][a-zA-Z0-9+.\-]*://")) s = "http://" + s;
			Uri u;
			if (!Uri.TryCreate(s, UriKind.Absolute, out u)) return "";
			if (u.Scheme != "http" && u.Scheme != "https") return "";
			return u.GetLeftPart(UriPartial.Authority);   // http://host:port (경로는 버림)
		}

		public static Manifest Load(string baseUrl)
		{
			string b = NormalizeBase(baseUrl);
			if (b.Length == 0) throw new Exception("사이트 주소가 올바르지 않아요. 예) http://192.168.0.5 또는 https://example.com");
			string text = Net.GetString(b + "/lobbylink/manifest.json");
			var root = J.Parse(text);
			if (J.D(root) == null) throw new Exception("모드 목록(manifest.json)을 읽지 못했어요. 사이트가 맞는지, 서버에 mod-releases 폴더가 있는지 확인하세요.");
			var m = new Manifest { Base = b, Version = J.S(root, "version") };
			int p; int.TryParse(J.S(root, "proto"), out p); m.Proto = p;
			var list = J.L(J.G(root, "builds"));
			if (list != null)
				foreach (var o in list)
				{
					var bd = new Build { Mc = J.S(o, "mc"), File = J.S(o, "file"), Sha256 = J.S(o, "sha256").ToLowerInvariant(), Version = J.S(o, "version") };
					long sz; long.TryParse(J.S(o, "size"), out sz); bd.Size = sz;
					if (bd.Mc.Length > 0 && bd.File.Length > 0 && Regex.IsMatch(bd.File, @"^[A-Za-z0-9._+\-]+\.jar$")) m.Builds.Add(bd);
				}
			if (m.Builds.Count == 0) throw new Exception("이 사이트에는 내려받을 모드가 아직 없어요. (서버 쪽 mod-releases 폴더가 비어 있어요)");
			return m;
		}

		/// <summary>마크 버전에 맞는 모드 (26.3.1 은 26.3 용을 씀). 없으면 null</summary>
		public Build Pick(string mc)
		{
			Build best = null;
			if (string.IsNullOrEmpty(mc)) return null;
			foreach (var b in Builds)
				if (Ver.Matches(mc, b.Mc) && (best == null || b.Mc.Length > best.Mc.Length)) best = b;
			return best;
		}
		public string Url(Build b) { return Base + "/lobbylink/" + Uri.EscapeDataString(b.File); }
		public string Supported() { return string.Join(", ", Builds.Select(x => x.Mc).OrderBy(x => x, new VerComparer()).ToArray()); }
	}

	class VerComparer : IComparer<string> { public int Compare(string a, string b) { return Ver.Cmp(a, b); } }

	/// <summary>모드 폴더 안의 jar 한 개에서 읽은 정보 (fabric.mod.json)</summary>
	class JarInfo
	{
		public string Path, Id = "", Version = "", McDep = "";
		public bool Ok;

		public static JarInfo Read(string path)
		{
			var ji = new JarInfo { Path = path };
			try
			{
				using (var fs = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete))
				using (var z = new ZipArchive(fs, ZipArchiveMode.Read))
				{
					var e = z.GetEntry("fabric.mod.json");
					if (e == null) return ji;
					string text;
					using (var rd = new StreamReader(e.Open(), Encoding.UTF8)) text = rd.ReadToEnd();
					var root = J.Parse(text.TrimStart('﻿'));
					if (J.D(root) == null) return ji;
					ji.Id = J.S(root, "id"); ji.Version = J.S(root, "version");
					var mcv = J.G(J.G(root, "depends"), "minecraft");
					var arr = J.L(mcv);
					string spec = arr != null ? (arr.Count > 0 ? Convert.ToString(arr[0]) : "") : (mcv == null ? "" : Convert.ToString(mcv));
					var m = Regex.Match(spec, @"\d+(\.\d+)+");
					ji.McDep = m.Success ? m.Value : "";
					ji.Ok = true;
				}
			}
			catch (Exception) { }
			return ji;
		}
	}

	enum St { Unknown, Ready, Update, UpToDate, NeedLoader, NoLoader, Unsupported, Info }

	/// <summary>설치할 수 있는 곳 하나 (런처의 프로필 · 인스턴스 · 직접 고른 폴더)</summary>
	class Target
	{
		public string Client = "";       // 런처 이름
		public string Name = "";         // 프로필/인스턴스 이름
		public string GameDir = "";      // 게임 폴더 (안에 mods · config 가 있음)
		public string Mc;                // 마크 버전 (모르면 null)
		public string Loader;            // fabric · quilt · forge · neoforge · vanilla (모르면 null)
		public string LoaderVer = "";
		public string Source = "";       // 어떻게 알아냈는지
		public string Note = "";         // 안내 (선택 목록에 표시)
		public bool Info;                // 자동 설치를 못 하는 런처 (안내만)
		public bool CanInstallLoader;    // 마인크래프트 런처 프로필 — Fabric 로더를 대신 설치할 수 있음
		public string LauncherRoot = ""; // 마인크래프트 런처의 .minecraft 폴더 (로더 설치용)

		// ---- 평가 결과
		public St State = St.Unknown;
		public string Status = "";
		public string InstalledVersion = "";
		public bool ApiMissing, ApiMismatch;

		public string ModsDir { get { return Path.Combine(GameDir, "mods"); } }
		public string Key { get { return (Client + "|" + GameDir + "|" + Mc + "|" + Loader).ToLowerInvariant(); } }
		public bool Selectable { get { return State == St.Ready || State == St.Update || State == St.NeedLoader || State == St.UpToDate; } }
		public bool Recommended { get { return State == St.Ready || State == St.Update || State == St.NeedLoader; } }

		public static string LoaderText(string l)
		{
			switch (l)
			{
				case "fabric": return "Fabric";
				case "quilt": return "Quilt";
				case "forge": return "Forge";
				case "neoforge": return "NeoForge";
				case "vanilla": return "없음(바닐라)";
				default: return "?";
			}
		}

		/// <summary>모드 폴더의 lobbylink jar 들 (이름이 lobbylink 로 시작하는 것)</summary>
		public List<JarInfo> FindMods()
		{
			var r = new List<JarInfo>();
			try
			{
				if (!Directory.Exists(ModsDir)) return r;
				foreach (var f in Directory.GetFiles(ModsDir, "*.jar"))
				{
					string n = Path.GetFileName(f);
					if (!n.StartsWith("lobbylink", StringComparison.OrdinalIgnoreCase)) continue;
					var ji = JarInfo.Read(f);
					if (!ji.Ok || ji.Id == "lobbylink") r.Add(ji);
				}
			}
			catch (Exception) { }
			return r;
		}

		/// <summary>모드 폴더의 Fabric API jar (이름이 fabric-api-숫자… 인 것). 없으면 jar 안을 훑어서 찾아봄</summary>
		public List<JarInfo> FindFabricApi()
		{
			var r = new List<JarInfo>();
			try
			{
				if (!Directory.Exists(ModsDir)) return r;
				var files = Directory.GetFiles(ModsDir, "*.jar");
				foreach (var f in files)
					if (Regex.IsMatch(Path.GetFileName(f), @"^fabric-api-\d", RegexOptions.IgnoreCase)) { var ji = JarInfo.Read(f); if (!ji.Ok || ji.Id == "fabric-api") r.Add(ji); }
				if (r.Count == 0 && files.Length <= 400)
					foreach (var f in files) { var ji = JarInfo.Read(f); if (ji.Ok && ji.Id == "fabric-api") r.Add(ji); }
			}
			catch (Exception) { }
			return r;
		}

		/// <summary>Fabric API 가 이 마크 버전용인지 (파일에 적힌 +26.3 같은 꼬리표로 판단. 모르면 맞다고 봄)</summary>
		public static bool ApiMatches(JarInfo api, string mc)
		{
			var m = Regex.Match(api.Version ?? "", @"\+(?:mc)?(\d+(?:\.\d+)+)");
			if (!m.Success) m = Regex.Match(Path.GetFileName(api.Path), @"\+(?:mc)?(\d+(?:\.\d+)+)");
			if (!m.Success) return true;
			return Ver.SameLine(m.Groups[1].Value, mc);
		}

		/// <summary>지금 상태를 보고 State / Status 를 정함</summary>
		public void Evaluate(Manifest man)
		{
			ApiMissing = false; ApiMismatch = false; InstalledVersion = "";
			if (Info) { State = St.Info; Status = Note; return; }
			if (man == null) { State = St.Unknown; Status = "사이트 주소를 확인하면 설치할 수 있어요"; return; }
			if (string.IsNullOrEmpty(Mc)) { State = St.Unknown; Status = "마크 버전을 알 수 없어요 (아래 '폴더 직접 추가'로 버전을 골라 주세요)"; return; }
			var b = man.Pick(Mc);
			if (b == null)
			{
				State = St.Unsupported;
				Status = "이 마크 버전용 모드가 아직 없어요 (지원: " + man.Supported() + ")";
				return;
			}
			if (Loader == "vanilla")
			{
				if (CanInstallLoader) { State = St.NeedLoader; Status = "Fabric 이 없어요 → 같이 설치해요"; return; }
				State = St.NoLoader; Status = "Fabric 이 아니에요 (런처에서 모드 로더를 Fabric 으로 만들어 주세요)"; return;
			}
			if (Loader != "fabric" && Loader != null)
			{
				State = St.NoLoader; Status = LoaderText(Loader) + " 용이에요 — 이 모드는 Fabric 전용이에요 (Fabric 인스턴스를 새로 만들어 주세요)"; return;
			}
			var mods = FindMods();
			var apis = FindFabricApi();
			if (apis.Count == 0) ApiMissing = true; else if (!apis.Any(a => ApiMatches(a, Mc))) ApiMismatch = true;
			string apiNote = ApiMissing ? " · Fabric API 도 같이 설치" : (ApiMismatch ? " · 안 맞는 Fabric API 교체" : "");
			if (mods.Count == 0) { State = St.Ready; Status = "설치할 수 있어요" + apiNote; return; }
			var cur = mods.OrderByDescending(x => x.Version, new VerComparer()).First();
			InstalledVersion = string.IsNullOrEmpty(cur.Version) ? "?" : cur.Version;
			bool wrongMc = cur.McDep.Length > 0 && !Ver.SameLine(cur.McDep, Mc);
			if (mods.Count > 1 || wrongMc || Ver.Cmp(cur.Version, b.Version) < 0)
			{
				State = St.Update;
				Status = wrongMc ? "맞지 않는 버전(마크 " + cur.McDep + "용)이 깔려 있어요 → 교체" + apiNote
					: (mods.Count > 1 ? "모드가 중복 설치돼 있어요 → 정리" + apiNote : "업데이트: " + InstalledVersion + " → " + b.Version + apiNote);
				return;
			}
			if (ApiMissing || ApiMismatch) { State = St.Update; Status = "모드는 최신이에요" + apiNote; return; }
			State = St.UpToDate; Status = "이미 최신이에요 (" + InstalledVersion + ")";
		}
	}
}
