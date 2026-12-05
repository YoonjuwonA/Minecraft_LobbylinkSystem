package com.yoon.lobbylink;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

import java.util.ArrayList;
import java.util.List;

/**
 * 엔티티 「스포트라이트 헤드」 모델 — 사이트의 미리보기(엔티티 모델 미리보기/preview_monster.html)를 그대로 옮긴 것.
 * 등이 굽고 목이 길게 늘어진 검은 괴물이 머리 자리에 무대 조명(스포트라이트)을 달고 있고, 가림막이 입처럼 덜컹거려요.
 *
 * 미리보기와 같은 좌표계(y 위쪽 · 앞 +z · 단위 px)로 뼈대(N)를 만들어 움직이고,
 * 마크 ModelPart(y 아래쪽 · 앞 -z)에는 매 프레임 '대각 행렬 C=diag(1,-1,-1) 로 좌표계를 바꿔서' 옮겨 담아요.
 *   위치 (x,y,z) → (x,-y,-z) · 회전 R → C·R·C · (미리보기 R = Rx·Ry·Rz 를 마크의 Z·Y·X 순서 오일러 각으로 다시 계산)
 * 몸은 모두 상자라서 텍스처는 4색(검정 3종 + 렌즈 빛) 64×64 한 장을 칸마다 통째로 칠해서 써요.
 */
public final class MonsterModel extends EntityModel<AvatarRenderState> {
	/** 한 프레임 동안 자세를 정하는 값 (MonsterFx.input 이 렌더 상태에서 뽑아 줘요) */
	public record Input(double t, int mode, double gait, double headYaw, double headPitch, double tt, double ak) {}

	private static final int[] TEX_U = { 0, 32, 0, 32 }, TEX_V = { 0, 0, 32, 32 };
	private static final int BLK = 0, BLK2 = 1, CLAW = 2, LENS = 3;

	// ------------------------------------------------------------------ 뼈대

	static final class N {
		final List<N> kids = new ArrayList<>();
		final List<double[]> boxes = new ArrayList<>();   // {w, h, d, ox, oy, oz, 재질}  (ox..oz = 뼈대 기준 상자 중심)
		final N parent;
		final String name;
		double px, py, pz, rx, ry, rz, sx = 1, sy = 1, sz = 1;
		final double[] wr = new double[9], wt = new double[3];
		ModelPart part;

		N(N parent, double x, double y, double z, int id) {
			this.parent = parent;
			this.name = "n" + id;
			px = x; py = y; pz = z;
			if (parent != null) parent.kids.add(this);
		}
	}

	/** 팔·다리: 짧은 마디를 여러 개 이어 붙인 것 */
	static final class Limb {
		final List<N> segs = new ArrayList<>();
		double[] kx, kz, ph;
		N mid, last;
		int midI;
		boolean mir;
	}

	private static final class Rig {
		int ids = 0;
		N root, torso, neck, neck2, neck3, head, doorT, doorB, doorL, doorR;
		final List<N> cable = new ArrayList<>();
		Limb armL, armR, legL, legR;
		Limb[] limbs;

		N node(N parent, double x, double y, double z) { return new N(parent, x, y, z, ids++); }
		void box(N n, double w, double h, double d, double ox, double oy, double oz, int mat) { n.boxes.add(new double[] { w, h, d, ox, oy, oz, mat }); }
		/** 위쪽 끝이 관절인 팔다리 조각 */
		N seg(N parent, double x, double y, double z, double w, double h, double d, int mat) {
			N n = node(parent, x, y, z);
			box(n, w, h, d, 0, -h / 2, 0, mat);
			return n;
		}

		Limb chain(N parent, double x, double y, double z, int n, double len, double w0, double w1, int mid, double ph) {
			Limb L = new Limb();
			L.kx = new double[n]; L.kz = new double[n]; L.ph = new double[n];
			N prev = parent;
			for (int i = 0; i < n; i++) {
				double w = (w0 + (w1 - w0) * ((double) i / (n - 1))) * (i % 3 == 2 ? 1.6 : 1);   // 세 마디마다 한 번씩 혹
				N s = i == 0 ? seg(parent, x, y, z, w, len, w, BLK) : seg(prev, 0, -len + .7, 0, w, len, w, i % 3 == 2 ? BLK2 : BLK);
				double sg = (i % 2 == 1 ? 1 : -1);
				L.kx[i] = sg * (.1 + .18 * Math.abs(Math.sin(i * 5.1 + ph)));
				L.kz[i] = -sg * (.1 + .24 * Math.abs(Math.cos(i * 3.7 + ph * 2)));
				L.ph[i] = ph + i * .85;
				L.segs.add(s);
				prev = s;
			}
			L.midI = mid; L.mid = L.segs.get(mid); L.last = prev;
			return L;
		}

