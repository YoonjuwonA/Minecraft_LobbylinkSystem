// 설치 프로그램 화면: 단계별로 차례차례 넘어가는 마법사 (사이트 → 설치할 곳 → 연동 키 → 확인 → 설치)
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading;
using System.Windows.Forms;

namespace LobbyLinkInstaller
{
	class MainForm : BaseForm
	{
		const int P_SITE = 0, P_PICK = 1, P_KEY = 2, P_CONFIRM = 3, P_RUN = 4;

		// ---- 공통
		StepBar steps = new StepBar();
		Panel body = new Panel();
		Panel[] pages = new Panel[5];
		FlatBtn btnBack = new FlatBtn(), btnNext = new FlatBtn();
		Label lblFoot = new Label();
		ToolTip tip = new ToolTip();

		// ---- 1 사이트
		Field fServer = new Field();
		FlatBtn btnCheck = new FlatBtn();
		Label lblSiteIcon = new Label(), lblSiteMain = new Label(), lblSiteSub = new Label();

		// ---- 2 설치할 곳
		FlowLayoutPanel list = new FlowLayoutPanel();
		Label lblScan = new Label();
		ModernCheck chkAll = new ModernCheck();
		FlatBtn btnRescan = new FlatBtn(), btnAdd = new FlatBtn(), btnDl = new FlatBtn(), btnUninstall = new FlatBtn();

		// ---- 3 연동 키
		Field fKey = new Field();
		ModernCheck chkUrl = new ModernCheck();
		FlatBtn btnOpenSite = new FlatBtn();

		// ---- 4 확인
		Label lblSummary = new Label(), lblWarn = new Label();

		// ---- 5 설치
		Label lblRunTitle = new Label(), lblRunStatus = new Label(), lblResult = new Label();
		ProgBar bar = new ProgBar();
		TextBox log = new TextBox();

		// ---- 상태
		Manifest man;
		string verifiedUrl = "";          // 마지막으로 연결에 성공한 주소
		List<Target> targets = new List<Target>();
		List<Target> manual = new List<Target>();
		bool busy, needScan = true, installDone;
		int cur = -1;
		StringBuilder capture;            // 작업 중 기록을 모아서 대화상자로 보여줄 때 씀
		int instTotal, instDone, instFrac;

		public MainForm(string initialServer)
		{
			Text = "Backrooms Lobby Link 설치 프로그램"; try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { }   // 창 · 작업 표시줄 아이콘 = 프로그램 아이콘(installer/icon.ico)
			FormBorderStyle = FormBorderStyle.FixedSingle; MaximizeBox = false;
			ClientSize = new Size(800, 640); StartPosition = FormStartPosition.CenterScreen;

			// ---- 머리말
			Controls.Add(new Label { Text = "Backrooms Lobby Link", Font = Theme.F(17f, true), ForeColor = Theme.Accent, Left = 32, Top = 22, Width = 500, Height = 34, UseMnemonic = false });
			Controls.Add(new Label { Text = "모드 설치 도우미", Font = Theme.F(10f, false), ForeColor = Theme.Muted, Left = 34, Top = 58, Width = 300, Height = 22 });
			steps.Steps = new[] { "사이트 연결", "설치할 곳", "연동 키", "확인", "설치" };
			steps.Left = 32; steps.Top = 92; steps.Width = 736; Controls.Add(steps);

			body.Left = 32; body.Top = 158; body.Width = 736; body.Height = 400; body.BackColor = Theme.Bg; Controls.Add(body);
			for (int i = 0; i < pages.Length; i++)
			{
				pages[i] = new Panel { Dock = DockStyle.Fill, BackColor = Theme.Bg, Visible = false };
				body.Controls.Add(pages[i]);
			}
			BuildSite(pages[P_SITE]); BuildPick(pages[P_PICK]); BuildKey(pages[P_KEY]); BuildConfirm(pages[P_CONFIRM]); BuildRun(pages[P_RUN]);

			// ---- 아래 줄
			Controls.Add(new Panel { Left = 0, Top = 570, Width = 800, Height = 1, BackColor = Theme.Line });
			btnBack.Text = "이전"; btnBack.Kind = BtnKind.Secondary; btnBack.Left = 32; btnBack.Top = 586; btnBack.Width = 110; btnBack.Height = 42; btnBack.Click += delegate { Back(); };
			btnNext.Text = "다음"; btnNext.Kind = BtnKind.Primary; btnNext.Left = 800 - 32 - 170; btnNext.Top = 586; btnNext.Width = 170; btnNext.Height = 42; btnNext.Click += delegate { Next(); };
			lblFoot.Left = 160; lblFoot.Top = 586; lblFoot.Width = 440; lblFoot.Height = 42; lblFoot.TextAlign = ContentAlignment.MiddleLeft; lblFoot.ForeColor = Theme.Muted; lblFoot.Font = Theme.F(9f, false);
			Controls.Add(btnBack); Controls.Add(btnNext); Controls.Add(lblFoot);

			fServer.Text = initialServer ?? "";
			Core.Log = AppendLog;
			Detector.Log = AppendLog;
			Core.Progress = OnProgress;
			FormClosing += delegate (object s, FormClosingEventArgs e)
			{
				if (busy) { e.Cancel = true; Dlg.Info(this, "잠깐만요", "지금 작업 중이에요. 끝날 때까지 잠시만 기다려 주세요."); }
			};
			Shown += delegate
			{
				Go(P_SITE);
				if (fServer.Text.Trim().Length > 0) CheckSite(false);
			};
		}

