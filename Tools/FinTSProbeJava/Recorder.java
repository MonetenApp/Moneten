// Records the dialogs of the probe as test data (issue #650). hbci4java hands each message to the callback of the probe
// before it leaves and after it arrives, without the Base64 of the transport. The recorder keeps only what Anonymizer
// makes of it, so no raw message outlives the call, and it writes the file once, at the end of the run.
//
// The file is text. Lines that start with "#" come first and explain it. "=== request" and "=== answer" start a
// message. Inside a message a line end is only there to read it, and "\r", "\n", "\\", and "\x00" stand for characters
// of the message.

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.kapott.hbci.callback.HBCICallback;

final class Recorder {
	/// One message of the dialogs, to the bank or from it.
	record Message(boolean request, String text) { }

	static final String NOTE = """
		# FinTS dialogs, recorded by Tools/FinTSProbeJava and anonymized by its Anonymizer.
		# Read the complete file before you share it: docs/research/bank-access.md, "Record a dialog".
		""";

	private final Anonymizer anonymizer = new Anonymizer();
	private final List<Message> messages = new ArrayList<>();
	/// The values of the login that no recording may hold, whatever the anonymizer made of the messages.
	private final Set<String> forbidden = new HashSet<>();

	/// Takes the messages from the status callbacks of hbci4java. An answer comes a second time without its envelope
	/// (STATUS_MSG_RAW_RECV), which the recording leaves out.
	void status(int tag, Object[] o) {
		if (tag != HBCICallback.STATUS_MSG_RAW_SEND && tag != HBCICallback.STATUS_MSG_RAW_RECV_ENCRYPTED) return;
		messages.add(new Message(tag == HBCICallback.STATUS_MSG_RAW_SEND, anonymizer.message(o[0].toString())));
	}

	void forbid(String value) {
		if (value != null) forbidden.add(value.strip());
	}

	List<Message> messages() {
		return messages;
	}

	/// Whether `text` holds `value` as it is, with the escapes of FinTS, or in Base64 at any of its three positions, in
	/// ISO 8859-1 or in UTF-8. A value of two or three characters counts only between other characters than letters and
	/// digits, because it can be a part of anything. One character, or a value that looks like a placeholder, tells nothing.
	static boolean holds(String text, String value) {
		if (value.length() < 2 || value.matches("1+|X+")) return false;
		if (value.length() < 4) return Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(value) + "(?![A-Za-z0-9])").matcher(text).find();
		for (Charset charset : List.of(StandardCharsets.ISO_8859_1, StandardCharsets.UTF_8)) {
			byte[] bytes = value.getBytes(charset);
			String sent = new String(bytes, StandardCharsets.ISO_8859_1);
			if (text.contains(sent) || text.contains(sent.replaceAll("[?+:'@]", "?$0"))) return true;
			for (int before = 0; before < 3; before++) {
				byte[] shifted = new byte[before + bytes.length];
				System.arraycopy(bytes, 0, shifted, before, bytes.length);
				// The characters that depend only on the value, and not on its neighbors.
				String encoded = Base64.getEncoder().withoutPadding().encodeToString(shifted);
				if (text.contains(encoded.substring((before * 8 + 5) / 6, shifted.length * 8 / 6))) return true;
			}
		}
		return false;
	}

	/// The folder of --record, which only the user can read when it is new. It must not lie in a git checkout, so that no
	/// recording enters a repository by accident. It is made here, before the PIN, so that no login is spent on a recording
	/// that cannot be written.
	static Path folder(String name) throws IOException {
		Path folder = Path.of(name).toAbsolutePath().normalize(), existing = folder;
		while (!Files.exists(existing)) existing = existing.getParent();
		outsideCheckout(existing);
		if (Files.exists(folder) && !Files.isDirectory(folder)) throw new IllegalArgumentException("--record needs a folder and not a file");
		try {
			create(folder);
		} catch (IOException e) {
			throw new IllegalArgumentException("--record needs a folder that you can write to");
		}
		if (!Files.isWritable(folder)) throw new IllegalArgumentException("--record needs a folder that you can write to");
		return folder;
	}

	private static void create(Path folder) throws IOException {
		Files.createDirectories(folder, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
	}

	/// The path of `folder` without links.
	private static Path outsideCheckout(Path folder) throws IOException {
		Path real = folder.toRealPath();
		for (Path p = real; p != null; p = p.getParent()) {
			if (Files.exists(p.resolve(".git"))) throw new IllegalArgumentException("--record needs a folder outside every git checkout");
		}
		return real;
	}

	/// Writes the recording into `folder` as a file that only the user can read, and returns it. Null without a message. It
	/// fails without a file when a value of the login is still in the messages.
	Path save(Path folder, String mode) throws IOException {
		if (messages.isEmpty()) return null;
		// The size of a message is a number of twelve digits, which can hold a short PIN by chance.
		String all = String.join("\n", messages.stream().map(Message::text).toList()).replaceAll("(HNHBK:1:3\\+)\\d{12}", "$1");
		for (String value : forbidden) {
			if (holds(all, value)) throw new IllegalStateException("the recording still held a value of the login, so nothing was written");
		}
		create(folder);
		// Again, because a login takes minutes, and a link or a new checkout can change where the folder lies.
		Path real = outsideCheckout(folder);
		String name = "fints-" + mode + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
		for (int i = 1; ; i++) {
			Path file = real.resolve(name + (i == 1 ? "" : "-" + i) + ".txt");
			try {
				Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
			} catch (FileAlreadyExistsException e) {
				continue;
			}
			Files.writeString(file, write(NOTE, messages));
			return file;
		}
	}

	static String write(String note, List<Message> messages) {
		StringBuilder out = new StringBuilder(note);
		for (Message m : messages) {
			out.append(m.request() ? "=== request\n" : "=== answer\n");
			StringBuilder line = new StringBuilder();
			for (char c : m.text().toCharArray()) {
				switch (c) {
					case '\\' -> line.append("\\\\");
					case '\r' -> line.append("\\r");
					case '\n' -> line.append("\\n");
					default -> line.append(c >= ' ' && c < 127 ? String.valueOf(c) : String.format("\\x%02x", (int) c));
				}
				if (c != '\'' && c != '\n') continue;
				out.append(line).append('\n');
				line.setLength(0);
			}
			if (line.length() > 0) out.append(line).append('\n');
		}
		return out.toString();
	}

	static List<Message> read(String file) {
		List<Message> messages = new ArrayList<>();
		StringBuilder text = null;
		boolean request = false;
		for (String line : file.split("\n")) {
			if (line.equals("=== request") || line.equals("=== answer")) {
				if (text != null) messages.add(new Message(request, text.toString()));
				text = new StringBuilder();
				request = line.equals("=== request");
			} else if (text != null) {
				text.append(unescaped(line));
			} else if (!line.startsWith("#")) {
				throw new IllegalArgumentException("a line before the first message: this is no recording of the probe");
			}
		}
		if (text != null) messages.add(new Message(request, text.toString()));
		return messages;
	}

	private static String unescaped(String line) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (c != '\\') {
				out.append(c);
				continue;
			}
			switch (line.charAt(++i)) {
				case 'r' -> out.append('\r');
				case 'n' -> out.append('\n');
				case 'x' -> {
					out.append((char) Integer.parseInt(line.substring(i + 1, i + 3), 16));
					i += 2;
				}
				default -> out.append(line.charAt(i));
			}
		}
		return out.toString();
	}
}
