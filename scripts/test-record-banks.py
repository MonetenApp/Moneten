#!/usr/bin/env python3
"""Tests of scripts/record-banks.py, run by scripts/check.sh and by scripts/fints-probe-java.sh --build-only. A script
stands in for the probe, so no test starts Java or contacts a bank. Only `directory` reads the real bank list, from the jar
of hbci4java."""

import contextlib
import importlib.util
import io
import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location("record_banks", ROOT / "scripts/record-banks.py")
record_banks = importlib.util.module_from_spec(spec)
spec.loader.exec_module(record_banks)

PRODUCT = "MADEUP0PRODUCT4711"
BANKS = [("one", "Bank One", "10000001"), ("two", "Bank Two", "10000002"), ("three", "Bank Three", "10000003")]
ENTRIES = {code: (group, "https://%s.invalid/fints" % name) for name, group, code in BANKS}

# The probe: it notes the build and each call, and behaves as the file with the name of the Bankleitzahl says.
STAND_IN = '''
import os, sys, time
here = os.path.dirname(os.path.abspath(__file__))
build = os.path.join(here, "build")
if sys.argv[1:] == ["--compile-only"]:
	if os.path.exists(os.path.join(here, "broken")):
		sys.exit(1)
	open(build, "w").close()
	sys.exit(0)
assert os.path.exists(build), "a bank before the build"
anonymous, bank_code, code, record_to, folder = sys.argv[1:]
assert (anonymous, bank_code, record_to) == ("--anonymous", "--bank-code", "--record")
product = os.environ["FINTS_PRODUCT_ID"]
with open(os.path.join(here, "calls"), "a") as calls:
	calls.write(code + "\\n")
answer = open(os.path.join(here, code)).read() if os.path.exists(os.path.join(here, code)) else "records"
def record(text):
	with open(os.path.join(folder, "fints-anonymous-20261103-101559.txt"), "w") as f:
		f.write(text)
	print("Recorded 4 messages in " + folder + "\\nRead the complete file before you share it.")
if answer == "records":
	print("Bank: Musterbank")
	record("recording of " + code)
elif answer == "refuses":
	print("[error] a line of hbci4java")
	print("The bank does not know the product ID " + product + " (9078).")
	print(product, file=sys.stderr)
	record("refusal of " + code)
	sys.exit(1)
elif answer == "nothing recorded":
	print("Bank: Musterbank")
	print("FinTSProbeJava: no recording: the recording still held a value of the login, so nothing was written")
elif answer == "hangs":
	time.sleep(60)
'''