		// ============================================================== 화면 만들기
		static Label Lbl(Control parent, string text, float size, bool bold, Color c, int x, int y, int w, int h)
		{
			var l = new Label { Text = text, Font = Theme.F(size, bold), ForeColor = c, Left = x, Top = y, Width = w, Height = h, AutoSize = false, UseMnemonic = false };
			parent.Controls.Add(l);
			return l;
		}
		static void Head(Control p, string title, string desc)
		{
			Lbl(p, title, 15f, true, Theme.Text, 0, 0, 736, 32);
			Lbl(p, desc, 10f, false, Theme.Muted, 0, 36, 736, 40);
		}

		void BuildSite(Panel p)
		{
			Head(p, "사이트에 연결해요", "이 모드를 배포하는 로비 사이트에서 알맞은 모드 파일을 받아 와요.\r\n설치 프로그램을 사이트에서 받았다면 주소가 이미 들어 있어요.");
			fServer.Left = 0; fServer.Top = 96; fServer.Width = 584; fServer.Cue = "예) http://192.168.0.5  또는  https://example.com";
			fServer.Box.TextChanged += delegate { if (!busy && man != null && Manifest.NormalizeBase(fServer.Text) != verifiedUrl) SetSite(0, "", "주소를 바꿨어요", "[연결 확인]을 누르거나 [다음]을 눌러 주세요."); };
			btnCheck.Text = "연결 확인"; btnCheck.Kind = BtnKind.Secondary; btnCheck.Left = 596; btnCheck.Top = 96; btnCheck.Width = 140; btnCheck.Height = 44;
			btnCheck.Click += delegate { CheckSite(false); };
			p.Controls.Add(fServer); p.Controls.Add(btnCheck);

			var card = new RoundPanel { Left = 0, Top = 168, Width = 736, Height = 128 };
			lblSiteIcon.SetBounds(26, 30, 56, 56); lblSiteIcon.Font = Theme.F(24f, true); lblSiteIcon.TextAlign = ContentAlignment.MiddleCenter; lblSiteIcon.ForeColor = Theme.Muted;
			lblSiteMain.SetBounds(96, 26, 620, 30); lblSiteMain.Font = Theme.F(12f, true); lblSiteMain.ForeColor = Theme.Text;
			lblSiteSub.SetBounds(96, 60, 620, 50); lblSiteSub.Font = Theme.F(9.5f, false); lblSiteSub.ForeColor = Theme.Muted;
			card.Controls.Add(lblSiteIcon); card.Controls.Add(lblSiteMain); card.Controls.Add(lblSiteSub);
			p.Controls.Add(card);
			SetSite(0, "", "아직 연결 전이에요", "사이트 주소를 넣고 [연결 확인]을 눌러 주세요.");
			Lbl(p, "※ 사이트 주소는 모드를 받은 곳의 주소예요 (포트 번호가 있으면 같이 적어 주세요).", 9f, false, Theme.Muted, 0, 318, 736, 24);
		}

