// Replays a recording through FinTSHelper: the helper runs the refresh of the app, and the answers of the recording take
// the place of the bank. hbci4java opens its connections through java.net.URL, so an https handler of this process is
// enough, and the helper needs no seam. Nothing here reaches a network.

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.kapott.hbci.manager.HBCIUtils;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.structures.Konto;

final class Replay {
	/// Answers one FinTS message, both without the Base64 of the transport.
	interface Bank {
		String answer(String request) throws IOException;
	}

	/// The bank behind every https address, once `install` ran.
	static Bank bank;

	/// A step of a connection that a check can let fail.
	interface Step {
		void run() throws IOException;
	}

	/// Run when a connection starts, when it takes the message, and when it gives the answer.
	static Step connecting = () -> { }, sending = () -> { }, receiving = () -> { };

	/// The address of the last connection.
	static String address;

	private static boolean installed;

	/// Puts `bank` behind every https address of this process, and only then lets the helper connect. Java allows this once.
	static synchronized void install() {
		if (installed) return;
		installed = true;
		URL.setURLStreamHandlerFactory(protocol -> !protocol.equals("https") ? null : new URLStreamHandler() {
			@Override
			protected URLConnection openConnection(URL url) {
				address = url.toString();
				return new Connection(url);
			}
		});
		FinTSHelper.Passport.mayConnect = true;
	}

	private static final class Connection extends HttpURLConnection {
		private final ByteArrayOutputStream sent = new ByteArrayOutputStream();

		Connection(URL url) {
			super(url);
		}

		@Override
		public void connect() throws IOException {
			connecting.run();
		}

		@Override
		public void disconnect() {
		}

		@Override
		public boolean usingProxy() {
			return false;
		}

		@Override
		public OutputStream getOutputStream() throws IOException {
			sending.run();
			return sent;
		}

		@Override
		public int getContentLength() {
			return -1;
		}

		@Override
		public InputStream getInputStream() throws IOException {
			String request = new String(Base64.getMimeDecoder().decode(sent.toByteArray()), StandardCharsets.ISO_8859_1);
			byte[] answer = Base64.getEncoder().encode(bank.answer(request).getBytes(StandardCharsets.ISO_8859_1));
			receiving.run();
			return new ByteArrayInputStream(answer);
		}
	}

	/// The codes of the segments of a message, without the TAN method and the values.
	static List<String> codes(String message) {
		return Anonymizer.parse(message).flat().stream().map(Anonymizer.Message::code).toList();
	}

	/// Answers each request with the next answer of the recording. The request must have the segments of the recorded one,
	/// or else the helper no longer sends what the probe sent, and the recording proves nothing.
	static Bank recorded(List<Recorder.Message> messages, List<String> differences) {
		int[] next = {0};
		return request -> {
			int i = next[0];
			if (i >= messages.size()) {
				differences.add("the helper sent " + codes(request) + " after the end of the recording");
				throw new ConnectException("the recording ends here");
			}
			List<String> expected = codes(messages.get(i).text());
			if (!codes(request).equals(expected)) differences.add("message " + (i + 1) + ": the helper sent " + codes(request) + ", and the recording has " + expected);
			boolean answered = i + 1 < messages.size() && !messages.get(i + 1).request();
			next[0] = answered ? i + 2 : i + 1;
			if (!answered) throw new ConnectException("the recording has no answer");
			return messages.get(i + 1).text();
		};
	}

	/// The value of a component of the first segment `code` in the encrypted requests, or null.
	private static String sent(List<Recorder.Message> messages, String code, int field, int component) {
		for (Recorder.Message m : messages) {
			if (!m.request() || !m.text().contains("HNVSD")) continue;
			for (List<List<String>> s : Anonymizer.parse(m.text()).flat()) {
				if (!Anonymizer.Message.code(s).equals(code)) continue;
				String value = s.get(field).get(component);
				if (!code.equals("HNSHK") || !value.equals("999")) return value.replaceAll("\\?(.)", "$1");
			}
		}
		return null;
	}