		/** 마디가 꺾인 길고 뾰족한 손가락/발톱 */
		void claws(N last, int n, double spread, double tilt, double len) {
			for (int f = 0; f < n; f++) {
				double c = f - (n - 1) / 2.0;
				N a = seg(last, c * .55, -4.2, 0, .5, len * .55, .5, CLAW);
				a.rz = c * spread; a.rx = tilt;
				N b = seg(a, 0, -len * .55 + .4, 0, .4, len * .5, .4, CLAW);
				b.rx = -.7;
			}
		}

		Limb arm(int side, double ph, int n, double len, double w0) {
			Limb c = chain(torso, side * 3, 9.5, 0, n, len, w0, 1.0, 4, ph);
			claws(c.last, 4, .3, -.25, 7.5);
			return c;
		}

		Limb leg(int side, double ph) {
			Limb c = chain(torso, side * 1.8, -1, 0, 9, 4.9, 1.9, 1.0, 4, ph);
			claws(c.last, 3, .45, -1.0, 6);
			if (side > 0) { for (int i = 0; i < c.kz.length; i++) c.kz[i] = -c.kz[i]; c.mir = true; }   // 두 다리를 같은 구불거림에서 좌우만 거울처럼 (한쪽 발만 공중에 뜨지 않게)
			return c;
		}

		Rig() {
			root = node(null, 0, 0, 0);
			double HIP = 41;   // 골반 높이(px) = 다리 길이
			torso = node(root, 0, HIP, 0);
			box(torso, 6, 2, 3.4, 0, 0, 0, BLK2);                       // 골반 판
			box(torso, 2.6, 9.5, 2, 0, 5.5, 0, BLK);                    // 가는 몸통
			box(torso, 4.4, .9, 2.4, 0, 3.2, 0, BLK2); box(torso, 4.4, .9, 2.4, 0, 6, 0, BLK2);   // 갈비 띠
			box(torso, 5.2, 1.2, 2.6, 0, 9.2, 0, BLK2);                 // 어깨 띠
			N hump = node(torso, 0, 8.5, -1.3); hump.rx = -.3; box(hump, 3.6, 4.5, 2.4, 0, 0, 0, BLK2);   // 등에 솟은 혹
			for (int i = 0; i < 6; i++) {   // 삐죽삐죽한 등뼈
				N sp = node(torso, (i % 2 == 1 ? .4 : -.4), 1.5 + i * 1.8, -1.4);
				sp.rx = -.5 - i * .06; sp.rz = (i % 2 == 1 ? .25 : -.25);
				box(sp, .7, 2.4 + (i % 3), .7, 0, 0, -.9, BLK2);
			}
			// 길게 휘어진 목 → 축 처진 머리
			neck = node(torso, 0, 10.5, -.2); box(neck, 1.7, 4.4, 1.7, 0, 2.2, 0, BLK2);
			neck2 = node(neck, 0, 4, 0); box(neck2, 1.4, 4.6, 1.4, 0, 2.3, 0, BLK);
			neck3 = node(neck2, 0, 4.2, 0); box(neck3, 1.2, 4.4, 1.2, 0, 2.2, 0, BLK2);
			// 스포트라이트 헤드: 머리 자체가 무대 조명 (앞 +z 으로 빛을 쏘고, 가림막이 입처럼 덜컹거림)
			head = node(neck3, 0, 4, 0);
			box(head, 6, 6, 7, 0, 3, 1, BLK);                           // 조명 몸통
			box(head, 4.4, 4.4, 2.6, 0, 3, -3.4, BLK2);                 // 뒤쪽 꼬리
			for (int fi = 0; fi < 4; fi++) box(head, 5.4 - fi * .5, .55, 5.2, 0, 6.3 + fi * .85, 0.4, BLK2);   // 방열판
			box(head, 7.2, 7.2, 1.2, 0, 3, 4.8, BLK2);                  // 앞 테두리
			box(head, 5.2, 5.2, .5, 0, 3, 5.5, LENS);                   // 렌즈 (빛나는 부분)
			box(head, .8, 7.4, 2, -4.3, 3, .6, BLK2); box(head, .8, 7.4, 2, 4.3, 3, .6, BLK2); box(head, 9.4, .8, 2, 0, -.8, .6, BLK2);   // 받침대(요크)
			box(head, 1.7, 1.7, 1.7, -5.1, 3, .6, BLK); box(head, 1.7, 1.7, 1.7, 5.1, 3, .6, BLK);                                          // 고정 나사
			doorT = node(head, 0, 6.8, 5.3); box(doorT, 7.4, .5, 3.6, 0, 0, 1.8, BLK);   // 위 · 아래 · 좌 · 우 가림막
			doorB = node(head, 0, -.8, 5.3); box(doorB, 7.4, .5, 3.2, 0, 0, 1.6, BLK);
			doorL = node(head, -3.8, 3, 5.3); box(doorL, .5, 7.2, 3.2, 0, 0, 1.6, BLK);
			doorR = node(head, 3.8, 3, 5.3); box(doorR, .5, 7.2, 3.2, 0, 0, 1.6, BLK);
			N prev = head; double ox = 0, oy = 1.5, oz = -4.6;   // 뒤에서 늘어진 전선
			for (int ci = 0; ci < 7; ci++) { N cs = seg(prev, ox, oy, oz, .7, 4.2, .7, CLAW); cable.add(cs); prev = cs; ox = 0; oy = -4; oz = 0; }
			armL = arm(-1, 0.3, 9, 5.1, 1.9); armR = arm(1, 2.1, 8, 4.5, 1.6);   // 좌우 길이·굵기가 달라서 더 어긋나 보이게
			legL = leg(-1, 1.2); legR = leg(1, 1.2);
			limbs = new Limb[] { armL, armR, legL, legR };
		}
	}