		void BuildPick(Panel p)
		{
			Head(p, "설치할 곳을 골라요", "마크 버전 · 모드 로더 · 게임 폴더를 자동으로 찾았어요. 모드를 넣을 곳을 선택해 주세요.");
			list.SetBounds(0, 80, 736, 262); list.FlowDirection = FlowDirection.TopDown; list.WrapContents = false; list.AutoScroll = true; list.BackColor = Theme.Bg;
			list.HandleCreated += delegate { Win.DarkScroll(list); };
			p.Controls.Add(list);
			lblScan.SetBounds(0, 80, 736, 262); lblScan.Font = Theme.F(11f, false); lblScan.ForeColor = Theme.Muted; lblScan.TextAlign = ContentAlignment.MiddleCenter; lblScan.Text = "런처를 찾는 중…";
			p.Controls.Add(lblScan); lblScan.BringToFront();

			chkAll.Text = "모든 프로필 보기"; chkAll.SetBounds(0, 358, 170, 30);
			chkAll.CheckedChanged += delegate { Refill(); };
			p.Controls.Add(chkAll);
			int x = 736;
			x -= 130; btnUninstall.Text = "선택한 곳 삭제"; btnUninstall.Kind = BtnKind.Danger; btnUninstall.SetBounds(x, 354, 126, 36); btnUninstall.Click += delegate { UninstallSelected(); };
			x -= 124; btnDl.Text = "파일만 받기"; btnDl.Kind = BtnKind.Ghost; btnDl.SetBounds(x, 354, 120, 36); btnDl.Click += delegate { DownloadOnly(); };
			x -= 124; btnAdd.Text = "폴더 직접 추가"; btnAdd.Kind = BtnKind.Ghost; btnAdd.SetBounds(x, 354, 120, 36); btnAdd.Click += delegate { AddFolder(); };
			x -= 104; btnRescan.Text = "다시 찾기"; btnRescan.Kind = BtnKind.Ghost; btnRescan.SetBounds(x, 354, 100, 36); btnRescan.Click += delegate { Rescan(); };
			tip.SetToolTip(btnDl, "Feather · Lunar 처럼 자동 설치가 안 되는 런처용으로 모드 파일을 받아 줘요");
			tip.SetToolTip(btnAdd, "목록에 없는 마인크래프트 폴더를 직접 골라요");
			tip.SetToolTip(btnUninstall, "체크한 곳의 Lobby Link 모드 파일을 지워요");
			p.Controls.AddRange(new Control[] { btnUninstall, btnDl, btnAdd, btnRescan });
		}

		void BuildKey(Panel p)
		{
			Head(p, "연동 키를 넣어요", "게임과 로비를 이어 주는 열쇠예요. 지금 몰라도 괜찮아요 — 비워 두고 나중에 게임 안에서 넣을 수 있어요.");
			Lbl(p, "연동 키 (선택)", 10f, true, Theme.Text, 0, 96, 400, 24);
			fKey.SetBounds(0, 124, 736, 44); fKey.Cue = "비워 둬도 돼요";
			p.Controls.Add(fKey);
			Lbl(p, "사이트 → 설정 → 기능 → 마인크래프트 모드 연동 에서 [연동 키 발급]을 누르면 나와요.\r\n나중에 넣으려면 게임 채팅창에  /lobbylink key 키  라고 입력하면 돼요.", 9.5f, false, Theme.Muted, 0, 178, 736, 48);
			btnOpenSite.Text = "사이트 열어서 키 발급받기"; btnOpenSite.Kind = BtnKind.Secondary; btnOpenSite.SetBounds(0, 240, 250, 40);
			btnOpenSite.Click += delegate { try { Process.Start(man != null ? man.Base : Manifest.NormalizeBase(fServer.Text)); } catch (Exception) { } };
			p.Controls.Add(btnOpenSite);
			chkUrl.Text = "모드 설정에 사이트 주소를 미리 저장해요 (권장)"; chkUrl.Checked = true; chkUrl.SetBounds(0, 312, 560, 30);
			p.Controls.Add(chkUrl);
			Lbl(p, "게임을 처음 켰을 때 주소를 따로 입력하지 않아도 바로 연결돼요.", 9f, false, Theme.Muted, 30, 342, 700, 22);
		}

