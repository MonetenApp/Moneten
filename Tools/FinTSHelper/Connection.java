// The connection to the bank, which starts the TLS handshake once more when it fails with a wrong tag. Some banks fail it now
// and then, and the next try works (hbci4j/hbci4java#143, issue #662).

import java.io.IOException;
import java.util.List;

import javax.crypto.AEADBadTagException;

import org.kapott.hbci.comm.Comm;
import org.kapott.hbci.comm.CommPinTan;
import org.kapott.hbci.manager.MsgGen;
import org.kapott.hbci.passport.HBCIPassportInternal;
import org.kapott.hbci.protocol.MSG;

/// It passes everything on to `CommPinTan`, which is final.
final class Connection extends Comm {
	private final Comm bank;

	Connection(HBCIPassportInternal passport, Comm bank) {
		super(passport);
		this.bank = bank;
	}

	/// Sends a message and reads the answer. The message goes once more only when the bank cannot have it. hbci4java opens a
	/// new connection for each message.
	@Override
	public MSG pingpong(String name, MSG message) {
		try {
			return bank.pingpong(name, message);
		} catch (RuntimeException e) {
			if (!brokenHandshake(e)) throw e;
			FinTSHelper.diagnostic("FinTSHelper: the TLS handshake failed with a wrong tag, trying once more");
			return bank.pingpong(name, message);
		}
	}

	/// Whether the connection broke in the TLS handshake because a tag was wrong. `CommPinTan.ping` calls `connect`, which
	/// does the handshake, before it writes the message, so an error that came through that call proves that nothing of the
	/// message went out. A PIN or a TAN must never go out twice, so an error without that proof gets no second try: a wrong
	/// tag while the message goes out, or in the answer, and an error without a trace.
	static boolean brokenHandshake(Throwable e) {
		List<Throwable> causes = FinTSHelper.causes(e);
		return causes.stream().anyMatch(t -> t instanceof AEADBadTagException) && causes.stream().anyMatch(t -> t instanceof IOException && thrownByConnect(t.getStackTrace()));
	}

	private static boolean thrownByConnect(StackTraceElement[] trace) {
		for (int i = 1; i < trace.length; i++) {
			if (trace[i].getClassName().equals(CommPinTan.class.getName()) && trace[i].getMethodName().equals("ping")) return trace[i - 1].getMethodName().equals("connect");
		}
		return false;
	}

	@Override
	public void close() {
		bank.close();
	}

	// `pingpong` and `close` of `bank` call its own ones.
	@Override
	protected void ping(MSG message) {
		throw new UnsupportedOperationException();
	}

	@Override
	protected StringBuffer pong(MsgGen gen) {
		throw new UnsupportedOperationException();
	}

	@Override
	protected void closeConnection() {
		throw new UnsupportedOperationException();
	}
}
