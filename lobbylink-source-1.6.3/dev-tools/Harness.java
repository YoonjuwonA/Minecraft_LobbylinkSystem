import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.yoon.lobbylink.LobbyBridge;
import com.yoon.lobbylink.LobbyConfig;

/** 실제 모드 클래스(LobbyBridge/LobbyConfig)로 로비 서버에 접속해서 프로토콜을 검증하는 테스트 프로그램 */
public class Harness {
	static JsonObject hello(String mc, String key) {
		JsonObject o = new JsonObject();
		o.addProperty("t", "hello");
		o.addProperty("mc", mc);
		o.addProperty("uuid", "00000000-0000-0000-0000-000000000000");
		o.addProperty("key", key);
		o.addProperty("ver", "harness-1.0.0");
		return o;
	}

	static boolean waitFor(LobbyBridge b, LobbyBridge.State s, int ms) throws Exception {
		long end = System.currentTimeMillis() + ms;
		while (System.currentTimeMillis() < end) {
			if (b.state() == s) return true;
			Thread.sleep(50);
		}
		return false;
	}

	public static void main(String[] a) throws Exception {
		String mc = a[0], goodKey = a[1], url = a[2];
		LobbyConfig c = new LobbyConfig();
		c.serverUrl = url;
		c.modKey = "wrongwrongwrongwrongwrongwrongwr";
		LobbyBridge b = new LobbyBridge(() -> c, () -> hello(mc, c.modKey));

		// 1) 틀린 키 → 거절되고 자동 재연결을 멈춰야 함
		b.restart();
		boolean rejected = waitFor(b, LobbyBridge.State.AUTH_FAILED, 4000);
		System.out.println("[1] 틀린 키 거절: " + rejected + "  (" + b.state() + " / " + b.detail() + ")");
		Thread.sleep(2500);
		System.out.println("[1b] 거절 뒤 재연결 안 함: " + (b.state() == LobbyBridge.State.AUTH_FAILED));

		// 2) 맞는 키 → 연결
		c.modKey = goodKey;
		b.restart();
		boolean ok = waitFor(b, LobbyBridge.State.CONNECTED, 4000);
		System.out.println("[2] 맞는 키 연결: " + ok + "  (" + b.detail() + ")");

		// 3) 데이터 보내기: 입장 · 위치 · 주변 플레이어
		JsonObject join = new JsonObject();
		join.addProperty("t", "join");
		join.addProperty("kind", "multiplayer");
		join.addProperty("address", "play.example.com");
		join.addProperty("dim", "minecraft:overworld");
		b.send(join);
		for (int i = 0; i < 6; i++) {
			JsonObject pos = new JsonObject();
			pos.addProperty("t", "pos");
			pos.addProperty("x", 100.5 + i);
			pos.addProperty("y", 64.0);
			pos.addProperty("z", -20.25);
			pos.addProperty("yaw", 90.0);
			pos.addProperty("pitch", 10.0);
			pos.addProperty("dim", "minecraft:overworld");
			b.send(pos);
			Thread.sleep(80);
		}
		JsonObject near = new JsonObject();
		near.addProperty("t", "nearby");
		JsonArray arr = new JsonArray();
		JsonObject p1 = new JsonObject();
		p1.addProperty("name", "Alex"); p1.addProperty("uuid", "u1"); p1.addProperty("x", 103.0); p1.addProperty("y", 64.0); p1.addProperty("z", -18.0); p1.addProperty("dist", 3.6);
		arr.add(p1);
		near.add("players", arr);
		b.send(near);
		Thread.sleep(600);
		System.out.println("[3] 위치/주변 전송 완료 (서버 로그와 사이트 화면에서 확인)");

		// 4) 사망 메시지 (args[0]=죽은 사람, args[1]=죽인 사람)
		if (a.length > 3 && !a[3].isEmpty() && !a[3].equals("-")) {
			JsonObject d = new JsonObject();
			d.addProperty("t", "death");
			d.addProperty("key", "death.attack.player");
			JsonArray args = new JsonArray();
			args.add(a[3]);
			if (a.length > 4 && !a[4].isEmpty() && !a[4].equals("-")) args.add(a[4]);
			d.add("args", args);
			d.addProperty("text", a[3] + " was slain" + (a.length > 4 ? " by " + a[4] : ""));
			b.send(d);
			Thread.sleep(600);
			System.out.println("[4] 사망 메시지 전송: victim=" + a[3]);
		}

		// 5) 연결 유지 (사이트에서 상태를 확인할 시간)
		int hold = a.length > 5 ? Integer.parseInt(a[5]) : 0;
		if (hold > 0) { System.out.println("[5] " + hold + "초 동안 연결 유지"); Thread.sleep(hold * 1000L); }
		b.stop();
		System.out.println("done. final state: " + b.state());
	}
}