		void BuildConfirm(Panel p)
		{
			Head(p, "이대로 설치할까요?", "아래 내용으로 설치해요. [설치 시작]을 누르면 바로 진행돼요.");
			var card = new RoundPanel { Left = 0, Top = 80, Width = 736, Height = 236 };
			var sc = new Panel { Left = 4, Top = 10, Width = 728, Height = 216, AutoScroll = true, BackColor = Theme.Panel };
			sc.HandleCreated += delegate { Win.DarkScroll(sc); };
			lblSummary.Left = 20; lblSummary.Top = 4; lblSummary.Width = 680; lblSummary.AutoSize = false; lblSummary.Font = Theme.F(10f, false); lblSummary.ForeColor = Theme.Text; lblSummary.UseMnemonic = false;
			sc.Controls.Add(lblSummary); card.Controls.Add(sc);
			p.Controls.Add(card);
			lblWarn.SetBounds(0, 326, 736, 66); lblWarn.Font = Theme.F(9.5f, false); lblWarn.ForeColor = Theme.Warn; lblWarn.UseMnemonic = false;
			p.Controls.Add(lblWarn);
		}

		void BuildRun(Panel p)
		{
			lblRunTitle.SetBounds(0, 0, 736, 32); lblRunTitle.Font = Theme.F(15f, true); lblRunTitle.ForeColor = Theme.Text; lblRunTitle.Text = "설치하는 중…";
			lblRunStatus.SetBounds(0, 36, 736, 24); lblRunStatus.Font = Theme.F(10f, false); lblRunStatus.ForeColor = Theme.Muted;
			bar.SetBounds(0, 72, 736, 10);
			var card = new RoundPanel { Left = 0, Top = 100, Width = 736, Height = 212 };
			log.Multiline = true; log.ReadOnly = true; log.ScrollBars = ScrollBars.Vertical; log.BorderStyle = BorderStyle.None; log.BackColor = Theme.Panel; log.ForeColor = Theme.Text; log.Font = Theme.F(9.5f, false);
			log.SetBounds(16, 14, 704, 184); log.HandleCreated += delegate { Win.DarkScroll(log); };
			card.Controls.Add(log);
			lblResult.SetBounds(0, 322, 736, 70); lblResult.Font = Theme.F(10.5f, false); lblResult.ForeColor = Theme.Text; lblResult.UseMnemonic = false;
			p.Controls.AddRange(new Control[] { lblRunTitle, lblRunStatus, bar, card, lblResult });
		}

		// ============================================================== 이동
		void Go(int p)
		{
			cur = p;
			for (int i = 0; i < pages.Length; i++) pages[i].Visible = i == p;
			steps.Current = p;
			if (p == P_CONFIRM) { BuildSummary(); PreflightCheck(); }
			if (p == P_PICK && needScan && man != null) Rescan();
			else if (p == P_PICK && man == null) { Refill(); }
			UpdateNav();
			if (p == P_SITE) fServer.Box.Focus();
		}

		void UpdateNav()
		{
			Ui(delegate
			{
				btnBack.Visible = cur > 0 && !(cur == P_RUN && !installDone);
				btnBack.Text = cur == P_RUN ? "처음으로" : "이전";
				btnNext.Text = cur == P_CONFIRM ? "설치 시작" : (cur == P_RUN ? "닫기" : "다음");
				bool next = !busy;
				string foot = "";
				if (cur == P_PICK)
				{
					int n = Checked().Count;
					next = next && n > 0;
					foot = busy ? "" : (n > 0 ? n + "곳 선택됨" : "설치할 곳을 하나 이상 선택해 주세요");
				}
				if (cur == P_RUN) next = installDone;
				btnNext.Enabled = next;
				btnBack.Enabled = !busy;
				lblFoot.Text = foot;
				// 목록 화면의 보조 버튼들
				foreach (var c in new Control[] { btnRescan, btnAdd, btnDl, btnUninstall, chkAll }) c.Enabled = !busy;
				fServer.Enabled = !busy; btnCheck.Enabled = !busy;
				list.Enabled = !busy;
			});
		}

