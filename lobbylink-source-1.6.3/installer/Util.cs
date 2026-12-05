// Backrooms Lobby Link 설치 프로그램 — 공용 도구 (JSON · 네트워크 · 해시 · 버전 비교 · 경로)
// ※ Windows 에 기본으로 들어 있는 C# 5 컴파일러(csc)로 만들기 때문에 최신 문법(?. · $"" 등)은 쓰지 않아요.
using System;
using System.Collections;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Web.Script.Serialization;

namespace LobbyLinkInstaller
{
	/// <summary>JSON 읽기/쓰기 (JavaScriptSerializer 결과를 다루기 쉽게)</summary>
	static class J
	{
		static JavaScriptSerializer S() { var s = new JavaScriptSerializer(); s.MaxJsonLength = int.MaxValue; s.RecursionLimit = 200; return s; }
		public static object Parse(string text) { try { return S().DeserializeObject(text); } catch (Exception) { return null; } }
		public static object ParseFile(string path) { try { return Parse(File.ReadAllText(path, Encoding.UTF8)); } catch (Exception) { return null; } }
		public static string Dump(object o) { return S().Serialize(o); }
		public static Dictionary<string, object> D(object o) { return o as Dictionary<string, object>; }
		public static List<object> L(object o)
		{
			var e = o as IEnumerable;
			if (e == null || o is string || o is IDictionary) return null;
			var l = new List<object>();
			foreach (var x in e) l.Add(x);
			return l;
		}
		public static object G(object o, string key)
		{
			var d = D(o); object v;
			return d != null && d.TryGetValue(key, out v) ? v : null;
		}
		public static string S(object o, string key) { var v = G(o, key); return v == null ? "" : Convert.ToString(v); }

		/// <summary>사람이 읽기 좋게 들여쓰기 (문자열 안은 건드리지 않음)</summary>
		public static string Pretty(string json)
		{
			var sb = new StringBuilder(); int ind = 0; bool str = false;
			for (int i = 0; i < json.Length; i++)
			{
				char c = json[i];
				if (str) { sb.Append(c); if (c == '\\' && i + 1 < json.Length) { sb.Append(json[++i]); } else if (c == '"') str = false; continue; }
				switch (c)
				{
					case '"': str = true; sb.Append(c); break;
					case '{': case '[':
						sb.Append(c);
						if (i + 1 < json.Length && (json[i + 1] == '}' || json[i + 1] == ']')) { sb.Append(json[++i]); break; }
						ind++; sb.Append("\n").Append('\t', ind); break;
					case '}': case ']': ind = Math.Max(0, ind - 1); sb.Append("\n").Append('\t', ind).Append(c); break;
					case ',': sb.Append(c).Append("\n").Append('\t', ind); break;
					case ':': sb.Append(": "); break;
					default: if (!char.IsWhiteSpace(c)) sb.Append(c); break;
				}
			}
			return sb.ToString();
		}
	}

