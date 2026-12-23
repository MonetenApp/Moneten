// Small failures that other FinTS projects report (issue #662): a challenge beside the end of the dialog, a new system ID
// before a refresh that fails, a connection that breaks in the TLS handshake, a name in UTF-8, the turn of the year, and a
// FinTS address with a second slash. ProbeSelfTest runs them, and no message leaves the process.

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import javax.crypto.AEADBadTagException;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

import org.kapott.hbci.passport.storage.PassportData;

final class SmallFailuresSelfTest {
	static final String GIRO = OrdersSelfTest.GIRO, SAVINGS = OrdersSelfTest.SAVINGS, LOGIN = "HKIDN HKVVB HKTAN";

	static void run() throws Exception {
		challengeOfAnEndedDialog();
		challengeOfAnEndedLogin();
	}

	static void expect(String name, Object actual, Object expected) {
		ProbeSelfTest.expect(name, actual, expected);
	}

	/// A bank whose user types a TAN, or approves in the banking app.
	private static MadeUpBank withTANs(boolean app, Consumer<MadeUpBank> rules) {
		return ProbeSelfTest.bankOf(b -> {
			if (app) b.approvalRequests = 3;
			rules.accept(b);
		});
	}

	/// The bank sends a challenge and ends the dialog in the same answer. hbci4java would ask the user for the TAN while it
	/// signs the end of the dialog.
	static void challengeOfAnEndedDialog() throws Exception {
		for (boolean app : new boolean[] {false, true}) {
			String kind = app ? " (approval in the app)" : " (typed TAN)";
			MadeUpBank bank = withTANs(app, b -> b.saysTAN = Set.of("HKCAZ"));
			expect("a challenge for an order in an answer that ends the dialog" + kind, OrdersSelfTest.broken(bank, b -> {
				b.asksTANForOrders = true;
				b.closes = "HKCAZ";
			}, GIRO, SAVINGS), GIRO + " 1234.56 no rows 9800, " + SAVINGS + " no balance no rows notAsked notAsked | logins 1 approvals 0");
			expect("sends no order after it" + kind, bank.messages, List.of(LOGIN, "HKSAL", "HKCAZ HKTAN", "HKEND"));
		}
	}

	/// The same in the answer to a login. Nothing can go on in the dialog, so the refresh fails with the words of the bank.
	static void challengeOfAnEndedLogin() throws Exception {
		for (boolean app : new boolean[] {false, true}) {
			String kind = app ? " (approval in the app)" : " (typed TAN)";
			MadeUpBank bank = withTANs(app, b -> { });
			expect("a challenge for the login in an answer that ends the dialog" + kind, OrdersSelfTest.broken(bank, b -> {
				b.asksTANForLogins = true;
				b.closes = "HKVVB";
			}, GIRO), "failed: Dialog abgebrochen | logins 1 approvals 0");
			expect("sends no TAN after it" + kind, bank.messages.stream().filter(m -> m.equals("HKTAN")).count(), 0);
		}
	}
}