		void Next()
		{
			switch (cur)
			{
				case P_SITE:
					if (man != null && Manifest.NormalizeBase(fServer.Text) == verifiedUrl) Go(P_PICK); else CheckSite(true);
					break;
				case P_PICK: Go(P_KEY); break;
				case P_KEY: Go(P_CONFIRM); break;
				case P_CONFIRM: StartInstall(); break;
				case P_RUN: Close(); break;
			}
		}

		void Back()
		{
			if (cur == P_RUN) { installDone = false; needScan = true; Go(P_PICK); return; }
			if (cur > 0) Go(cur - 1);
		}

		// ============================================================== 작업 실행 (화면이 멈추지 않게 따로 돌림)
		void Ui(Action a) { if (IsDisposed || !IsHandleCreated) return; if (InvokeRequired) BeginInvoke(a); else a(); }
		void AppendLog(string s)
		{
			if (capture != null) lock (capture) capture.AppendLine(s);
			Ui(delegate { log.AppendText(s + "\r\n"); });
		}
		void OnProgress(int pct, string text)
		{
			Ui(delegate
			{
				lblRunStatus.Text = text;
				if (cur == P_RUN && instTotal > 0)
				{
					if (pct >= 0) instFrac = Math.Max(instFrac, pct);
					bar.Indeterminate = false;
					bar.Value = (int)((instDone + 0.9 * instFrac / 100.0) / instTotal * 100);
				}
				else if (cur == P_PICK && busy) lblScan.Text = text;
			});
		}
		void SetBusy(bool b) { busy = b; UpdateNav(); }

		void Run(Action work, Action after)
		{
			if (busy) return;
			SetBusy(true);
			var th = new Thread(delegate ()
			{
				try { work(); }
				catch (Exception e) { AppendLog("✖ " + Net.Describe(e)); }
				finally { Ui(delegate { SetBusy(false); if (after != null) after(); }); }
			});
			th.IsBackground = true; th.Start();
		}

		// ============================================================== 1. 사이트
		void SetSite(int state, string icon, string main, string sub)
		{
			lblSiteIcon.Text = state == 1 ? "✔" : (state == 2 ? "✖" : (state == 3 ? "…" : "○"));
			lblSiteIcon.ForeColor = state == 1 ? Theme.Good : (state == 2 ? Theme.Bad : (state == 3 ? Theme.Accent : Theme.Muted));
			lblSiteMain.Text = main; lblSiteSub.Text = sub;
		}

		void CheckSite(bool thenNext)
		{
			string url = fServer.Text.Trim();
			if (url.Length == 0) { SetSite(2, "", "주소가 비어 있어요", "사이트 주소를 넣어 주세요."); return; }
			SetSite(3, "", "연결하는 중…", url);
			bool ok = false;
			Run(delegate
			{
				Manifest m = null; string err = null;
				try { m = Manifest.Load(url); } catch (Exception e) { err = Net.Describe(e); }
				man = m;
				if (m != null)
				{
					ok = true; Settings.SaveServer(m.Base); verifiedUrl = m.Base; needScan = true;
					Ui(delegate
					{
						fServer.Text = m.Base;
						SetSite(1, "", "연결됐어요", "모드 v" + m.Version + "  ·  지원하는 마크 버전: " + m.Supported());
					});
				}
				else
				{
					verifiedUrl = "";
					Ui(delegate { SetSite(2, "", "연결하지 못했어요", err); });
				}
			}, delegate { if (ok && thenNext) Go(P_PICK); });
		}

		// ============================================================== 2. 설치할 곳
		void Rescan()
		{
			lblScan.Text = "런처를 찾는 중…"; lblScan.Visible = true; lblScan.BringToFront();
			Run(delegate { ScanAndFill(); }, delegate { needScan = false; Refill(); });
		}

		void ScanAndFill()
		{
			Core.Progress(-1, "런처를 찾는 중…");
			var found = Detector.All();
			foreach (var t in manual) if (!found.Any(x => x.Key == t.Key)) found.Add(t);
			foreach (var t in found) t.Evaluate(man);
			targets = found;
		}

