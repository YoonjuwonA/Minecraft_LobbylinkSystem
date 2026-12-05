// 설치 프로그램의 모양: 색 · 글꼴 · 직접 그리는 버튼 / 입력칸 / 카드 / 진행바 · 어두운 대화상자
// (WinForms 기본 컨트롤은 밋밋해서, 사이트와 같은 어두운 노랑 톤으로 직접 그려요)
using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Linq;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace LobbyLinkInstaller
{
	static class Theme
	{
		public static readonly Color Bg = Color.FromArgb(18, 16, 10);
		public static readonly Color Panel = Color.FromArgb(28, 24, 12);
		public static readonly Color PanelHi = Color.FromArgb(40, 34, 16);
		public static readonly Color Line = Color.FromArgb(72, 62, 28);
		public static readonly Color Text = Color.FromArgb(242, 236, 208);
		public static readonly Color Muted = Color.FromArgb(158, 150, 115);
		public static readonly Color Accent = Color.FromArgb(255, 213, 74);
		public static readonly Color AccentHi = Color.FromArgb(255, 228, 128);
		public static readonly Color AccentDown = Color.FromArgb(226, 186, 56);
		public static readonly Color AccentText = Color.FromArgb(26, 21, 0);
		public static readonly Color Good = Color.FromArgb(123, 216, 143);
		public static readonly Color Warn = Color.FromArgb(255, 180, 84);
		public static readonly Color Bad = Color.FromArgb(255, 122, 107);

		static readonly Dictionary<string, Font> fonts = new Dictionary<string, Font>();
		public static Font F(float size, bool bold)
		{
			string k = size.ToString(System.Globalization.CultureInfo.InvariantCulture) + (bold ? "b" : "r");
			Font f;
			if (!fonts.TryGetValue(k, out f)) { f = new Font("Malgun Gothic", size, bold ? FontStyle.Bold : FontStyle.Regular, GraphicsUnit.Point); fonts[k] = f; }
			return f;
		}
	}

	static class Win
	{
		[DllImport("dwmapi.dll")] static extern int DwmSetWindowAttribute(IntPtr h, int attr, ref int v, int size);
		[DllImport("uxtheme.dll", CharSet = CharSet.Unicode)] static extern int SetWindowTheme(IntPtr h, string app, string idlist);
		[DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern IntPtr SendMessage(IntPtr h, int msg, IntPtr w, string l);

		/// <summary>제목 표시줄을 어둡게 (Windows 10 1903 이상 · 안 되면 그냥 넘어감)</summary>
		public static void DarkTitle(IntPtr h)
		{
			try
			{
				int v = 1;
				if (DwmSetWindowAttribute(h, 20, ref v, 4) != 0) DwmSetWindowAttribute(h, 19, ref v, 4);
				int cap = 18 | (16 << 8) | (10 << 16);   // COLORREF (Windows 11)
				DwmSetWindowAttribute(h, 35, ref cap, 4);
				int txt = 242 | (236 << 8) | (208 << 16);
				DwmSetWindowAttribute(h, 36, ref txt, 4);
			}
			catch (Exception) { }
		}
		public static void DarkScroll(Control c) { try { SetWindowTheme(c.Handle, "DarkMode_Explorer", null); } catch (Exception) { } }
		public static void Cue(TextBox t, string s) { try { SendMessage(t.Handle, 0x1501, IntPtr.Zero, s); } catch (Exception) { } }
	}

	static class Gfx
	{
		public static GraphicsPath Round(RectangleF r, float rad)
		{
			var p = new GraphicsPath();
			float d = rad * 2;
			if (d > r.Height) d = r.Height;
			if (d > r.Width) d = r.Width;
			if (d <= 0) { p.AddRectangle(r); return p; }
			p.AddArc(r.X, r.Y, d, d, 180, 90);
			p.AddArc(r.Right - d, r.Y, d, d, 270, 90);
			p.AddArc(r.Right - d, r.Bottom - d, d, d, 0, 90);
			p.AddArc(r.X, r.Bottom - d, d, d, 90, 90);
			p.CloseFigure();
			return p;
		}

		public static void FillRound(Graphics g, RectangleF r, float rad, Color fill, Color? border)
		{
			g.SmoothingMode = SmoothingMode.AntiAlias;
			using (var p = Round(r, rad))
			{
				if (fill != Color.Transparent) using (var b = new SolidBrush(fill)) g.FillPath(b, p);
				if (border.HasValue) using (var pen = new Pen(border.Value, 1f)) g.DrawPath(pen, p);
			}
		}

		public static void Check(Graphics g, RectangleF box, Color c)
		{
			g.SmoothingMode = SmoothingMode.AntiAlias;
			using (var pen = new Pen(c, 2.4f) { StartCap = LineCap.Round, EndCap = LineCap.Round, LineJoin = LineJoin.Round })
			{
				float x = box.X, y = box.Y, w = box.Width, h = box.Height;
				g.DrawLines(pen, new[] { new PointF(x + w * 0.24f, y + h * 0.54f), new PointF(x + w * 0.43f, y + h * 0.72f), new PointF(x + w * 0.76f, y + h * 0.32f) });
			}
		}

		public const TextFormatFlags Line1 = TextFormatFlags.NoPadding | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix;

		public static void Text(Graphics g, string s, Font f, Rectangle r, Color c, TextFormatFlags extra)
		{
			TextRenderer.DrawText(g, s ?? "", f, r, c, Line1 | extra);
		}
		public static int TextWidth(string s, Font f) { return TextRenderer.MeasureText(s ?? "", f, new Size(2000, 100), TextFormatFlags.NoPadding | TextFormatFlags.SingleLine).Width; }
		public static Color BackOf(Control c) { return c.Parent != null ? c.Parent.BackColor : Theme.Bg; }
	}

	/// <summary>모든 창의 바탕: 어두운 배경 · 어두운 제목 표시줄</summary>
	class BaseForm : Form
	{
		public BaseForm()
		{
			BackColor = Theme.Bg; ForeColor = Theme.Text; Font = Theme.F(9.5f, false);
			DoubleBuffered = true;
		}
		protected override void OnHandleCreated(EventArgs e) { base.OnHandleCreated(e); Win.DarkTitle(Handle); }
	}

	// ====================================================================== 버튼
	enum BtnKind { Primary, Secondary, Ghost, Danger }

	class FlatBtn : Control
	{
		public BtnKind Kind = BtnKind.Secondary;
		bool hover, down;

		public FlatBtn()
		{
			SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw | ControlStyles.Selectable, true);
			Height = 40; Font = Theme.F(9.5f, false); TabStop = true; Cursor = Cursors.Hand;
		}
		public DialogResult Result = DialogResult.None;   // 대화상자에서 누르면 창을 이 결과로 닫아요
		protected override void OnClick(EventArgs e) { base.OnClick(e); if (Result != DialogResult.None) { var f = FindForm(); if (f != null) f.DialogResult = Result; } }
		public void PerformClick() { if (Enabled && Visible) OnClick(EventArgs.Empty); }
		protected override void OnMouseEnter(EventArgs e) { hover = true; Invalidate(); base.OnMouseEnter(e); }
		protected override void OnMouseLeave(EventArgs e) { hover = false; down = false; Invalidate(); base.OnMouseLeave(e); }
		protected override void OnMouseDown(MouseEventArgs e) { down = true; Invalidate(); base.OnMouseDown(e); }
		protected override void OnMouseUp(MouseEventArgs e) { down = false; Invalidate(); base.OnMouseUp(e); }
		protected override void OnEnabledChanged(EventArgs e) { Cursor = Enabled ? Cursors.Hand : Cursors.Default; Invalidate(); base.OnEnabledChanged(e); }
		protected override void OnTextChanged(EventArgs e) { Invalidate(); base.OnTextChanged(e); }
		protected override void OnGotFocus(EventArgs e) { Invalidate(); base.OnGotFocus(e); }
		protected override void OnLostFocus(EventArgs e) { Invalidate(); base.OnLostFocus(e); }
		protected override bool IsInputKey(Keys k) { return k == Keys.Enter || k == Keys.Space || base.IsInputKey(k); }
		protected override void OnKeyDown(KeyEventArgs e)
		{
			if (e.KeyCode == Keys.Space || e.KeyCode == Keys.Enter) { e.Handled = true; OnClick(EventArgs.Empty); }
			base.OnKeyDown(e);
		}

		protected override void OnPaint(PaintEventArgs e)
		{
			var g = e.Graphics;
			g.Clear(Gfx.BackOf(this));
			var r = new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f);
			Color fill, txt; Color? border = null;
			bool bold = false;
			if (!Enabled)
			{
				fill = Kind == BtnKind.Primary ? Color.FromArgb(52, 46, 24) : (Kind == BtnKind.Ghost || Kind == BtnKind.Danger ? Color.Transparent : Theme.Panel);
				txt = Color.FromArgb(104, 98, 76);
				if (Kind == BtnKind.Secondary) border = Color.FromArgb(52, 46, 24);
			}
			else switch (Kind)
				{
					case BtnKind.Primary:
						fill = down ? Theme.AccentDown : (hover ? Theme.AccentHi : Theme.Accent); txt = Theme.AccentText; bold = true; break;
					case BtnKind.Ghost:
						fill = hover ? Theme.PanelHi : Color.Transparent; txt = hover ? Theme.Text : Theme.Muted; break;
					case BtnKind.Danger:
						fill = hover ? Color.FromArgb(60, 30, 24) : Color.Transparent; txt = Theme.Bad; break;
					default:
						fill = down ? Theme.PanelHi : (hover ? Theme.PanelHi : Theme.Panel); txt = Theme.Text; border = hover ? Theme.Accent : Theme.Line; break;
				}
			Gfx.FillRound(g, r, 10, fill, border);
			if (Focused && Enabled && Kind != BtnKind.Primary) Gfx.FillRound(g, new RectangleF(2.5f, 2.5f, Width - 5.5f, Height - 5.5f), 8, Color.Transparent, Color.FromArgb(120, Theme.Accent));
			Gfx.Text(g, Text, bold ? Theme.F(Font.SizeInPoints, true) : Font, new Rectangle(6, 0, Width - 12, Height), txt, TextFormatFlags.HorizontalCenter);
		}
	}

	// ====================================================================== 단계 표시줄
	class StepBar : Control
	{
		public string[] Steps = new string[0];
		int cur;
		public int Current { get { return cur; } set { cur = value; Invalidate(); } }

		public StepBar() { SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true); Height = 56; }

		protected override void OnPaint(PaintEventArgs e)
		{
			var g = e.Graphics;
			g.Clear(Gfx.BackOf(this));
			g.SmoothingMode = SmoothingMode.AntiAlias;
			int n = Steps.Length; if (n == 0) return;
			float cell = Width / (float)n; const float d = 26f; const float cy = 15f;
			for (int i = 0; i < n; i++)
			{
				float cx = cell * i + cell / 2f;
				if (i > 0)
				{
					float px = cell * (i - 1) + cell / 2f;
					using (var pen = new Pen(i <= cur ? Theme.Accent : Theme.Line, 2f)) g.DrawLine(pen, px + d / 2 + 8, cy, cx - d / 2 - 8, cy);
				}
				var circle = new RectangleF(cx - d / 2, cy - d / 2, d, d);
				if (i < cur)
				{
					using (var b = new SolidBrush(Theme.Accent)) g.FillEllipse(b, circle);
					Gfx.Check(g, new RectangleF(circle.X + 4, circle.Y + 4, d - 8, d - 8), Theme.AccentText);
				}
				else if (i == cur)
				{
					using (var glow = new SolidBrush(Color.FromArgb(46, Theme.Accent))) g.FillEllipse(glow, circle.X - 4, circle.Y - 4, d + 8, d + 8);
					using (var b = new SolidBrush(Theme.Accent)) g.FillEllipse(b, circle);
					Gfx.Text(g, (i + 1).ToString(), Theme.F(9.5f, true), Rectangle.Round(circle), Theme.AccentText, TextFormatFlags.HorizontalCenter);
				}
				else
				{
					using (var pen = new Pen(Theme.Line, 1.5f)) g.DrawEllipse(pen, circle.X + 0.75f, circle.Y + 0.75f, d - 1.5f, d - 1.5f);
					Gfx.Text(g, (i + 1).ToString(), Theme.F(9.5f, false), Rectangle.Round(circle), Theme.Muted, TextFormatFlags.HorizontalCenter);
				}
				Gfx.Text(g, Steps[i], Theme.F(9f, i == cur), new Rectangle((int)(cx - cell / 2), 34, (int)cell, 20), i == cur ? Theme.Text : Theme.Muted, TextFormatFlags.HorizontalCenter);
			}
		}
	}

	// ====================================================================== 둥근 판 · 체크 · 입력칸 · 진행바
	class RoundPanel : Panel
	{
		public int Radius = 14;
		public Color? Border = Theme.Line;
		public RoundPanel()
		{
			SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
			BackColor = Theme.Panel;
		}
		protected override void OnPaint(PaintEventArgs e)
		{
			e.Graphics.Clear(Gfx.BackOf(this));
			Gfx.FillRound(e.Graphics, new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f), Radius, BackColor, Border);
		}
	}

	class ModernCheck : Control
	{
		bool chk, hover;
		public event EventHandler CheckedChanged;
		public bool Checked { get { return chk; } set { if (chk == value) return; chk = value; Invalidate(); if (CheckedChanged != null) CheckedChanged(this, EventArgs.Empty); } }
		public ModernCheck() { SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw | ControlStyles.Selectable, true); Height = 28; Cursor = Cursors.Hand; TabStop = true; Font = Theme.F(9.5f, false); }
		protected override void OnMouseEnter(EventArgs e) { hover = true; Invalidate(); base.OnMouseEnter(e); }
		protected override void OnMouseLeave(EventArgs e) { hover = false; Invalidate(); base.OnMouseLeave(e); }
		protected override void OnMouseUp(MouseEventArgs e) { if (e.Button == MouseButtons.Left && ClientRectangle.Contains(e.Location) && Enabled) Checked = !Checked; base.OnMouseUp(e); }
		protected override void OnEnabledChanged(EventArgs e) { Invalidate(); base.OnEnabledChanged(e); }
		protected override void OnTextChanged(EventArgs e) { Invalidate(); base.OnTextChanged(e); }
		protected override bool IsInputKey(Keys k) { return k == Keys.Space || base.IsInputKey(k); }
		protected override void OnKeyDown(KeyEventArgs e) { if (e.KeyCode == Keys.Space) { Checked = !Checked; e.Handled = true; } base.OnKeyDown(e); }
		protected override void OnGotFocus(EventArgs e) { Invalidate(); base.OnGotFocus(e); }
		protected override void OnLostFocus(EventArgs e) { Invalidate(); base.OnLostFocus(e); }
		protected override void OnPaint(PaintEventArgs e)
		{
			var g = e.Graphics; g.Clear(Gfx.BackOf(this));
			var box = new RectangleF(1, (Height - 20) / 2f, 20, 20);
			if (chk) { Gfx.FillRound(g, box, 6, Enabled ? Theme.Accent : Color.FromArgb(120, 100, 40), null); Gfx.Check(g, box, Theme.AccentText); }
			else Gfx.FillRound(g, box, 6, Theme.Panel, Focused ? Theme.Accent : (hover ? Theme.Accent : Theme.Line));
			Gfx.Text(g, Text, Font, new Rectangle(30, 0, Width - 30, Height), Enabled ? Theme.Text : Theme.Muted, 0);
		}
	}

	class Field : Control
	{
		public TextBox Box = new TextBox();
		bool focus;
		string cue = "";
		public string Cue { get { return cue; } set { cue = value ?? ""; if (Box.IsHandleCreated) Win.Cue(Box, cue); } }

		public Field()
		{
			SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
			Height = 44; Cursor = Cursors.IBeam;
			Box.BorderStyle = BorderStyle.None; Box.BackColor = Theme.Panel; Box.ForeColor = Theme.Text; Box.Font = Theme.F(10.5f, false);
			Box.GotFocus += delegate { focus = true; Invalidate(); };
			Box.LostFocus += delegate { focus = false; Invalidate(); };
			Box.HandleCreated += delegate { if (cue.Length > 0) Win.Cue(Box, cue); };
			Controls.Add(Box);
		}
		public override string Text { get { return Box.Text; } set { Box.Text = value ?? ""; } }
		protected override void OnEnabledChanged(EventArgs e) { Box.Enabled = Enabled; Invalidate(); base.OnEnabledChanged(e); }
		protected override void OnLayout(LayoutEventArgs e) { base.OnLayout(e); Box.Left = 14; Box.Width = Math.Max(10, Width - 28); Box.Top = (Height - Box.Height) / 2; }
		protected override void OnMouseDown(MouseEventArgs e) { Box.Focus(); base.OnMouseDown(e); }
		protected override void OnPaint(PaintEventArgs e)
		{
			e.Graphics.Clear(Gfx.BackOf(this));
			Gfx.FillRound(e.Graphics, new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f), 10, Theme.Panel, focus ? Theme.Accent : Theme.Line);
		}
	}

	class ProgBar : Control
	{
		int val; bool indet; float ph; Timer tm;
		public int Value { get { return val; } set { val = Math.Max(0, Math.Min(100, value)); Invalidate(); } }
		public bool Indeterminate
		{
			get { return indet; }
			set
			{
				indet = value; Invalidate();
				if (value && tm == null) { tm = new Timer { Interval = 30 }; tm.Tick += delegate { ph += 0.018f; if (ph > 1.6f) ph = 0; Invalidate(); }; }
				if (tm != null) tm.Enabled = value;
			}
		}
		public ProgBar() { SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true); Height = 10; }
		protected override void Dispose(bool disposing) { if (disposing && tm != null) tm.Dispose(); base.Dispose(disposing); }
		protected override void OnPaint(PaintEventArgs e)
		{
			var g = e.Graphics; g.Clear(Gfx.BackOf(this));
			var track = new RectangleF(0, 0, Width - 1, Height - 1);
			Gfx.FillRound(g, track, Height / 2f, Theme.Panel, Theme.Line);
			float w = track.Width;
			RectangleF fill;
			if (indet) { float seg = w * 0.3f; float x = (ph - 0.3f) * w; float l = Math.Max(0, x), r = Math.Min(w, x + seg); if (r <= l) return; fill = new RectangleF(l, 0, r - l, track.Height); }
			else { if (val <= 0) return; fill = new RectangleF(0, 0, Math.Max(track.Height, w * val / 100f), track.Height); }
			Gfx.FillRound(g, fill, Height / 2f, Theme.Accent, null);
		}
	}

	// ====================================================================== 설치할 곳 카드
	class TargetCard : Control
	{
		public readonly Target T;
		bool chk, hover;
		public event EventHandler CheckedChanged;
		public bool Checked { get { return chk; } set { if (chk == value) return; chk = value; Invalidate(); if (CheckedChanged != null) CheckedChanged(this, EventArgs.Empty); } }

		public TargetCard(Target t)
		{
			T = t;
			SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
			Height = 78; Cursor = t.Selectable ? Cursors.Hand : Cursors.Default;
		}
		protected override void OnMouseEnter(EventArgs e) { hover = true; Invalidate(); base.OnMouseEnter(e); }
		protected override void OnMouseLeave(EventArgs e) { hover = false; Invalidate(); base.OnMouseLeave(e); }
		protected override void OnEnabledChanged(EventArgs e) { Invalidate(); base.OnEnabledChanged(e); }
		protected override void OnMouseUp(MouseEventArgs e) { if (e.Button == MouseButtons.Left && ClientRectangle.Contains(e.Location) && Enabled && T.Selectable) Checked = !Checked; base.OnMouseUp(e); }

		public static void Badge(Target t, out string text, out Color c)
		{
			switch (t.State)
			{
				case St.Ready: text = "설치 가능"; c = Theme.Accent; break;
				case St.NeedLoader: text = "Fabric 같이 설치"; c = Theme.Accent; break;
				case St.Update: text = "업데이트"; c = Theme.Warn; break;
				case St.UpToDate: text = "최신"; c = Theme.Good; break;
				case St.Info: text = "수동 설치"; c = Theme.Muted; break;
				case St.Unsupported: text = "지원 안 함"; c = Theme.Bad; break;
				case St.NoLoader: text = "Fabric 아님"; c = Theme.Bad; break;
				default: text = "확인 필요"; c = Theme.Muted; break;
			}
		}

		protected override void OnPaint(PaintEventArgs e)
		{
			var g = e.Graphics; g.Clear(Gfx.BackOf(this));
			bool sel = T.Selectable;
			Color fill = chk ? Color.FromArgb(46, 39, 15) : (hover && sel && Enabled ? Theme.PanelHi : Theme.Panel);
			Color border = chk ? Theme.Accent : (hover && sel && Enabled ? Color.FromArgb(120, Theme.Accent) : Theme.Line);
			Gfx.FillRound(g, new RectangleF(0.5f, 0.5f, Width - 1.5f, Height - 1.5f), 14, fill, border);

			var box = new RectangleF(20, (Height - 24) / 2f, 24, 24);
			if (sel)
			{
				if (chk) { Gfx.FillRound(g, box, 7, Theme.Accent, null); Gfx.Check(g, box, Theme.AccentText); }
				else Gfx.FillRound(g, box, 7, Theme.Bg, Theme.Line);
			}
			else
			{
				Gfx.FillRound(g, box, 7, Color.Transparent, Color.FromArgb(60, 54, 30));
				using (var pen = new Pen(Color.FromArgb(90, 82, 52), 2f)) g.DrawLine(pen, box.X + 7, box.Y + 12, box.Right - 7, box.Y + 12);
			}

			string badge; Color bc; Badge(T, out badge, out bc);
			var bf = Theme.F(8.5f, true);
			int bw = Gfx.TextWidth(badge, bf) + 22;
			var pill = new RectangleF(Width - 18 - bw, 12, bw, 24);
			Gfx.FillRound(g, pill, 12, Color.FromArgb(Enabled ? 40 : 20, bc), null);
			Gfx.Text(g, badge, bf, Rectangle.Round(pill), Enabled ? bc : Theme.Muted, TextFormatFlags.HorizontalCenter);

			int x = 62;
			Color main = sel && Enabled ? Theme.Text : Theme.Muted;
			string title = T.Client + "  ·  " + T.Name;
			Gfx.Text(g, title, Theme.F(10.5f, true), new Rectangle(x, 10, (int)pill.X - x - 10, 24), main, 0);
			string meta = "마크 " + (T.Mc ?? "?") + "   ·   " + Target.LoaderText(T.Loader) + (T.LoaderVer.Length > 0 ? " " + T.LoaderVer : "");
			if (T.Info) meta = "런처에서 고른 버전을 알 수 없어요";
			Gfx.Text(g, meta, Theme.F(9f, false), new Rectangle(x, 33, Width - x - 18, 20), Theme.Muted, 0);
			Color sc = T.State == St.UpToDate ? Theme.Good : (T.State == St.Unsupported || T.State == St.NoLoader ? Theme.Bad : (T.State == St.Info || T.State == St.Unknown ? Theme.Muted : Theme.Text));
			Gfx.Text(g, T.Status, Theme.F(8.5f, false), new Rectangle(x, 53, Width - x - 18, 18), Enabled ? Color.FromArgb(220, sc) : Theme.Muted, 0);
		}
	}

	// ====================================================================== 어두운 대화상자
	static class Dlg
	{
		static Label MakeMsg(string msg, int width, int top, out int height)
		{
			var f = Theme.F(10f, false);
			height = TextRenderer.MeasureText(msg ?? "", f, new Size(width, 0), TextFormatFlags.WordBreak | TextFormatFlags.NoPadding).Height + 4;
			return new Label { Text = msg, Font = f, ForeColor = Theme.Text, Left = 28, Top = top, Width = width, Height = height, AutoSize = false, UseMnemonic = false };
		}

		static BaseForm Shell(string title, int width)
		{
			var f = new BaseForm { Text = title, FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false, ShowInTaskbar = false, StartPosition = FormStartPosition.CenterParent, ClientSize = new Size(width, 160) };
			return f;
		}

		/// <summary>예 / 아니오 질문. 예면 true</summary>
		public static bool Ask(IWin32Window owner, string title, string msg, string ok, string cancel, bool danger)
		{
			using (var f = Shell(title, 480))
			{
				int h; var lb = MakeMsg(msg, 424, 28, out h); f.Controls.Add(lb);
				var bOk = new FlatBtn { Text = ok, Kind = danger ? BtnKind.Danger : BtnKind.Primary, Width = 120, Left = f.ClientSize.Width - 28 - 120, Top = 28 + h + 26, Result = DialogResult.OK };
				var bNo = new FlatBtn { Text = cancel, Kind = BtnKind.Secondary, Width = 96, Left = bOk.Left - 10 - 96, Top = bOk.Top, Result = DialogResult.Cancel };
				if (danger) { bOk.Kind = BtnKind.Danger; }
				f.Controls.Add(bOk); f.Controls.Add(bNo);
				f.ClientSize = new Size(480, bOk.Bottom + 24);
				f.AcceptButton = null; f.CancelButton = null;
				f.KeyPreview = true;
				f.KeyDown += delegate (object s, KeyEventArgs e) { if (e.KeyCode == Keys.Escape) f.DialogResult = DialogResult.Cancel; };
				return f.ShowDialog(owner) == DialogResult.OK;
			}
		}

		public static void Info(IWin32Window owner, string title, string msg)
		{
			using (var f = Shell(title, 480))
			{
				int h; var lb = MakeMsg(msg, 424, 28, out h); f.Controls.Add(lb);
				var b = new FlatBtn { Text = "확인", Kind = BtnKind.Primary, Width = 110, Left = f.ClientSize.Width - 28 - 110, Top = 28 + h + 26, Result = DialogResult.OK };
				f.Controls.Add(b);
				f.ClientSize = new Size(480, b.Bottom + 24);
				f.KeyPreview = true;
				f.KeyDown += delegate (object s, KeyEventArgs e) { if (e.KeyCode == Keys.Escape || e.KeyCode == Keys.Enter) f.DialogResult = DialogResult.OK; };
				f.ShowDialog(owner);
			}
		}

		/// <summary>버튼으로 하나 고르기 (마크 버전 고르기 등). 취소하면 null</summary>
		public static string Pick(IWin32Window owner, string title, string msg, IEnumerable<string> items)
		{
			string result = null;
			using (var f = Shell(title, 480))
			{
				int h; var lb = MakeMsg(msg, 424, 28, out h); f.Controls.Add(lb);
				var flow = new FlowLayoutPanel { Left = 28, Top = 28 + h + 18, Width = 424, WrapContents = true, AutoSize = true, AutoSizeMode = AutoSizeMode.GrowAndShrink, BackColor = Theme.Bg };
				foreach (var it in items)
				{
					string v = it;
					var b = new FlatBtn { Text = v, Kind = BtnKind.Secondary, Width = 130, Height = 42, Margin = new Padding(0, 0, 10, 10) };
					b.Click += delegate { result = v; f.DialogResult = DialogResult.OK; };
					flow.Controls.Add(b);
				}
				f.Controls.Add(flow);
				flow.PerformLayout();
				var cancel = new FlatBtn { Text = "취소", Kind = BtnKind.Ghost, Width = 96, Top = flow.Bottom + 6, Result = DialogResult.Cancel };
				cancel.Left = f.ClientSize.Width - 28 - cancel.Width;
				f.Controls.Add(cancel);
				f.ClientSize = new Size(480, cancel.Bottom + 22);
				f.KeyPreview = true;
				f.KeyDown += delegate (object s, KeyEventArgs e) { if (e.KeyCode == Keys.Escape) f.DialogResult = DialogResult.Cancel; };
				return f.ShowDialog(owner) == DialogResult.OK ? result : null;
			}
		}
	}
}