	// ------------------------------------------------------------------ 마크 모델로 만들기

	private static void define(PartDefinition parent, N n) {
		CubeListBuilder cb = CubeListBuilder.create();
		for (double[] b : n.boxes) {
			int m = (int) b[6];
			cb.texOffs(TEX_U[m], TEX_V[m]).addBox((float) (b[3] - b[0] / 2), (float) (-b[4] - b[1] / 2), (float) (-b[5] - b[2] / 2), (float) b[0], (float) b[1], (float) b[2]);
		}
		PartDefinition pd = parent.addOrReplaceChild(n.name, cb, PartPose.offset((float) n.px, (float) -n.py, (float) -n.pz));
		for (N k : n.kids) define(pd, k);
	}

	private static void bind(ModelPart parent, N n) {
		n.part = parent.getChild(n.name);
		for (N k : n.kids) bind(n.part, k);
	}

	public static MonsterModel create() {
		Rig rig = new Rig();
		MeshDefinition mesh = new MeshDefinition();
		define(mesh.getRoot(), rig.root);
		ModelPart root = LayerDefinition.create(mesh, 64, 64).bakeRoot();
		bind(root, rig.root);
		return new MonsterModel(root, rig);
	}

	private final Rig rig;

	private MonsterModel(ModelPart root, Rig rig) {
		super(root);
		this.rig = rig;
	}

	@Override
	public void setupAnim(AvatarRenderState s) {
		super.setupAnim(s);
		animate(MonsterFx.input(s));
		apply(rig.root);
	}

	// ------------------------------------------------------------------ 행렬 (미리보기와 같은 3×3 행 우선)

	private static double[] rotM(double rx, double ry, double rz) {   // R = Rx · Ry · Rz
		double cx = Math.cos(rx), sx = Math.sin(rx), cy = Math.cos(ry), sy = Math.sin(ry), cz = Math.cos(rz), sz = Math.sin(rz);
		double[] Rx = { 1, 0, 0, 0, cx, -sx, 0, sx, cx }, Ry = { cy, 0, sy, 0, 1, 0, -sy, 0, cy }, Rz = { cz, -sz, 0, sz, cz, 0, 0, 0, 1 };
		return mulM(mulM(Rx, Ry), Rz);
	}

