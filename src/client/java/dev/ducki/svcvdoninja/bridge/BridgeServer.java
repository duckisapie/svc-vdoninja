package dev.ducki.svcvdoninja.bridge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Local-only HTTP + WebSocket server used by the bridge browser page.
 * Implemented directly on top of server sockets so no extra dependencies are
 * required. It only listens on 127.0.0.1.
 */
public class BridgeServer {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja");
	private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

	private ServerSocket serverSocket;
	private Thread acceptThread;
	private final AtomicBoolean running = new AtomicBoolean(false);
	private volatile BridgeSession session;

	public boolean start(int port) {
		if (running.get()) {
			return true;
		}
		try {
			serverSocket = new ServerSocket(port, 8, java.net.InetAddress.getByName("127.0.0.1"));
		} catch (IOException e) {
			LOGGER.error("Failed to open bridge server on port {}", port, e);
			return false;
		}
		running.set(true);
		acceptThread = new Thread(this::acceptLoop, "svc-vdoninja-bridge");
		acceptThread.setDaemon(true);
		acceptThread.start();
		LOGGER.info("Bridge server listening on http://127.0.0.1:{}", port);
		return true;
	}

	public void stop() {
		running.set(false);
		BridgeSession current = session;
		if (current != null) {
			current.close();
		}
		session = null;
		try {
			if (serverSocket != null) {
				serverSocket.close();
			}
		} catch (IOException ignored) {
		}
	}

	public boolean isRunning() {
		return running.get();
	}

	public BridgeSession getSession() {
		return session;
	}

	private void acceptLoop() {
		while (running.get()) {
			try {
				Socket socket = serverSocket.accept();
				handle(socket);
			} catch (SocketException e) {
				if (running.get()) {
					LOGGER.warn("Bridge server socket error", e);
				}
			} catch (IOException e) {
				if (running.get()) {
					LOGGER.warn("Bridge server accept error", e);
				}
			}
		}
	}

	private void handle(Socket socket) {
		Thread thread = new Thread(() -> {
			try {
				socket.setTcpNoDelay(true);
				InputStream in = socket.getInputStream();
				OutputStream out = socket.getOutputStream();

				Request request = readRequest(in);
				if (request == null) {
					socket.close();
					return;
				}
				String upgrade = header(request.headers, "upgrade");
				if (request.path.startsWith("/ws") && upgrade != null && upgrade.equalsIgnoreCase("websocket")) {
					upgradeToWebSocket(socket, in, out, request);
				} else if ("GET".equals(request.method)) {
					serveStatic(out, request.path);
					socket.close();
				} else {
					writeResponse(out, 405, "Method Not Allowed", "text/plain", "Method not allowed".getBytes(StandardCharsets.UTF_8));
					socket.close();
				}
			} catch (Exception e) {
				LOGGER.debug("Bridge connection error", e);
				try {
					socket.close();
				} catch (IOException ignored) {
				}
			}
		}, "svc-vdoninja-conn");
		thread.setDaemon(true);
		thread.start();
	}

	private void upgradeToWebSocket(Socket socket, InputStream in, OutputStream out, Request request) throws Exception {
		String key = header(request.headers, "sec-websocket-key");
		if (key == null) {
			socket.close();
			return;
		}
		MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
		String accept = Base64.getEncoder().encodeToString(sha1.digest((key + WS_GUID).getBytes(StandardCharsets.US_ASCII)));
		String response = "HTTP/1.1 101 Switching Protocols\r\n"
				+ "Upgrade: websocket\r\n"
				+ "Connection: Upgrade\r\n"
				+ "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
		out.write(response.getBytes(StandardCharsets.US_ASCII));
		out.flush();

		BridgeSession current = session;
		if (current != null) {
			current.close();
		}
		BridgeSession newSession = new BridgeSession(this, socket, in, out);
		session = newSession;
		BridgeManager.get().onSessionOpened(newSession, request.query);
		try {
			newSession.run();
		} finally {
			if (session == newSession) {
				session = null;
				BridgeManager.get().onSessionClosed(newSession);
			}
		}
	}