		bool ShowIt(Target t)
		{
			if (chkAll.Checked) return true;
			if (t.State == St.Unsupported && t.Loader != "fabric") return false;
			if (t.State == St.NoLoader && t.Mc != null && man != null && man.Pick(t.Mc) == null) return false;
			return true;
		}

		void Refill()
		{
			list.SuspendLayout();
			foreach (Control c in list.Controls.Cast<Control>().ToList()) { list.Controls.Remove(c); c.Dispose(); }
			var order = targets.OrderBy(t => t.Info ? 2 : (t.Selectable ? 0 : 1)).ThenBy(t => t.Client).ThenBy(t => t.Name).ToList();
			int shown = 0;
			foreach (var t in order)
			{
				if (!ShowIt(t)) continue;
				var card = new TargetCard(t) { Width = list.ClientSize.Width - 4, Margin = new Padding(0, 0, 0, 10) };
				card.Checked = t.Recommended;
				card.CheckedChanged += delegate { UpdateNav(); };
				tip.SetToolTip(card, t.Status);
				list.Controls.Add(card);
				shown++;
			}
			list.ResumeLayout(true);
			if (list.VerticalScroll.Visible) foreach (Control c in list.Controls) c.Width = list.ClientSize.Width - 6;
			lblScan.Visible = shown == 0;
			list.Visible = shown > 0;
			if (shown == 0)
			{
				lblScan.Text = man == null ? "먼저 사이트에 연결해 주세요." : "설치할 수 있는 곳을 찾지 못했어요.\r\n[폴더 직접 추가]로 마인크래프트 폴더를 골라 주세요.\r\n(‘모든 프로필 보기’를 켜면 지원하지 않는 곳도 보여요)";
				lblScan.BringToFront();
			}
			UpdateNav();
		}

		List<Target> Checked()
		{
			var r = new List<Target>();
			foreach (Control c in list.Controls) { var tc = c as TargetCard; if (tc != null && tc.Checked) r.Add(tc.T); }
			return r;
		}

		void AddFolder()
		{
			using (var dlg = new FolderBrowserDialog())
			{
				dlg.Description = "게임 폴더(그 안에 mods 폴더가 있는 폴더) 또는 mods 폴더를 골라 주세요.";
				if (dlg.ShowDialog(this) != DialogResult.OK) return;
				string dir = dlg.SelectedPath.TrimEnd('\\');
				if (Path.GetFileName(dir).Equals("mods", StringComparison.OrdinalIgnoreCase)) dir = Path.GetDirectoryName(dir);
				var t = new Target { Client = "직접 고른 폴더", Name = Path.GetFileName(dir), GameDir = dir, Source = "직접 선택", Loader = "fabric" };
				t.Mc = Detector.GuessMc(dir);
				if (t.Mc == null)
				{
					if (man == null) { Dlg.Info(this, "버전 필요", "마크 버전을 알 수 없어요. 먼저 사이트에 연결한 뒤 다시 추가해 주세요."); return; }
					string v = Dlg.Pick(this, "마크 버전 선택", "이 폴더의 마크 버전을 알아내지 못했어요.\r\n이 폴더로 실행하는 마크 버전을 골라 주세요. (모드 로더는 Fabric 으로 봐요)", man.Builds.Select(b => b.Mc).OrderBy(x => x, new VerComparer()));
					if (v == null) return;
					t.Mc = v;
				}
				manual.RemoveAll(x => x.Key == t.Key); manual.Add(t);
			}
			Rescan();
		}

		void DownloadOnly()
		{
			if (man == null) { Dlg.Info(this, "사이트 연결 필요", "먼저 사이트에 연결해 주세요."); return; }
			string mc = Dlg.Pick(this, "마크 버전 선택", "받을 모드의 마크 버전을 골라 주세요.\r\nLobby Link 모드와 Fabric API 두 파일을 다운로드 폴더에 받아 열어 드려요.", man.Builds.Select(b => b.Mc).OrderBy(x => x, new VerComparer()));
			if (mc == null) return;
			capture = new StringBuilder();
			lblScan.Text = "파일을 받는 중…"; lblScan.Visible = true; lblScan.BringToFront();
			string dirOut = null;
			Run(delegate
			{
				dirOut = Core.DownloadOnly(mc, man);
				try { if (dirOut != null) Process.Start("explorer.exe", "\"" + dirOut + "\""); } catch (Exception) { }
			}, delegate
			{
				string msg; lock (capture) msg = capture.ToString().Trim(); capture = null;
				Refill();
				Dlg.Info(this, "파일만 받기", msg.Length > 0 ? msg : "끝났어요.");
			});
		}