	private static double[] mulM(double[] a, double[] b) {
		double[] o = new double[9];
		for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) o[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j];
		return o;
	}

	private static double[] trM(double[] a) { return new double[] { a[0], a[3], a[6], a[1], a[4], a[7], a[2], a[5], a[8] }; }

	private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

	private static void updateWorld(N n, double[] pr, double[] pt) {
		double[] R = rotM(n.rx, n.ry, n.rz);
		double[] sc = { n.sx, n.sy, n.sz };
		for (int si = 0; si < 9; si++) R[si] *= sc[si % 3];   // 크기(비율) — 변신할 때 몸이 늘어나고 줄어드는 데 씀
		if (pr != null) {
			for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) n.wr[i * 3 + j] = pr[i * 3] * R[j] + pr[i * 3 + 1] * R[3 + j] + pr[i * 3 + 2] * R[6 + j];
			n.wt[0] = pr[0] * n.px + pr[1] * n.py + pr[2] * n.pz + pt[0];
			n.wt[1] = pr[3] * n.px + pr[4] * n.py + pr[5] * n.pz + pt[1];
			n.wt[2] = pr[6] * n.px + pr[7] * n.py + pr[8] * n.pz + pt[2];
		} else {
			System.arraycopy(R, 0, n.wr, 0, 9);
			n.wt[0] = n.px; n.wt[1] = n.py; n.wt[2] = n.pz;
		}
		for (N k : n.kids) updateWorld(k, n.wr, n.wt);
	}

	/** 이 뼈대 아래 모든 상자 꼭짓점 중 가장 낮은 높이 (발이 바닥에 닿게 맞추려고) */
	private static double minY(N n) {
		double m = 1e9;
		for (double[] b : n.boxes) {
			for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) for (int sz = -1; sz <= 1; sz += 2) {
				double lx = b[3] + sx * b[0] / 2, ly = b[4] + sy * b[1] / 2, lz = b[5] + sz * b[2] / 2;
				double y = n.wr[3] * lx + n.wr[4] * ly + n.wr[5] * lz + n.wt[1];
				if (y < m) m = y;
			}
		}
		for (N k : n.kids) m = Math.min(m, minY(k));
		return m;
	}

	// ------------------------------------------------------------------ 움직임 (미리보기 frame() 의 괴물 부분)

	private static double ss(double v) { v = clamp(v, 0, 1); return v * v * (3 - 2 * v); }

	/** 공격 한 번: [sw, up]  sw = 젖힘(-1) → 휘두름(+1) → 0 으로 복귀, up = 팔이 옆으로 들린 정도(0~1) */
	private static double[] swing(double x) {
		if (x < 0) return new double[] { 0, 0 };
		if (x < .3) return new double[] { -ss(x / .3), ss(x / .3) };
		if (x < .42) return new double[] { -1 + 2 * ((x - .3) / .12), 1 };
		if (x < .55) return new double[] { 1, 1 };
		double r = ss((x - .55) / .6);
		return new double[] { 1 - r, 1 - r };
	}

	private static void armSwing(N sh, N el, int side, double[] s) {
		double sw = s[0], up = s[1];
		sh.rx = sh.rx * (1 - up) + up * (.15 - Math.max(0, sw) * .25);   // 앞뒤 기울기는 팔이 들릴수록 수평 휘두름 자세로
		sh.ry = -side * sw * 1.35;                                         // 수평으로 크게 쓸어 넘김
		sh.rz = side * (.3 + up * 1.15) + (sh.rz - side * .3) * (1 - up);  // 팔을 옆으로 쫙 들어 올림
		el.rx = el.rx * (1 - up) + up * (-.9 + Math.max(0, sw) * .75);     // 젖힐 땐 팔꿈치를 접고 휘두를 때 쭉 폄
	}

	/** 모든 마디를 꿈틀거리게 (포즈가 정한 어깨/엉덩이/팔꿈치/무릎의 앞뒤 회전은 건드리지 않음) */
	private void wobble(double t, double amp) {
		for (Limb L : rig.limbs) {
			for (int i = 0; i < L.segs.size(); i++) {
				N s = L.segs.get(i);
				double wg = Math.sin(t * 1.4 + L.ph[i]) * (.05 + amp * .05), wz = L.mir ? -wg : wg;   // 오른쪽 다리는 좌우 꺾임을 거울처럼 반대로
				if (i == 0) { s.rz += wz * .5; continue; }
				if (i == L.midI) { s.rz = L.kz[i] + wz; continue; }
				s.rx = L.kx[i] + wg * .8; s.rz = L.kz[i] + wz;
			}
		}
	}

	private void animate(Input in) {
		Rig r = rig;
		double t = in.t(), tt = in.tt(), gait = in.gait();
		boolean tfOn = tt >= 0;
		double curl = 0;   // 변신 직후 웅크린 정도 (살짝 지나치게 펴졌다가 돌아옴)
		if (tfOn && tt >= 2.95) {
			double uf = clamp((tt - 2.95) / 2.3, 0, 1), c1 = 1.70158, c3 = c1 + 1;
			curl = 1 - (1 + c3 * Math.pow(uf - 1, 3) + c1 * Math.pow(uf - 1, 2));
		}
		int mode = tfOn ? 0 : in.mode();
		boolean walking = mode >= 1, run = mode == 2, idle = mode == 0;
		double A = run ? .75 : .5, sL = Math.sin(gait), cL = Math.cos(gait);

		double breathe = Math.sin(t * 1.6) * .03;
		double tw = (Math.sin(t * 7.3) * Math.sin(t * 2.1) > .8) ? Math.sin(t * 55) * .12 : 0;
		double lean = (run ? .8 : walking ? .55 : .4) + breathe + curl * .7;
		r.torso.rx = lean; r.torso.rz = idle ? Math.sin(t * .6) * .04 : walking ? sL * .05 : 0;
		// 정찰: 서 있을 땐 이리저리 둘러보며 멈칫멈칫 / 걷고 달릴 땐 정면 위주로 살짝만 두리번
		double look = idle ? .95 * Math.sin(t * .42 + .8 * Math.sin(t * .85)) : walking ? Math.sin(t * (run ? 3 : 1.5)) * (run ? .08 : .16) : 0;
		double lookP = idle ? .14 * Math.sin(t * .31 + 1) : 0;
		double yaw = -in.headYaw() * .5;   // 플레이어가 고개를 돌린 만큼 목과 머리가 반반씩 따라감 (미리보기와 마크는 y 회전 방향이 반대)
		r.neck.rx = .15; r.neck2.rx = .3 + Math.sin(t * 1.2) * .05; r.neck3.rx = .25 + Math.sin(t * 1.5 + 1) * .05;
		r.neck.ry = look * .55 + yaw; r.head.ry = look * .55 + yaw; r.torso.ry = idle ? look * .18 : 0;
		r.neck2.rz = Math.sin(t * 1.1) * .08 + .06; r.neck3.rz = Math.sin(t * 1.3 + 2) * .08 - .05;
		// 머리 기울기: 몸·목이 숙여진 만큼을 빼서, 스포트라이트가 몸 자세와 상관없이 정면(약간 아래)을 보게 함
		double gaze = (run ? -.02 : walking ? .1 : .2 + lookP) + curl * .8 + in.headPitch() * .6;
		r.head.rx = gaze - (lean + r.neck.rx + r.neck2.rx + r.neck3.rx) + tw;
		r.head.rz = (idle ? Math.sin(t * .8) * .12 : .06) + tw * 2 + .05;

		double base = -lean * .85 - curl * 1.1, armSw = walking ? sL * A * .9 : 0;
		r.armL.segs.get(0).rx = base - armSw; r.armR.segs.get(0).rx = base + armSw;
		r.armL.segs.get(0).ry = 0; r.armR.segs.get(0).ry = 0;
		r.armL.segs.get(0).rz = -.3; r.armR.segs.get(0).rz = .3;   // 팔은 바깥으로 벌려 거미처럼 늘어뜨림
		r.armL.mid.rx = -.35 + (walking ? Math.min(0, -sL) * .3 : 0); r.armR.mid.rx = -.35 + (walking ? Math.min(0, sL) * .3 : 0);

		// 공격 동작(약 1.7초): 오른팔을 옆으로 펴서 뒤로 젖혔다가 몸을 비틀며 가로로 크게 휘두르고, 이어서 왼팔이 반대로 휘둘러짐
		double atkTP = 0, atkZ = 0;
		if (in.ak() >= 0 && !tfOn) {
			double[] sR = swing(in.ak()), sL2 = swing(in.ak() - .5);
			armSwing(r.armR.segs.get(0), r.armR.mid, 1, sR); armSwing(r.armL.segs.get(0), r.armL.mid, -1, sL2);
			double atkTY = -sR[0] * .35 + sL2[0] * .35;   // 몸통이 휘두르는 방향으로 비틀림
			atkTP = (Math.max(0, sR[0]) + Math.max(0, sL2[0])) * .1 - (Math.max(0, -sR[0]) + Math.max(0, -sL2[0])) * .08;   // 휘두를 땐 앞으로, 젖힐 땐 뒤로 살짝
			r.torso.ry += atkTY; r.torso.rx += atkTP; r.head.ry -= atkTY * .8; r.head.rx -= atkTP;   // 머리는 계속 정면을 봄
			atkZ = (Math.max(0, sR[0]) + Math.max(0, sL2[0])) * .22;   // 휘두를 때 몸이 앞으로 살짝 쏠림 (칸)
		}

		// 다리: 발이 뒤로 밀릴 때(버팀) 몸이 앞으로 나가고, 앞으로 나올 때 무릎을 접어 발을 들어요
		double swingA = walking ? A : 0, liftK = run ? 1.25 : .9;
		N hipL = r.legL.segs.get(0), hipR = r.legR.segs.get(0);
		hipL.rx = .28 + sL * swingA; hipR.rx = .28 - sL * swingA;
		r.legL.mid.rx = -.7 - (walking ? Math.max(0, -cL) * liftK : 0); r.legR.mid.rx = -.7 - (walking ? Math.max(0, cL) * liftK : 0);
		hipL.rz = -.2; hipR.rz = .2;   // 다리가 바깥으로 벌어진 A자 모양
		r.legL.mid.rx -= curl * .8; r.legR.mid.rx -= curl * .8;
		{   // 다리는 허리에 붙어 있어서 몸통이 좌우로 비틀리면 같이 돌아가 한쪽 발이 뜸 → '앞으로 숙이기'만 따라가고 비틀림은 거꾸로 되돌림
			hipL.ry = 0; hipR.ry = 0;
			double[] Rn = rotM(r.torso.rx, r.torso.ry, r.torso.rz), Ro = rotM(r.torso.rx - atkTP, 0, 0);
			for (N h : new N[] { hipL, hipR }) {
				double[] Rh = rotM(h.rx, h.ry, h.rz), Q = mulM(mulM(trM(Rn), Ro), Rh);
				h.ry = Math.asin(clamp(Q[2], -1, 1)); h.rx = Math.atan2(-Q[5], Q[8]); h.rz = Math.atan2(-Q[1], Q[0]);
			}
		}
		wobble(t, walking ? (run ? 1 : .55) : 0);

		// 가림막이 입처럼 덜컹덜컹 열렸다 닫힘
		double jaw = .35 + Math.sin(t * 2.3) * .25 + tw * 3 + curl * 1.2;
		r.doorT.rx = -jaw; r.doorB.rx = jaw * .9; r.doorL.ry = -jaw * .8; r.doorR.ry = jaw * .8;
		for (int i = 0; i < r.cable.size(); i++) {   // 전선이 흔들흔들
			N c = r.cable.get(i);
			c.rx = Math.sin(t * 2 + i * .7) * .25 + .15 + (walking ? Math.sin(gait + i * .5) * .12 : 0);
			c.rz = Math.cos(t * 1.7 + i * .9) * .25;
		}
		r.root.px = 0; r.root.py = 0; r.root.pz = atkZ * 16;
		if (tfOn && tt >= 2.95) { r.root.sx = 1 + .15 * curl; r.root.sy = 1 - .4 * curl; r.root.sz = 1 + .15 * curl; }
		else { r.root.sx = 1; r.root.sy = 1; r.root.sz = 1; }

		// 발이 항상 바닥에 닿도록: 가장 낮은 발끝이 바닥(y=0)에 오게 몸 높이를 맞춤
		updateWorld(r.root, null, null);
		r.root.py = -Math.min(minY(r.legL.segs.get(0)), minY(r.legR.segs.get(0)));
		updateWorld(r.root, null, null);
	}

	/** 뼈대(미리보기 좌표계)를 마크 ModelPart 에 옮겨 담기 */
	private static void apply(N n) {
		ModelPart p = n.part;
		p.x = (float) n.px;
		p.y = (float) (n.parent == null ? 24 - n.py : -n.py);   // 모델의 바닥(발) = y 24
		p.z = (float) -n.pz;
		double[] R = rotM(n.rx, n.ry, n.rz);
		// M = C·R·C  (C = diag(1,-1,-1))
		double m00 = R[0], m10 = -R[3], m20 = -R[6], m21 = R[7], m22 = R[8], m11 = R[4], m12 = R[5];
		double sy = clamp(-m20, -1, 1), x, y = Math.asin(sy), z;
		if (Math.abs(sy) < 0.99999) { x = Math.atan2(m21, m22); z = Math.atan2(m10, m00); }
		else { x = Math.atan2(-m12, m11); z = 0; }
		p.xRot = (float) x; p.yRot = (float) y; p.zRot = (float) z;
		p.xScale = (float) n.sx; p.yScale = (float) n.sy; p.zScale = (float) n.sz;
		for (N k : n.kids) apply(k);
	}
}