	private void serveStatic(OutputStream out, String path) throws IOException {
		String resource = path;
		if (resource.equals("/") || resource.isEmpty() || resource.equals("/bridge")) {
			resource = "/index.html";
		}
		if (resource.contains("..")) {
			writeResponse(out, 400, "Bad Request", "text/plain", "Bad path".getBytes(StandardCharsets.UTF_8));
			return;
		}
		InputStream file = BridgeServer.class.getResourceAsStream("/assets/svcvdoninja/web" + resource);
		if (file == null) {
			writeResponse(out, 404, "Not Found", "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
			return;
		}
		byte[] body = file.readAllBytes();
		String contentType = "application/octet-stream";
		if (resource.endsWith(".html")) {
			contentType = "text/html; charset=utf-8";
		} else if (resource.endsWith(".js")) {
			contentType = "text/javascript; charset=utf-8";
		} else if (resource.endsWith(".css")) {
			contentType = "text/css; charset=utf-8";
		}
		writeResponse(out, 200, "OK", contentType, body);
	}

	private void writeResponse(OutputStream out, int status, String statusText, String contentType, byte[] body) throws IOException {
		String head = "HTTP/1.1 " + status + " " + statusText + "\r\n"
				+ "Content-Type: " + contentType + "\r\n"
				+ "Content-Length: " + body.length + "\r\n"
				+ "Cache-Control: no-store\r\n"
				+ "Connection: close\r\n\r\n";
		out.write(head.getBytes(StandardCharsets.US_ASCII));
		out.write(body);
		out.flush();
	}

	private static String header(Map<String, String> headers, String name) {
		String direct = headers.get(name);
		if (direct != null) {
			return direct;
		}
		for (Map.Entry<String, String> entry : headers.entrySet()) {
			if (entry.getKey().equalsIgnoreCase(name)) {
				return entry.getValue();
			}
		}
		return null;
	}

	private Request readRequest(InputStream in) throws IOException {
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		int prev = -1;
		int current;
		while ((current = in.read()) != -1) {
			buffer.write(current);
			if (prev == '\r' && current == '\n' && buffer.size() >= 4) {
				byte[] all = buffer.toByteArray();
				int len = all.length;
				if (len >= 4 && all[len - 4] == '\r' && all[len - 3] == '\n' && all[len - 2] == '\r' && all[len - 1] == '\n') {
					break;
				}
			}
			prev = current;
			if (buffer.size() > 32 * 1024) {
				return null;
			}
		}
		String text = buffer.toString(StandardCharsets.US_ASCII);
		String[] lines = text.split("\r\n");
		if (lines.length == 0) {
			return null;
		}
		String[] requestLine = lines[0].split(" ");
		if (requestLine.length < 2) {
			return null;
		}
		Request request = new Request();
		request.method = requestLine[0];
		String target = requestLine[1];
		int queryIndex = target.indexOf('?');
		if (queryIndex >= 0) {
			request.path = target.substring(0, queryIndex);
			request.query = target.substring(queryIndex + 1);
		} else {
			request.path = target;
		}
		request.headers = new HashMap<>();
		for (int i = 1; i < lines.length; i++) {
			int colon = lines[i].indexOf(':');
			if (colon > 0) {
				request.headers.put(lines[i].substring(0, colon).trim(), lines[i].substring(colon + 1).trim());
			}
		}
		return request;
	}

	WebSocketFrame readFrame(InputStream in) throws IOException {
		int b0 = in.read();
		if (b0 == -1) {
			throw new SocketException("Connection closed");
		}
		int b1 = in.read();
		if (b1 == -1) {
			throw new SocketException("Connection closed");
		}
		boolean masked = (b1 & 0x80) != 0;
		long length = b1 & 0x7F;
		if (length == 126) {
			length = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
		} else if (length == 127) {
			length = 0;
			for (int i = 0; i < 8; i++) {
				length = (length << 8) | (in.read() & 0xFF);
			}
		}
		if (length > 8 * 1024 * 1024) {
			throw new IOException("Frame too large");
		}
		byte[] mask = null;
		if (masked) {
			mask = new byte[4];
			readFully(in, mask);
		}
		byte[] payload = new byte[(int) length];
		readFully(in, payload);
		if (masked) {
			for (int i = 0; i < payload.length; i++) {
				payload[i] ^= mask[i % 4];
			}
		}
		return new WebSocketFrame((b0 & 0x0F), payload);
	}

	void writeFrame(OutputStream out, int opcode, byte[] payload) throws IOException {
		synchronized (out) {
			int headerSize = 2;
			if (payload.length > 65535) {
				headerSize = 10;
			} else if (payload.length > 125) {
				headerSize = 4;
			}
			byte[] frame = new byte[headerSize + payload.length];
			frame[0] = (byte) (0x80 | opcode);
			int index = 1;
			if (payload.length > 65535) {
				frame[1] = 127;
				long len = payload.length;
				for (int i = 7; i >= 0; i--) {
					frame[2 + (7 - i)] = (byte) (len >>> (i * 8));
				}
				index = 10;
			} else if (payload.length > 125) {
				frame[1] = 126;
				frame[2] = (byte) (payload.length >>> 8);
				frame[3] = (byte) payload.length;
				index = 4;
			} else {
				frame[1] = (byte) payload.length;
				index = 2;
			}
			System.arraycopy(payload, 0, frame, index, payload.length);
			out.write(frame);
			out.flush();
		}
	}

	private static void readFully(InputStream in, byte[] buffer) throws IOException {
		int read = 0;
		while (read < buffer.length) {
			int n = in.read(buffer, read, buffer.length - read);
			if (n == -1) {
				throw new SocketException("Connection closed");
			}
			read += n;
		}
	}

	private static class Request {
		String method;
		String path;
		String query;
		Map<String, String> headers;
	}

	record WebSocketFrame(int opcode, byte[] payload) {
	}
}