		void UninstallSelected()
		{
			var sel = Checked();
			if (sel.Count == 0) { Dlg.Info(this, "선택 없음", "모드를 지울 곳을 목록에서 체크해 주세요."); return; }
			if (!Dlg.Ask(this, "모드 삭제", "선택한 " + sel.Count + "곳에서 Lobby Link 모드 파일을 지워요.\r\n(설정 파일과 Fabric API 는 그대로 둬요)\r\n\r\n계속할까요?", "삭제", "취소", true)) return;
			capture = new StringBuilder();
			lblScan.Text = "삭제하는 중…"; lblScan.Visible = true; lblScan.BringToFront();
			Run(delegate
			{
				foreach (var t in sel)
				{
					try { Core.Uninstall(t); }
					catch (Exception e) { AppendLog("✖ " + t.Client + " / " + t.Name + ": " + Net.Describe(e)); }
				}
				ScanAndFill();
			}, delegate
			{
				string msg; lock (capture) msg = capture.ToString().Trim(); capture = null;
				needScan = false; Refill();
				Dlg.Info(this, "삭제 결과", msg.Length > 0 ? msg : "끝났어요.");
			});
		}

		// ============================================================== 4. 확인
		void BuildSummary()
		{
			var sel = Checked();
			var sb = new StringBuilder();
			sb.Append("사이트   " + (man != null ? man.Base : "") + "   (모드 v" + (man != null ? man.Version : "") + ")\r\n");
			sb.Append("연동 키   " + (fKey.Text.Trim().Length > 0 ? "입력함 (모드 설정에 저장해요)" : "비워 둠 (나중에 게임 안에서 입력)") + "\r\n");
			sb.Append("주소 저장   " + (chkUrl.Checked ? "모드 설정에 미리 넣어 둬요" : "저장하지 않아요") + "\r\n\r\n");
			sb.Append("설치할 곳 " + sel.Count + "곳\r\n");
			foreach (var t in sel)
				sb.Append("\r\n  ▸  " + t.Client + "  ·  " + t.Name + "   (마크 " + t.Mc + ")\r\n        " + t.Status + "\r\n");
			lblSummary.Text = sb.ToString();
			lblSummary.Height = TextRenderer.MeasureText(lblSummary.Text, lblSummary.Font, new Size(lblSummary.Width, 0), TextFormatFlags.WordBreak | TextFormatFlags.NoPadding).Height + 12;

			// 같은 게임 폴더를 마크 버전이 다른 프로필이 같이 쓰는 경우 경고
			var shared = sel.Where(t => targets.Any(o => o != t && o.GameDir.Equals(t.GameDir, StringComparison.OrdinalIgnoreCase) && o.Mc != t.Mc && !string.IsNullOrEmpty(o.Mc) && o.Loader == "fabric")).ToList();
			lblWarn.Text = shared.Count > 0
				? "※ 같은 게임 폴더를 마크 버전이 다른 프로필도 같이 써요 (" + string.Join(", ", shared.Select(t => t.Name).Distinct().ToArray()) + ").\r\n   그 프로필로 실행하면 모드가 안 맞다는 오류가 날 수 있어요."
				: "";
		}

		/// <summary>마인크래프트 · 런처가 켜져 있으면 미리 알려 줌 (설치가 막히기 전에)</summary>
		void PreflightCheck()
		{
			var sel = Checked();
			bool running = false, launcher = false;
			var th = new Thread(delegate ()
			{
				try
				{
					running = sel.Any(t => Core.GameRunningIn(t.GameDir));
					launcher = sel.Any(t => t.CanInstallLoader) && Core.LauncherRunning();
				}
				catch (Exception) { }
				Ui(delegate
				{
					if (cur != P_CONFIRM) return;
					string w = lblWarn.Text;
					if (running) w += (w.Length > 0 ? "\r\n" : "") + "※ 마인크래프트가 켜져 있어요. 끈 뒤에 [설치 시작]을 눌러 주세요.";
					if (launcher) w += (w.Length > 0 ? "\r\n" : "") + "※ 마인크래프트 런처가 켜져 있어요. 작업표시줄 아이콘까지 완전히 끈 뒤에 눌러 주세요.";
					lblWarn.Text = w;
				});
			});
			th.IsBackground = true; th.Start();
		}