	/// <summary>실행 환경의 폴더 위치 (테스트할 때 LL_APPDATA · LL_HOME · LL_DOCS 로 바꿀 수 있어요)</summary>
	static class Env
	{
		static string Ov(string n) { var v = Environment.GetEnvironmentVariable(n); return string.IsNullOrEmpty(v) ? null : v; }
		public static string AppData { get { return Ov("LL_APPDATA") ?? Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData); } }
		public static string LocalAppData { get { return Ov("LL_LOCALAPPDATA") ?? Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData); } }
		public static string Home { get { return Ov("LL_HOME") ?? Environment.GetFolderPath(Environment.SpecialFolder.UserProfile); } }
		/// <summary>문서 폴더 — OneDrive 로 옮겨져 있어도 실제 위치를 돌려줘요</summary>
		public static string Docs { get { return Ov("LL_DOCS") ?? Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments); } }
		public static string Downloads { get { return Ov("LL_DOWNLOADS") ?? Path.Combine(Home, "Downloads"); } }
		public static string SettingsFile { get { return Path.Combine(AppData, "LobbyLinkInstaller", "settings.json"); } }
	}

	/// <summary>버전 문자열 도구 (26.3 · 26.3.1 · 1.21.11 …)</summary>
	static class Ver
	{
		public static bool IsRelease(string v) { return !string.IsNullOrEmpty(v) && Regex.IsMatch(v, @"^\d+(\.\d+){1,3}$"); }
		static int[] Parts(string v)
		{
			var m = Regex.Match(v ?? "", @"^\d+(\.\d+)*");
			if (!m.Success) return new int[0];
			var ps = m.Value.Split('.'); var r = new int[ps.Length];
			for (int i = 0; i < ps.Length; i++) { int n; int.TryParse(ps[i], out n); r[i] = n; }
			return r;
		}
		public static int Cmp(string a, string b)
		{
			var x = Parts(a); var y = Parts(b);
			for (int i = 0; i < Math.Max(x.Length, y.Length); i++)
			{
				int p = i < x.Length ? x[i] : 0, q = i < y.Length ? y[i] : 0;
				if (p != q) return p < q ? -1 : 1;
			}
			return 0;
		}
		/// <summary>target(예: 26.3.1)이 spec(예: 26.3)에 해당하는지 — 같거나, 점 단위로 그 아래 버전이면 true</summary>
		public static bool Matches(string target, string spec)
		{
			if (string.IsNullOrEmpty(target) || string.IsNullOrEmpty(spec)) return false;
			return target == spec || target.StartsWith(spec + ".", StringComparison.Ordinal);
		}
		/// <summary>두 버전이 서로 같은 계열인지 (26.3 ↔ 26.3.1 모두 true)</summary>
		public static bool SameLine(string a, string b) { return Matches(a, b) || Matches(b, a); }
	}

	/// <summary>해시</summary>
	static class Hash
	{
		static string Hex(byte[] b) { var sb = new StringBuilder(); foreach (var x in b) sb.Append(x.ToString("x2")); return sb.ToString(); }
		public static string File256(string path) { using (var f = File.OpenRead(path)) using (var h = SHA256.Create()) return Hex(h.ComputeHash(f)); }
		public static string File512(string path) { using (var f = File.OpenRead(path)) using (var h = SHA512.Create()) return Hex(h.ComputeHash(f)); }
	}

	/// <summary>네트워크 (HTTPS 는 TLS 1.2 이상)</summary>
	static class Net
	{
		public const string UA = "LobbyLinkInstaller/1.0";
		static Net() { ServicePointManager.SecurityProtocol = (SecurityProtocolType)(3072 | 768 | 192); ServicePointManager.Expect100Continue = false; }

		static HttpWebRequest Req(string url)
		{
			var r = (HttpWebRequest)WebRequest.Create(url);
			r.UserAgent = UA; r.Timeout = 30000; r.ReadWriteTimeout = 30000; r.AllowAutoRedirect = true;
			return r;
		}
		public static string GetString(string url)
		{
			using (var resp = Req(url).GetResponse())
			using (var s = resp.GetResponseStream())
			using (var rd = new StreamReader(s, Encoding.UTF8))
				return rd.ReadToEnd();
		}
		/// <summary>파일로 내려받기 (.part 로 받고 끝나면 이름 변경). prog(받은 바이트, 전체 바이트)</summary>
		public static void Download(string url, string dest, Action<long, long> prog)
		{
			string part = dest + ".part";
			Directory.CreateDirectory(Path.GetDirectoryName(dest));
			using (var resp = Req(url).GetResponse())
			{
				long total = resp.ContentLength, got = 0;
				using (var s = resp.GetResponseStream())
				using (var f = new FileStream(part, FileMode.Create, FileAccess.Write, FileShare.None))
				{
					var buf = new byte[64 * 1024]; int n;
					while ((n = s.Read(buf, 0, buf.Length)) > 0) { f.Write(buf, 0, n); got += n; if (prog != null) prog(got, total); }
				}
			}
			if (File.Exists(dest)) File.Delete(dest);
			File.Move(part, dest);
		}
		public static string Describe(Exception e)
		{
			var w = e as WebException;
			if (w != null)
			{
				var r = w.Response as HttpWebResponse;
				if (r != null) return "서버가 " + (int)r.StatusCode + " " + r.StatusDescription + " 로 답했어요";
				if (w.Status == WebExceptionStatus.NameResolutionFailure) return "주소를 찾을 수 없어요 (주소를 확인하세요)";
				if (w.Status == WebExceptionStatus.ConnectFailure) return "서버에 연결하지 못했어요 (서버가 켜져 있는지, 방화벽은 없는지 확인하세요)";
				if (w.Status == WebExceptionStatus.Timeout) return "응답이 너무 늦어요";
				return w.Message;
			}
			return e.Message;
		}
	}
}