	/// Starts hbci4java as `FinTSHelper.run` does, for a dialog with `bank`. It installs `bank` itself, because a check
	/// that uses the address of a real bank would otherwise reach that bank.
	static void start(FinTSHelper.Callback callback) {
		install();
		callback.host = "replay.invalid/fints";
		callback.port = 443;
		Properties props = new Properties();
		props.setProperty("log.loglevel.default", "3");
		props.setProperty("client.product.name", "replay");
		props.setProperty("client.product.version", "1");
		props.setProperty("client.passport.PinTan.init", "1");
		HBCIUtils.init(props, callback);
	}

	/// The lines that the helper sends to the app when it refreshes every account of the recorded login, and the report
	/// about the bank parameters of the login (`Risks`). The lines "alive" are left out, and the passport in "state", which
	/// holds the time of the run.
	static List<String> lines(List<Recorder.Message> messages) {
		List<String> differences = new ArrayList<>();
		bank = recorded(messages, differences);
		String user = sent(messages, "HKIDN", 2, 0), method = sent(messages, "HNSHK", 2, 0);
		List<Object> accounts = new ArrayList<>();
		Map<String, Object> command = FinTSHelper.message("refresh", "bankCode", sent(messages, "HKIDN", 1, 1), "user", user, "accounts", accounts);
		FinTSHelper.Callback callback = new FinTSHelper.Callback(command) {
			@Override
			String ask(Map<String, Object> request) {
				request.put("id", ++lastID);
				FinTSHelper.send(request);
				return switch (FinTSHelper.string(request, "kind")) {
					case "tanMethod" -> method;
					case "tanMedium" -> ((List<?>) request.get("media")).stream().map(String::valueOf).findFirst().orElse("");
					default -> "11111";
				};
			}

			@Override
			public void callback(HBCIPassport passport, int reason, String msg, int datatype, StringBuffer retData) {
				try {
					super.callback(passport, reason, msg, datatype, retData);
				} catch (FinTSHelper.Failure e) {
					// The data of a flicker code or an image is masked, so it does not read. The user typed a TAN here.
					if (reason != NEED_PT_TAN && reason != NEED_PT_PHOTOTAN && reason != NEED_PT_QRTAN) throw e;
					set(retData, "11111");
				}
			}
		};
		start(callback);
		FinTSHelper.Passport.loaded = null;
		FinTSHelper.Passport.user = user;
		Properties parameters = new Properties();
		List<String> lines;
		try {
			lines = new ArrayList<>(SelfTest.sent(() -> {
				try {
					FinTSHelper.dialog("refresh", command, callback, passport -> {
						FinTSHelper.Orders orders = new FinTSHelper.Bank(passport);
						parameters.putAll(passport.getBPD());
						for (Konto k : orders.accounts()) {
							String id = k.iban != null ? k.iban : FinTSHelper.present(k.subnumber) ? k.number + "/" + k.subnumber : k.number;
							accounts.add(FinTSHelper.message("account", "id", id, "from", "2011-01-01"));
						}
						return orders;
					});
				} catch (IOException | RuntimeException e) {
					FinTSHelper.send(FinTSHelper.failure(e));
				}
			}));
			lines.removeIf(l -> l.equals("{\"type\":\"alive\"}"));
			lines.replaceAll(l -> l.startsWith("{\"type\":\"state\"") ? "{\"type\":\"state\"}" : l);
			// The bank offers the last days before today, so the first day of an answer differs each day.
			lines.replaceAll(l -> l.replaceFirst("(\"type\":\"transactions\",\"from\":)\"[0-9-]+\"", "$1\"2011-01-01\""));
			lines.addAll(differences);
		} finally {
			FinTSHelper.Passport.user = null;
			HBCIUtils.done();
		}
		lines.addAll(Risks.lines(parameters));
		return lines;
	}
}