		// ============================================================== 5. 설치
		void StartInstall()
		{
			var sel = Checked();
			if (man == null || sel.Count == 0) { Go(P_PICK); return; }
			var opts = new Options { Key = fKey.Text.Trim(), SetUrl = chkUrl.Checked };
			installDone = false; instTotal = sel.Count; instDone = 0; instFrac = 0;
			log.Clear(); lblResult.Text = ""; lblResult.ForeColor = Theme.Text;
			lblRunTitle.Text = "설치하는 중…"; lblRunStatus.Text = "준비하는 중…";
			bar.Value = 0; bar.Indeterminate = true;
			Go(P_RUN);
			int ok = 0, fail = 0;
			var failed = new List<string>();
			Run(delegate
			{
				foreach (var t in sel)
				{
					instFrac = 0;
					AppendLog("──────── " + t.Client + " · " + t.Name);
					try { Core.Install(t, man, opts); ok++; }
					catch (Exception e) { fail++; failed.Add(t.Client + " / " + t.Name); AppendLog("✖ " + Net.Describe(e)); }
					instDone++;
					Ui(delegate { bar.Indeterminate = false; bar.Value = (int)(instDone * 100.0 / instTotal); });
				}
				AppendLog(string.Format("== 끝: 성공 {0}곳, 실패 {1}곳", ok, fail));
				try { ScanAndFill(); } catch (Exception) { }
			}, delegate
			{
				installDone = true; needScan = false;
				bar.Indeterminate = false; bar.Value = 100;
				if (fail == 0)
				{
					lblRunTitle.Text = "설치가 끝났어요!";
					lblRunStatus.Text = "성공 " + ok + "곳";
					lblResult.ForeColor = Theme.Good;
					lblResult.Text = "✔ 마인크래프트를 (켜져 있었다면 껐다가) 다시 실행하세요.\r\n게임 안 채팅창에  /lobbylink status  를 입력하면 연결 상태를 볼 수 있어요." + (opts.Key.Length == 0 ? "\r\n연동 키는  /lobbylink key 키  로 넣으면 돼요." : "");
				}
				else
				{
					lblRunTitle.Text = ok > 0 ? "일부만 설치됐어요" : "설치하지 못했어요";
					lblRunStatus.Text = "성공 " + ok + "곳 · 실패 " + fail + "곳";
					lblResult.ForeColor = Theme.Bad;
					lblResult.Text = "✖ 실패한 곳: " + string.Join(", ", failed.ToArray()) + "\r\n위 기록에서 이유를 확인한 뒤 [처음으로]를 눌러 다시 시도해 주세요.";
				}
				UpdateNav();
			});
		}

		protected override bool ProcessCmdKey(ref Message msg, Keys keyData)
		{
			if (keyData == Keys.Enter && !(ActiveControl is FlatBtn) && !(ActiveControl is ModernCheck) && cur != P_RUN && btnNext.Enabled && btnNext.Visible) { btnNext.PerformClick(); return true; }
			return base.ProcessCmdKey(ref msg, keyData);
		}
	}

	/// <summary>마지막으로 쓴 사이트 주소 기억</summary>
	static class Settings
	{
		public static string LoadServer()
		{
			try { return J.S(J.ParseFile(Env.SettingsFile), "server"); } catch (Exception) { return ""; }
		}
		public static void SaveServer(string url)
		{
			try
			{
				Directory.CreateDirectory(Path.GetDirectoryName(Env.SettingsFile));
				File.WriteAllText(Env.SettingsFile, J.Dump(new Dictionary<string, object> { { "server", url } }), new UTF8Encoding(false));
			}
			catch (Exception) { }
		}
	}
}