class RecordBanksTests(unittest.TestCase):
	def setUp(self):
		temporary = tempfile.TemporaryDirectory()
		self.addCleanup(temporary.cleanup)
		self.dir = Path(temporary.name).resolve()
		self.probe = self.dir / "probe.py"
		self.probe.write_text(STAND_IN)
		self.folder = self.dir / "recordings"

	def run_script(self, *argv, product=PRODUCT, terminal=True):
		"""The status, and everything that the script printed."""
		out = io.StringIO()
		environment = {"FINTS_PRODUCT_ID": product} if product is not None else {}
		with mock.patch.dict(os.environ, environment), mock.patch.object(record_banks, "BANKS", BANKS), mock.patch("sys.stdin") as stdin, \
				contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
			if product is None:
				os.environ.pop("FINTS_PRODUCT_ID", None)
			stdin.isatty.return_value = terminal
			status = record_banks.main(list(argv) or [str(self.folder)], [sys.executable, str(self.probe)], ENTRIES)
		self.assertNotIn(PRODUCT, out.getvalue())
		return status, out.getvalue()

	def answers(self, code, answer):
		(self.dir / code).write_text(answer)

	def calls(self):
		"""The banks that the probe asked since the last call."""
		path = self.dir / "calls"
		asked = path.read_text().split() if path.exists() else []
		path.unlink(missing_ok=True)
		return asked

	def test_records_every_bank_in_a_file_of_its_name(self):
		status, output = self.run_script()
		self.assertEqual(status, 0, output)
		self.assertEqual(self.calls(), ["10000001", "10000002", "10000003"])
		self.assertEqual({p.name: p.read_text() for p in self.folder.iterdir()},
			{"one.txt": "recording of 10000001", "two.txt": "recording of 10000002", "three.txt": "recording of 10000003"})
		self.assertEqual(self.folder.stat().st_mode & 0o777, 0o700)
		self.assertIn("3 of 3 banks recorded", output)

	def test_a_failing_bank_stops_no_other_and_the_next_run_asks_only_that_one(self):
		self.answers("10000002", "refuses")
		status, output = self.run_script()
		self.assertEqual(status, 1)
		self.assertEqual(self.calls(), ["10000001", "10000002", "10000003"])
		self.assertRegex(output, r"(?m)^Bank One +recorded$")
		self.assertRegex(output, r"(?m)^Bank Two +failed +The bank does not know the product ID \(product ID\) \(9078\)\.$")
		self.assertRegex(output, r"(?m)^Bank Three +recorded$")
		self.assertFalse((self.folder / "two.txt").exists())
		self.assertEqual((self.folder / "failed/two.txt").read_text(), "refusal of 10000002")

		self.answers("10000002", "records")
		status, output = self.run_script()
		self.assertEqual(status, 0, output)
		self.assertEqual(self.calls(), ["10000002"])
		self.assertRegex(output, r"(?m)^Bank One +recorded +in an earlier run$")
		self.assertEqual(list((self.folder / "failed").iterdir()), [], "a recorded bank did not fail")
		self.assertEqual(self.run_script()[0], 0)
		self.assertEqual(self.calls(), [])

	def test_a_probe_that_wrote_no_file_did_not_record(self):
		self.answers("10000001", "nothing recorded")
		status, output = self.run_script()
		self.assertEqual(status, 1)
		self.assertRegex(output, r"(?m)^Bank One +failed +no recording: the recording still held a value of the login")
		self.assertEqual(sorted(p.name for p in self.folder.iterdir()), ["three.txt", "two.txt"])

	def test_a_bank_that_hangs_stops_no_other(self):
		self.answers("10000001", "hangs")
		with mock.patch.object(record_banks, "LIMIT", 1):
			status, output = self.run_script()
		self.assertEqual(status, 1)
		self.assertRegex(output, r"(?m)^Bank One +failed +no answer within 1 seconds$")
		self.assertTrue((self.folder / "three.txt").exists())

	def test_builds_the_probe_once_before_the_first_bank_and_without_the_limit(self):
		with mock.patch.object(record_banks.subprocess, "run", wraps=record_banks.subprocess.run) as run:
			status, output = self.run_script()
		self.assertEqual(status, 0, output)
		self.assertEqual([(call.args[0][2], call.kwargs.get("timeout")) for call in run.call_args_list],
			[("--compile-only", None)] + [("--anonymous", record_banks.LIMIT)] * 3)

	def test_asks_no_bank_when_the_probe_does_not_build(self):
		self.answers("broken", "")
		status, output = self.run_script()
		self.assertEqual(status, 2)
		self.assertIn("the probe did not build", output)
		self.assertEqual(self.calls(), [])
		self.assertFalse(self.folder.exists())

	def test_a_bank_without_an_address_is_not_asked(self):
		with mock.patch.dict(ENTRIES, {"10000002": ("Bank Two", "")}):
			status, output = self.run_script()
		self.assertEqual(status, 1)
		self.assertRegex(output, r"(?m)^Bank Two +failed +no address in the bank directory$")
		self.assertEqual(self.calls(), ["10000001", "10000003"])

	def test_asks_no_bank_with_a_folder_in_a_checkout(self):
		checkout = self.dir / "checkout"
		(checkout / "sub").mkdir(parents=True)
		# A worktree has a file ".git", and a clone a folder.
		(checkout / ".git").touch()
		(self.dir / "link").symlink_to(checkout / "sub")
		for folder in (ROOT, ROOT / "Tools/FinTSProbeJava/Dialogs", ROOT / "new/folder", checkout / "sub/new", self.dir / "link/new"):
			status, output = self.run_script(str(folder))
			self.assertEqual(status, 2, folder)
			self.assertIn("outside every git checkout", output)
		self.assertFalse((ROOT / "new").exists())
		self.assertEqual(self.calls(), [])

	def test_asks_no_bank_without_a_product_id_or_a_terminal(self):
		for product in (None, ""):
			status, output = self.run_script(product=product)
			self.assertEqual(status, 2)
			self.assertIn("set FINTS_PRODUCT_ID", output)
		status, output = self.run_script(terminal=False)
		self.assertEqual(status, 2)
		self.assertIn("run it in a terminal", output)
		self.assertFalse(self.folder.exists())
		self.assertEqual(self.calls(), [])

	def test_the_list_and_a_wrong_argument_ask_no_bank(self):
		status, output = self.run_script("--list", product=None, terminal=False)
		self.assertEqual(status, 0)
		self.assertRegex(output, r"(?m)^Bank Two +10000002  Bank Two https://two\.invalid/fints$")
		self.assertEqual(self.run_script("--lst")[0], 2)
		self.assertEqual(self.calls(), [])

	def test_one_savings_bank_for_each_server(self):
		entries = {
			"10000009": ("Sparkasse Alt -alt-", "https://banking-be3.s-fints-pt-be.de/fints30"),
			"20000001": ("Sparkasse Beispiel", "https://banking-be3.s-fints-pt-be.de/fints30"),
			"20000002": ("Sparkasse Muster", "https://banking-be3.s-fints-pt-be.de/fints30"),
			"30000001": ("Sparkasse Nur -alt-", "https://hbci-pintan-wf.s-hbci.de/PinTanServlet"),
			"40000001": ("Keine Sparkasse", "https://s-hbci.de.bank.invalid/fints"),
			"50000001": ("Ohne Adresse", ""),
		}
		self.assertEqual(record_banks.banks(entries)[len(record_banks.BANKS):], [
			("sparkasse-banking-be3.s-fints-pt-be", "Sparkasse, banking-be3.s-fints-pt-be.de", "20000001"),
			("sparkasse-hbci-pintan-wf.s-hbci", "Sparkasse, hbci-pintan-wf.s-hbci.de", "30000001"),
		])

	def test_the_bank_directory_takes_the_jar_of_the_repository_from_every_folder(self):
		if not list((ROOT / ".build/hbci4java/lib").glob("hbci4j-core-*.jar")):
			self.skipTest("scripts/hbci4java-jars.sh has not downloaded the jar yet")
		self.addCleanup(os.chdir, os.getcwd())
		os.chdir(self.dir)
		with mock.patch("urllib.request.urlopen", side_effect=AssertionError("a download")):
			self.assertIn("12030000", record_banks.directory())

	def test_the_bank_directory_has_an_address_for_every_bank(self):
		entries = record_banks.directory()
		asked = record_banks.banks(entries)
		self.assertEqual([group for _, group, code in asked if not entries.get(code, ("", ""))[1].startswith("https://")], [])
		servers = [entries[code][1] for _, _, code in asked]
		self.assertEqual(len(servers), len(set(servers)), "two banks share an address, so one server gets two requests")
		self.assertEqual(len({name for name, _, _ in asked}), len(asked))
		self.assertEqual(entries["30330800"][1], "https://banking.flatexdegiro.com/hbci", "the corrections of the project count")


if __name__ == "__main__":
	unittest.main()
