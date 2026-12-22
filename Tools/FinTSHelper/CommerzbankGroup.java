import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.kapott.hbci.GV.HBCIJob;
import org.kapott.hbci.GV.HBCIJobImpl;
import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.passport.HBCIPassport;
import org.kapott.hbci.status.HBCIRetVal;
import org.kapott.hbci.status.HBCIStatus;

/// The rules of the dialog with Commerzbank and comdirect (issue #229). Each bank group keeps its rules in a file of its
/// own. A host is the one that hbci4java keeps, with its path, such as "fints.commerzbank.de/fints". The app decides its
/// rules by the same hosts, in Sources/Domain/Sync/CommerzbankServers.swift and Sources/FinTS/CommerzbankGroup.swift.
final class CommerzbankGroup {
	private CommerzbankGroup() {
	}

	/// The FinTS server of Commerzbank: the host "fints.commerzbank.de" or "hbci.commerzbank.de".
	static boolean commerzbank(String host) {
		String name = SavingsBanks.name(host);
		return name.equals("fints.commerzbank.de") || name.equals("hbci.commerzbank.de");
	}

	/// The FinTS server of comdirect: the host "fints.comdirect.de".
	static boolean comdirect(String host) {
		return SavingsBanks.name(host).equals("fints.comdirect.de");
	}

	/// The text with which comdirect asks to send a request again. Its return code is not known, so the text decides.
	static final String RESEND = "bitte senden sie die anfrage erneut";

	/// The answer of the bank in `result` that asks to send the request again, in an error or a warning of the job or
	/// of the message, or null.
	static HBCIRetVal resend(HBCIJobResult result) {
		if (result == null) return null;
		for (HBCIStatus status : new HBCIStatus[] {result.getJobStatus(), result.getGlobStatus()}) {
			if (status == null) continue;
			for (HBCIRetVal[] values : new HBCIRetVal[][] {status.getErrors(), status.getWarnings()}) {
				for (HBCIRetVal r : values) {
					if (r.text != null && r.text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").contains(RESEND)) return r;
				}
			}
		}
		return null;
	}

	/// The segment of each job that a refresh sends, by which the bank parameters say whether it needs a TAN.
	static final Map<String, String> SEGMENTS = Map.of("SaldoReq", "HKSAL", "KUmsAll", "HKKAZ", "KUmsAllCamt", "HKCAZ",
		"KreditkartenUmsatzDK", "DKKKU", "KreditkartenUmsatzHK", "HKKKU", "KreditkartenSaldoHK", "HKKKS", "WPDepotList", "HKWPD");

	/// Whether the job `name` needs no TAN in a dialog of its own: the PIN/TAN parameters of the bank (HIPINS) list its
	/// segment with "N", and it asks for no full history, for which a bank asks a TAN for transactions older than 90
	/// days. A job that the parameters do not list counts as one that needs a TAN.
	static boolean tanFree(Properties bpd, String name, String from) {
		String segment = SEGMENTS.get(name);
		if (segment == null || bpd == null || (from == null && !List.of("SaldoReq", "KreditkartenSaldoHK", "WPDepotList").contains(name))) return false;
		for (String key : bpd.stringPropertyNames()) {
			if (!key.contains(".ParPinTan.PinTanGV") || !key.endsWith(".segcode") || !segment.equals(bpd.getProperty(key))) continue;
			return "N".equals(bpd.getProperty(key.substring(0, key.length() - "segcode".length()) + "needtan"));
		}
		return false;
	}

	/// Whether comdirect asked to send the order of `job` again (#229), and the order needs no TAN (`tanFree`), so that the
	/// refresh asks for no second TAN for it. `SecondDialog` sends it once more. An order that hbci4java sent again with
	/// HKTAN needs a TAN, whatever the parameters say (`shouldRetryWithTan`). An answer that comdirect did not carry out
	/// otherwise fails its account with the text and the code of the bank, and one that it carried out with that text as a
	/// warning keeps its data.
	static boolean wantsAgain(HBCIPassport passport, HBCIJob job, String name, String from) {
		return comdirect(FinTSHelper.Callback.server) && !(job instanceof HBCIJobImpl<?> sentTwice && sentTwice.tanRequired())
			&& resend(job.getJobResult()) != null && !UnreadableAnswer.marked(job.getJobResult()) && tanFree(passport == null ? null : passport.getBPD(), name, from);
	}
}
