package com.yoon.lobbylink;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 로비 서버(/mod 웹소켓)와의 연결.
 * - 끊기면 2초 → 4초 → … → 최대 30초 간격으로 자동 재연결
 * - 연동 키가 틀렸다고 서버가 알려주면 재연결을 멈춤 (/lobbylink key 로 고친 뒤 /lobbylink reconnect)
 * - 게임 스레드를 막지 않도록 모든 네트워크 작업은 별도 스레드에서 처리
 */
public final class LobbyBridge {
	public enum State { OFF, NO_KEY, CONNECTING, CONNECTED, AUTH_FAILED, WAITING }

	private final Supplier<LobbyConfig> config;
	private final Supplier<JsonObject> helloFactory;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private final ScheduledExecutorService exec = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "lobbylink-net");
		t.setDaemon(true);
		return t;
	});

	private volatile State state = State.OFF;
	private volatile String detail = "";
	private volatile WebSocket socket;
	private volatile CompletableFuture<?> lastSend = CompletableFuture.completedFuture(null);
	private volatile Consumer<JsonObject> zoneListener;   // 서버가 "구역에 들어갔어요"(zone) 라고 알려 줄 때 그 메시지를 받는 곳 (네트워크 스레드에서 불림)
	private volatile Consumer<JsonObject> gameListener;   // 그 밖의 게임 화면용 메시지(game · zones · role · lastSurvivor · exposed · readyWarn · chat)를 받는 곳 (네트워크 스레드에서 불림)
	private ScheduledFuture<?> reconnectTask;
	private int attempt = 0;
	private long generation = 0;   // 재연결할 때마다 올려서, 옛 연결의 늦은 콜백을 무시

	public LobbyBridge(Supplier<LobbyConfig> config, Supplier<JsonObject> helloFactory) {
		this.config = config;
		this.helloFactory = helloFactory;
	}

	public State state() { return state; }
	public String detail() { return detail; }
	public boolean isReady() { return state == State.CONNECTED && socket != null; }

	/**
	 * 구역 효과음 구역에 들어갔을 때 서버가 보내 주는 메시지를 받을 곳:
	 *   { "t":"zone", "id":"…", "name":"구역 이름"(제어 문자 정리됨, 최대 40자), "style":{…}(사이트에서 정한 모양, 없을 수 있음), "preview":true(어드민의 '내 마크에서 미리보기'일 때) }
	 * 게임 스레드가 아니라 네트워크 스레드에서 불리니, 화면 그리기는 따로 안전하게 처리할 것
	 */
	public void setZoneListener(Consumer<JsonObject> listener) { this.zoneListener = listener; }

	/** 게임 화면용 메시지: 각 메시지의 "t" 가 game / zones / survivors / board / role / lastSurvivor / exposed / readyWarn / chat 등. (새 종류를 만들면 handle() 의 허용 목록에도 꼭 추가) 연결이 끊기면 null 이 아니라 {"t":"offline"} 이 옴 */
	public void setGameListener(Consumer<JsonObject> listener) { this.gameListener = listener; }

	/** 설정이 바뀌었거나 처음 시작할 때 (이미 연결돼 있으면 끊고 다시 연결) */
	public synchronized void restart() {
		generation++;
		cancelReconnect();
		closeSocket("restart");
		attempt = 0;
		LobbyConfig c = config.get();
		if (!c.enabled) { set(State.OFF, "꺼져 있어요 (/lobbylink on)"); return; }
		if (c.modKey.isEmpty()) { set(State.NO_KEY, "연동 키가 없어요. 사이트의 '모드 연동' 창에서 키를 복사해 /lobbylink key <키>"); return; }
		if (c.socketUri() == null) { set(State.NO_KEY, "사이트 주소가 올바르지 않아요 (/lobbylink url <주소>)"); return; }
		connectNow(generation);
	}

	public synchronized void stop() {
		generation++;
		cancelReconnect();
		closeSocket("stop");
		set(State.OFF, "중지됨");
	}

	private void connectNow(long gen) {
		exec.execute(() -> connect(gen));
	}

	private void connect(long gen) {
		if (gen != generation) return;
		LobbyConfig c = config.get();
		URI uri = c.socketUri();
		if (uri == null) { set(State.NO_KEY, "사이트 주소가 올바르지 않아요"); return; }
		set(State.CONNECTING, uri.toString());
		StringBuilder buf = new StringBuilder();
		http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5)).buildAsync(uri, new WebSocket.Listener() {
			@Override
			public void onOpen(WebSocket ws) {
				if (gen != generation) { ws.abort(); return; }
				socket = ws;
				ws.request(1);
				sendRaw(ws, helloFactory.get());   // 연동 키로 로그인
			}

			@Override
			public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
				buf.append(data);
				if (last) {
					String msg = buf.toString();
					buf.setLength(0);
					handle(msg, gen);
				}
				ws.request(1);
				return null;
			}

			@Override
			public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
				onLost(gen, "서버가 연결을 닫았어요 (" + code + ")");
				return null;
			}

			@Override
			public void onError(WebSocket ws, Throwable error) {
				onLost(gen, error.getMessage() == null ? error.toString() : error.getMessage());
			}
		}).exceptionally(err -> {
			Throwable root = err.getCause() != null ? err.getCause() : err;
			onLost(gen, root.getMessage() == null ? root.toString() : root.getMessage());
			return null;
		});
	}

	private void handle(String text, long gen) {
		if (gen != generation) return;
		try {
			JsonObject o = JsonParser.parseString(text).getAsJsonObject();
			String t = o.has("t") ? o.get("t").getAsString() : "";
			if (t.equals("hello")) {
				if (o.has("ok") && o.get("ok").getAsBoolean()) {
					attempt = 0;
					String who = o.has("name") ? o.get("name").getAsString() : "";
					set(State.CONNECTED, who.isEmpty() ? "연결됨" : who + " 로 연결됨");
					LobbyLink.LOGGER.info("로비 서버에 연결됐어요 ({})", who);
						int sp = o.has("proto") && o.get("proto").isJsonPrimitive() ? o.get("proto").getAsInt() : 0;   // 서버가 더 새 규격이면 내 모드가 옛 버전
						if (sp > LobbyLinkClient.PROTO) GameHud.sayLater("서버가 더 새 버전이에요. 일부 새 기능이 안 보일 수 있으니 모드(lobbylink jar)를 최신으로 바꿔 주세요. (서버 규격 " + sp + " / 내 모드 " + LobbyLinkClient.PROTO + ")");
				}
			} else if (t.equals("zone")) {   // {"t":"zone","id":"..","name":"구역 이름"} — 구역 효과음 구역에 들어감
				Consumer<JsonObject> l = zoneListener;
				String name = o.has("name") && o.get("name").isJsonPrimitive() ? o.get("name").getAsString() : "";
				name = name.replaceAll("[\\p{Cntrl}]+", " ").trim();   // 줄바꿈 같은 제어 문자는 공백으로
				if (name.length() > 40) name = name.substring(0, 40);
				if (l != null && !name.isEmpty()) { o.addProperty("name", name); l.accept(o); }
			} else if (t.equals("game") || t.equals("zones") || t.equals("role") || t.equals("lastSurvivor") || t.equals("exposed") || t.equals("readyWarn") || t.equals("chat") || t.equals("notice") || t.equals("entityDist") || t.equals("lifeLost") || t.equals("board") || t.equals("heartbeat") || t.equals("prey") || t.equals("gameEnd") || t.equals("emergencyEnd") ||t.equals("kill") || t.equals("mission") || t.equals("missionClear") || t.equals("missionResult") || t.equals("meme") || t.equals("memeClear") || t.equals("memeResult") || t.equals("emote") || t.equals("ghosts") || t.equals("entities") || t.equals("survivors")) {
				Consumer<JsonObject> l = gameListener;
				if (l != null) l.accept(o);
			} else if (t.equals("error")) {
				String msg = o.has("msg") ? o.get("msg").getAsString() : "알 수 없는 오류";
				if (o.has("fatal") && o.get("fatal").getAsBoolean()) {
					generation++;   // 키가 틀린 경우 등: 자동 재연결 중지
					closeSocket("fatal");
					set(State.AUTH_FAILED, msg);
					LobbyLink.LOGGER.warn("로비 서버가 연결을 거절했어요: {}", msg);
				} else {
					detail = msg;
				}
			}
		} catch (Exception ignored) {
			// 알 수 없는 메시지는 무시
		}
	}

	private void onLost(long gen, String why) {
		if (gen != generation) return;
		synchronized (this) {
			if (gen != generation) return;
			socket = null;
			Consumer<JsonObject> gl = gameListener;   // 연결이 끊기면 화면에 남은 게임 정보를 치움
			if (gl != null) { JsonObject off = new JsonObject(); off.addProperty("t", "offline"); gl.accept(off); }
			if (state == State.AUTH_FAILED) return;
			attempt++;
			long delay = Math.min(30, 1L << Math.min(attempt, 5));   // 2, 4, 8, 16, 30초
			set(State.WAITING, why + " — " + delay + "초 뒤 다시 연결");
			cancelReconnect();
			final long g = gen;
			reconnectTask = exec.schedule(() -> connect(g), delay, TimeUnit.SECONDS);
		}
	}

	/** 게임 스레드에서 불러도 안전. 연결이 안 돼 있으면 조용히 버림 */
	public void send(JsonObject msg) {
		WebSocket ws = socket;
		if (ws == null || state != State.CONNECTED) return;
		sendRaw(ws, msg);
	}

	/** 앞의 전송이 아직 안 끝났으면 true (위치처럼 최신값만 중요한 메시지는 이때 건너뛰어 밀리지 않게) */
	public boolean busy() {
		return !lastSend.isDone();
	}

	private synchronized void sendRaw(WebSocket ws, JsonObject msg) {
		String text = msg.toString();
		// WebSocket 은 한 번에 하나씩만 보낼 수 있어서 앞의 전송이 끝난 뒤에 이어서 보냄
		lastSend = lastSend.handle((r, e) -> null).thenCompose(x -> ws.sendText(text, true));
	}

	private void closeSocket(String why) {
		WebSocket ws = socket;
		socket = null;
		if (ws != null) {
			try { ws.sendClose(WebSocket.NORMAL_CLOSURE, why); } catch (Exception ignored) {}
			try { ws.abort(); } catch (Exception ignored) {}
		}
	}

	private void cancelReconnect() {
		if (reconnectTask != null) { reconnectTask.cancel(false); reconnectTask = null; }
	}

	private void set(State s, String d) {
		state = s;
		detail = d;
	}
}
