package io.github.verplent.skyblockplanner.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import io.github.verplent.skyblockplanner.Pages;
import io.github.verplent.skyblockplanner.PlayerRequests;
import io.github.verplent.skyblockplanner.PlayerRequests.Answer;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Vector;
import java.util.function.Supplier;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefFrame;
import org.cef.callback.CefCallback;
import org.cef.callback.CefSchemeHandlerFactory;
import org.cef.handler.CefResourceHandler;
import org.cef.handler.CefResourceHandlerAdapter;
import org.cef.misc.IntRef;
import org.cef.misc.StringRef;
import org.cef.network.CefPostDataElement;
import org.cef.network.CefRequest;
import org.cef.network.CefResponse;

/** Answers everything that the browser asks for at {@link #ORIGIN}, without any network connection. */
final class PageServer implements CefSchemeHandlerFactory {
	/** The saved progress belongs to this address. Changing it would make users lose their data. */
	static final String HOST = "skyblock-planner.localhost";
	static final String ORIGIN = "https://" + HOST;

	interface Commands {
		/** @return what the page gets, or null */
		Object run(String command, String page, JsonObject args) throws Exception;
	}

	/** Tells the page what went wrong. */
	static final class Refused extends Exception {
		Refused(String code) {
			super(code, null, false, false);
		}
	}

	private record Request(String method, URI url, byte[] body) {
	}

	private static final Gson GSON = new Gson();

	private final Supplier<Pages> pages;
	private final PlayerRequests players;
	private final Commands commands;
	private final byte[] bridge;

	PageServer(Supplier<Pages> pages, PlayerRequests players, Commands commands) throws IOException {
		this.pages = pages;
		this.players = players;
		this.commands = commands;
		try (InputStream in = PageServer.class.getResourceAsStream("/planner-bridge.js")) {
			bridge = in.readAllBytes();
		}
	}

	@Override
	public CefResourceHandler create(CefBrowser browser, CefFrame frame, String scheme, CefRequest request) {
		return new Handler();
	}

	private Answer answer(Request request) {
		String path = request.url.getPath().substring(1);
		try {
			if (path.equals("native/start.js")) return new Answer(200, "text/javascript", bridge);
			if (path.equals("native/config")) return json("{\"server\":null,\"proxyWait\":15000}");
			if (path.equals("native/fetch")) {
				String query = request.url.getRawQuery();
				if (query == null || !query.startsWith("url=")) return Answer.text(400, "No address");
				return players.fetch(URLDecoder.decode(query.substring(4).split("&", 2)[0], StandardCharsets.UTF_8));
			}
			if (path.startsWith("native/invoke/") && request.method.equals("POST")) {
				return invoke(path.substring("native/invoke/".length()), new String(request.body, StandardCharsets.UTF_8));
			}
			byte[] file = pages.get().read(path);
			return file == null ? Answer.text(404, "Not found") : new Answer(200, Pages.type(path), file);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return Answer.text(503, "Stopped");
		} catch (IOException | RuntimeException e) {
			PlannerApp.LOGGER.error("The page {} could not be loaded", path, e);
			return Answer.text(500, "Failed");
		}
	}

	private Answer invoke(String command, String body) {
		JsonObject answer = new JsonObject();
		try {
			JsonObject call = GSON.fromJson(body, JsonObject.class);
			answer.add("value", GSON.toJsonTree(commands.run(command, call.get("page").getAsString(), call.getAsJsonObject("args"))));
		} catch (Refused e) {
			answer.addProperty("error", e.getMessage());
		} catch (Exception e) {
			PlannerApp.LOGGER.error("The command {} failed", command, e);
			answer.addProperty("error", "unknown");
		}
		return json(GSON.toJson(answer));
	}

	private static Answer json(String text) {
		return new Answer(200, "application/json", text.getBytes(StandardCharsets.UTF_8));
	}

	private final class Handler extends CefResourceHandlerAdapter {
		private volatile Answer answer;
		private int sent;

		@Override
		public boolean processRequest(CefRequest request, CefCallback callback) {
			// The request can only be read during this call.
			Request copy = new Request(request.getMethod(), URI.create(request.getURL()), body(request));
			Thread.startVirtualThread(() -> {
				answer = answer(copy);
				callback.Continue();
			});
			return true;
		}

		private static byte[] body(CefRequest request) {
			if (request.getPostData() == null) return new byte[0];
			Vector<CefPostDataElement> parts = new Vector<>();
			request.getPostData().getElements(parts);
			if (parts.isEmpty()) return new byte[0];
			byte[] data = new byte[parts.getFirst().getBytesCount()];
			parts.getFirst().getBytes(data.length, data);
			return data;
		}

		@Override
		public void getResponseHeaders(CefResponse response, IntRef length, StringRef redirect) {
			response.setStatus(answer.status());
			response.setMimeType(answer.type());
			response.setHeaderByName("Cache-Control", "no-store", true); // An update replaces the files under the same names.
			length.set(answer.body().length);
		}

		@Override
		public boolean readResponse(byte[] out, int space, IntRef count, CefCallback callback) {
			int size = Math.min(space, answer.body().length - sent);
			System.arraycopy(answer.body(), sent, out, 0, size);
			sent += size;
			count.set(size);
			return size > 0;
		}
	}
}
