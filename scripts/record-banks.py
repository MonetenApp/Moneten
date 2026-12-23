#!/usr/bin/env python3
"""Records the bank parameters of the large banks without a login, one bank after the other (issue #661).

  record-banks.py --list    print the banks, and contact none
  record-banks.py DIR       ask each bank whose recording DIR does not hold yet

Only the owner runs it with DIR, in a terminal, with the product ID in FINTS_PRODUCT_ID:
docs/research/bank-access.md, "Record the large banks". It starts scripts/fints-probe-java.sh with --anonymous for each
bank, which takes the address from the bank directory of the repository, sends one request, and ends the dialog.

DIR gets one anonymized file for each bank. A bank that gives no parameters has its file, if one came, in DIR/failed, and
the next run asks it again. The script ends with status 1 when a bank is still missing.
"""

import importlib.util
import os
import re
import subprocess
import sys
import tempfile
import zipfile
from io import BytesIO
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent
# A bank that keeps the connection open must not stop the others.
LIMIT = 180

# The banks beside the savings banks: the name of the recording, the bank group, and a Bankleitzahl of the bank directory.
# The cooperative banks use two servers of Atruvia, and apoBank has its own.
BANKS = [
	("atruvia-1", "Cooperative banks, fints1.atruvia.de", "44160014"),
	("atruvia-2", "Cooperative banks, fints2.atruvia.de", "10090000"),
	("apobank", "Cooperative banks, apoBank", "30060601"),
	("dkb", "DKB", "12030000"),
	("ing", "ING", "50010517"),
	("comdirect", "comdirect", "20041111"),
	("commerzbank", "Commerzbank", "10040000"),
	("postbank", "Postbank", "10010010"),
	("deutsche-bank", "Deutsche Bank", "10070024"),
	("consorsbank", "Consorsbank", "76030080"),
	("targobank", "Targobank", "30020900"),
	("hypovereinsbank", "HypoVereinsbank", "10020890"),
	("1822direkt", "1822direkt", "50050222"),
	("baader-bank", "Baader Bank", "70033100"),
]
SAVINGS_BANK_SERVER = re.compile(r"(.+\.(?:s-fints-pt-[a-z]+|s-hbci))\.de")


def directory():
	"""The name and the FinTS address of each Bankleitzahl, from the bank list of hbci4java with the corrections of the
	project, as the probe reads it."""
	spec = importlib.util.spec_from_file_location("bank_data", ROOT / "scripts/bank-data.py")
	bank_data = importlib.util.module_from_spec(spec)
	spec.loader.exec_module(bank_data)
	jar = bank_data.core_jar(str(ROOT / bank_data.LOCK), None)
	with zipfile.ZipFile(BytesIO(jar)) as archive:
		data = archive.read(bank_data.BANK_LIST)
	entries = {}
	for line in bank_data.apply_corrections(data, str(ROOT / bank_data.CORRECTIONS)).decode("utf-8").splitlines():
		if bank_data.ENTRY.fullmatch(line):
			fields = line[9:].split("|")
			entries[line[:8]] = (fields[0].strip(), fields[5].strip())
	return entries


def banks(entries):
	"""BANKS, and one savings bank for each server of the savings banks: the one with the lowest Bankleitzahl that did not
	merge into another one ("-alt-"), when the server has one."""
	servers = {}
	for code, (name, url) in sorted(entries.items(), key=lambda e: ("-alt" in e[1][0], e[0])):
		server = SAVINGS_BANK_SERVER.fullmatch(urlsplit(url).hostname or "")
		if server:
			servers.setdefault(server.group(1), code)
	return BANKS + [("sparkasse-" + server, "Sparkasse, " + server + ".de", code) for server, code in sorted(servers.items())]


def reason(output):
	"""The last line of the probe that says something about the bank."""
	lines = [line.strip() for line in output.splitlines()]
	told = [line for line in lines if line and not line.startswith(("[", "Recorded ", "Read the complete file", "See the comment"))]
	return told[-1].removeprefix("FinTSProbeJava: ") if told else "the probe said nothing"


def ask(code, name, folder, probe):
	"""Asks one bank. It returns None when the recording is in `folder`, or else why it is not."""
	with tempfile.TemporaryDirectory(prefix=".asking-", dir=folder) as own:
		try:
			run = subprocess.run([*probe, "--anonymous", "--bank-code", code, "--record", own], capture_output=True, text=True, errors="replace", timeout=LIMIT)
			problem = None if run.returncode == 0 else reason(run.stderr + "\n" + run.stdout)
		except subprocess.TimeoutExpired:
			problem = "no answer within %d seconds" % LIMIT
		for file in Path(own).glob("*.txt"):
			target = folder if problem is None else folder / "failed"
			target.mkdir(mode=0o700, exist_ok=True)
			file.replace(target / (name + ".txt"))
			if problem is None:
				(folder / "failed" / (name + ".txt")).unlink(missing_ok=True)
			return problem
	return problem or reason(run.stdout)


def main(argv, probe, entries=None):
	"""`probe` has no default, so that a test without a stand-in fails and never starts the real probe."""
	if len(argv) != 1 or (argv[0].startswith("-") and argv[0] != "--list"):
		print(__doc__, file=sys.stderr)
		return 2
	if argv[0] == "--list":
		entries = entries or directory()
		for _, group, code in banks(entries):
			print("%-48s %s  %s" % (group, code, " ".join(entries.get(code, ("", "no address in the bank directory")))))
		return 0
	folder = Path(argv[0]).expanduser().resolve()
	if any((parent / ".git").exists() for parent in [folder, *folder.parents]):
		print("record-banks.py: the folder must lie outside every git checkout, so that no recording enters a repository unread.", file=sys.stderr)
		return 2
	product = os.environ.get("FINTS_PRODUCT_ID", "")
	if not product:
		print("record-banks.py: set FINTS_PRODUCT_ID to the product ID from the FinTS registration.", file=sys.stderr)
		return 2
	if not sys.stdin.isatty():
		print("record-banks.py: run it in a terminal. Only a person may start it, so it asked no bank.", file=sys.stderr)
		return 2
	# Before the first bank, because a stop at LIMIT would leave a running download or compiler behind.
	if subprocess.run([*probe, "--compile-only"]).returncode != 0:
		print("record-banks.py: the probe did not build, so it asked no bank.", file=sys.stderr)
		return 2
	entries = entries or directory()
	folder.mkdir(mode=0o700, parents=True, exist_ok=True)
	table, asked = [], banks(entries)
	for number, (name, group, code) in enumerate(asked, 1):
		if (folder / (name + ".txt")).exists():
			table.append((group, "recorded", "in an earlier run"))
			continue
		if not entries.get(code, ("", ""))[1]:
			table.append((group, "failed", "no address in the bank directory"))
			continue
		print("%d of %d: %s" % (number, len(asked), group), flush=True)
		problem = ask(code, name, folder, probe)
		table.append((group, "failed" if problem else "recorded", (problem or "").replace(product, "(product ID)")))
	print()
	for row in table:
		print(("%-48s %-8s  %s" % row).rstrip())
	missing = sum(state == "failed" for _, state, _ in table)
	print("\n%d of %d banks recorded in %s." % (len(table) - missing, len(table), folder))
	if missing:
		print("Run the script again to ask only the missing banks.")
	return 1 if missing else 0


if __name__ == "__main__":
	sys.exit(main(sys.argv[1:], [str(ROOT / "scripts/fints-probe-java.sh")]))
