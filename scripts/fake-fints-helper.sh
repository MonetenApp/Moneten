#!/bin/sh
# A made-up FinTS helper for a debug build: it speaks the JSON lines of Sources/FinTS/HelperProtocol.swift
# for the bank "Musterbank" (12030000) and contacts no bank. Start the app with it:
#   open -g --env MONETEN_DATA_DIR=<folder> --env MONETEN_DEBUG_DIR=<folder> --env MONETEN_KEYCHAIN_PATH=<file> \
#     --env MONETEN_FINTS_HELPER="$PWD/scripts/fake-fints-helper.sh" dist/Moneten.app
# The keychain file is a throwaway one, made with `security create-keychain` as scripts/check-debug-log.sh does.
# The login asks for a PIN and a TAN. The PIN has 4 to 10 characters, 0000 is wrong, and any other works.
# The TAN dialog of the login offers to change from pushTAN to mobileTAN, which asks for a TAN medium
# and then for the SMS code. The login lists
# "Girokonto" with the test IBAN, "Tagesgeld", and "Kreditkarte". The state of the access counts the
# refreshes: the second refresh fails "Tagesgeld" with an error of the bank, and the others succeed.
# A refresh of "Kreditkarte" alone fails the access with a return code that is a name and not a number, as a
# broken helper could send it.
# The login and every refresh send the notice of the bank about maintenance.
# A refresh of the full history, the first one and an enforced one, brings one more "Girokonto" row from 30 days ago.
# The login "neu" brings one more "Girokonto" row with each refresh, a deposit on even runs and a withdrawal on odd ones.
# The login "kreditkarte" lists "Girokonto" and the credit card "Visa Card" with a 16 digit card number, whose refresh
# brings its balance and one transaction from the card statement, as the card job DKKKU of DKB does, with an original
# amount in US dollars. The rent of "Girokonto" has a deviating recipient.
# The login "karteohnejobs" lists only "Visa Card" with a 16 digit card number, whose refresh fails as an account that
# allows no job that the helper knows.
# The login "unterkonten" lists two subaccounts of the account number 9 in place of these accounts.
# The login "depot" lists "Girokonto" and three securities accounts: "Depot", whose refresh brings its value
# and four positions (a share with a purchase price, a fund without one, a share in US dollars with an
# exchange rate, a name padded as in the fixed-width fields of a bank, and an average purchase price of six
# places, and a bond with a nominal amount and accrued interest; all but the share in US dollars with a CFI code
# of their asset class), "Leeres Depot", which is empty, and
# "Fondsdepot", which the bank does not offer through FinTS.
# The login "depotkauf" lists the same accounts. Its refresh of "Depot" brings 45 units of "Musterwerke AG" at the purchase
# price 21,00 € on odd runs and 40 units at 20,00 € on even ones, as a purchase and a sale change the average price.
# The login "ohneiban" lists "Girokonto" by its number 0000202051, "Tagesgeld", and "Depot" (7654321), all without an IBAN
# and a BIC, as a bank can list its accounts, so the setup compares them by number and Bankleitzahl.
# The login "langtext" lists only "Tagesgeld". Its refresh sends the transactions of "Tagesgeld" with the
# error 9210 of the balance request, and then a notice of 100 lines. The refresh of the login "wartung" sends a
# notice about maintenance and then fails the login with 9800. The login "setupwartung" does the same in the setup.
# The setup login and the refresh of the login "gesperrt" fail with the block 3938, and those of "deaktiviert" with the
# answer of a Sparkasse whose user blocked the app in its online banking, and those of "erneuern" with the answer of ING
# that it accepts the login only after a login on its website. The setup of "ingsperre" works, and each of its refreshes fails
# with that answer of ING. The refresh of "ohnetan" fails
# with no TAN method, of "falschetan" with the wrong TAN 9941 after a TAN request, and of "abgelehnt" with an approval
# in the app that the bank reports as declined after 3 seconds, or after the seconds in MONETEN_FAKE_APPROVAL_SECONDS,
# which the tests set to 0.
# The refresh of "ersetzt" fails with the answer of the Deutsche Bank group to a login that a new login replaced.
# The first refresh of the login "historie" asks for a TAN for the full history of "Girokonto". Canceling it brings
# the last 90 days, and the account says that older transactions may be missing.
# The bank directory has two branches of Musterbank, the bank without a FinTS server Neobank Muster
# (99999999), a made-up Sparkasse, the entry of a merged Sparkasse (21099999), and Consorsbank
# (76030080) and DAB BNP Paribas (70120400) with their real FinTS address, so the setup shows the login hint of Consorsbank and none for DAB.
# ING (50010517) has its real FinTS address too, so the setup shows the login hint of ING.
# Frankfurter Sparkasse (50050201) and 1822direkt (50050222) have their real FinTS addresses too, so an IBAN with
# 50050201 shows the note about 1822direkt. The made-up Sparkassen are on a made-up server of the savings banks.
# The made-up Volksbank Musterstadt (99090000) has a FinTS address on a server of Atruvia, so the setup
# shows the hint of the cooperative banks and sends a VR-Kennung in capitals.
# Commerzbank (50040000) and comdirect (20041111) have their real FinTS addresses, so the setup shows their hints and sends
# a login name of 8 digits to Commerzbank with 00 in front. Their login asks for a photoTAN of method 900 with 10 characters
# in the bank parameters, or of method 902.
# Deutsche Bank (37070060), Postbank (10010010), and norisbank (10077777) have their real FinTS addresses, so the setup
# shows their hints and the name "Postbank / FYRST", sends the login name without spaces, and asks for a TAN in capitals.
# PayCenter (70017000) has its real FinTS address, so the search shows it as "PayCenter / VIMpay", and its login asks for a TAN
# of method 911 with 6 characters.
# Musterbank 12030000 has the Bankleitzahl of DKB and shows the hint of DKB, the DKB step for "ohnetan", and the DKB
# message of a card without jobs for "karteohnejobs". Oberbank (70120700) has its real FinTS address on the server of
# Bank-Verlag, so the setup shows its note, and its login asks for the TAN method from "smsTAN" and "TAN-Generator", with
# the Security App that cannot be chosen, and then for the SMS code with the note on the Security App. The login of every
# bank goes to this script.
# The app starts the helper with an empty environment.
PATH=/bin:/usr/bin
read -r cmd
field() { printf '%s\n' "$cmd" | sed -n "s/.*\"$1\":\"\([^\"]*\)\".*/\1/p"; }
day() { date -v-"$1"d +%Y-%m-%d; }
# Reads the next answer of the app into $value, or a change of the TAN method into $method, and ends the run on a cancel.
answer() {
	read -r line || exit 0
	case "$line" in *'"type":"cancel"'*) exit 0 ;; esac
	value=$(printf '%s\n' "$line" | sed -n 's/.*"value":"\([^"]*\)".*/\1/p')
	method=$(printf '%s\n' "$line" | sed -n 's/.*"method":"\([^"]*\)".*/\1/p')
}
pin='{"type":"ask","id":1,"kind":"pin","rules":{"minLength":4,"maxLength":10}}'
blocked='{"type":"failed","code":"3938","text":"Ihr Zugang ist vorläufig gesperrt - Bitte PIN-Sperre aufheben."}'
deactivated='{"type":"failed","kind":"appBlocked","code":"9010","text":"Kundenprodukt wurde vom Benutzer deaktiviert"}'
renew='{"type":"failed","kind":"websiteLogin","code":"9942","text":"Bitte erneuern Sie ihre Authentifizierung. Einfach unter ING.de einloggen."}'

case "$cmd" in
*'"type":"banks"'*)
	echo '{"type":"banks","banks":['\
'{"code":"12030000","name":"Musterbank","city":"Musterstadt","bic":"BYLADEM1001","url":"https://fints.musterbank.example/fints"},'\
'{"code":"12030001","name":"Musterbank","city":"Beispielstadt","url":"https://fints.musterbank.example/fints"},'\
'{"code":"99999999","name":"Neobank Muster","city":"Musterstadt","bic":"NEOMDEM1XXX"},'\
'{"code":"99090000","name":"Volksbank Musterstadt","city":"Musterstadt","bic":"GENODEF1MUS","url":"https://fints2.atruvia.de/cgi-bin/hbciservlet"},'\
'{"code":"40099999","name":"Sparkasse Münsterland Muster","city":"Münster","url":"https://banking-mu1.s-fints-pt-mu.de/fints30"},'\
'{"code":"21099999","name":"Sparkasse Altstadt -alt-","city":"Altstadt","url":"https://banking-mu1.s-fints-pt-mu.de/fints30"},'\
'{"code":"50050201","name":"Frankfurter Sparkasse","city":"Frankfurt am Main","bic":"HELADEF1822","url":"https://banking-hs6.s-fints-pt-hs.de/fints30"},'\
'{"code":"50050222","name":"1822direkt (PIN/TAN)","city":"Frankfurt am Main","bic":"HELADEF1822","url":"https://fints.1822direkt.com/fints/hbci"},'\
'{"code":"37070060","name":"Deutsche Bank","city":"Köln","bic":"DEUTDEDKXXX","url":"https://fints.deutsche-bank.de/"},'\
'{"code":"10010010","name":"Postbank","city":"Berlin","bic":"PBNKDEFF100","url":"https://hbci.postbank.de/banking/hbci.do"},'\
'{"code":"10077777","name":"norisbank GmbH","city":"Berlin","bic":"NORSDE51XXX","url":"https://fints.norisbank.de/"},'\
'{"code":"50010517","name":"ING-DiBa","city":"Frankfurt am Main","bic":"INGDDEFFXXX","url":"https://fints.ing.de/fints/"},'\
'{"code":"70120700","name":"Oberbank","city":"München","bic":"OBKLDEMXXXX","url":"https://www.bv-activebanking.de/hbciTunnel/hbciTransfer.jsp"},'\
'{"code":"70120400","name":"BNP Paribas S.A. Niederlassung Deutschland-Consorsbank","city":"München","bic":"DABBDEMMXXX","url":"https://brokerage-hbci.consorsbank.de/hbci"},'\
'{"code":"76030080","name":"Bnp Paribas S.A. Niederlassung Deutschland - Consorsbank","city":"Nürnberg, Mittelfr","bic":"CSDBDE71XXX","url":"https://brokerage-hbci.consorsbank.de/hbci"},'\
'{"code":"50040000","name":"Commerzbank","city":"Frankfurt am Main","bic":"COBADEFFXXX","url":"https://fints.commerzbank.de/fints"},'\
'{"code":"20041111","name":"comdirect bank AG","city":"Quickborn, Kr Pinneberg","bic":"COBADEHDXXX","url":"https://fints.comdirect.de/fints"},'\
'{"code":"70017000","name":"PayCenter GmbH","city":"Freising","bic":"PAGMDEM1","url":"https://fints.paycenter.de"}]}'
	;;
*'"type":"accounts"'*)
	echo "$pin"
	answer
	case "$cmd" in *'"user":"gesperrt"'*)
		echo "$blocked"
		exit 0
	;;
	*'"user":"deaktiviert"'*)
		echo "$deactivated"
		exit 0
	;;
	*'"user":"erneuern"'*)
		echo "$renew"
		exit 0
	;; esac
	if [ "$value" = 0000 ]; then
		echo '{"type":"ask","id":2,"kind":"pin","rejected":{"code":"9942","text":"PIN falsch. Bitte prüfen Sie Ihre Eingabe."},"rules":{"minLength":4,"maxLength":10}}'
		answer
		exit 0
	fi
	case "$cmd" in *'"user":"setupwartung"'*)
		echo '{"type":"notice","text":"Wegen Wartungsarbeiten ist das Online-Banking bis 5 Uhr nicht erreichbar."}'
		echo '{"type":"failed","code":"9800","text":"Dialog abgebrochen"}'
		exit 0
	;; esac
	photoTAN='{"type":"ask","id":2,"kind":"tan","purpose":"login","prompt":"Bitte scannen Sie die Grafik mit Ihrer photoTAN-App.","maxLength":10,"current":'
	case "$cmd" in
	*'"bankCode":"50040000"'*) echo "$photoTAN"'"900"}' ;;
	*'"bankCode":"20041111"'*) echo "$photoTAN"'"902"}' ;;
	*'"bankCode":"70017000"'*) echo '{"type":"ask","id":2,"kind":"tan","purpose":"login","prompt":"Bitte geben Sie die TAN ein.","maxLength":6,"current":"911"}' ;;
	*'"bankCode":"70120700"'*)
		echo '{"type":"ask","id":2,"kind":"tanMethod","purpose":"login","methods":[{"id":"921","name":"smsTAN","delivery":"sms"},{"id":"972","name":"TAN-Generator"}]}'
		answer
		echo '{"type":"ask","id":3,"kind":"tan","purpose":"login","prompt":"Bitte geben Sie die xTAN aus der SMS ein.","current":"921","methods":[{"id":"921","name":"smsTAN","delivery":"sms"},{"id":"972","name":"TAN-Generator"}]}'
		;;
	*) echo '{"type":"ask","id":2,"kind":"tan","purpose":"login","prompt":"Bitte geben Sie die TAN aus Ihrer pushTAN-App ein.","current":"921","methods":[{"id":"921","name":"pushTAN","delivery":"push"},{"id":"901","name":"mobileTAN","medium":true,"delivery":"sms"}]}' ;;
	esac
	answer
	if [ "$method" = 901 ]; then
		sleep 2
		echo '{"type":"ask","id":3,"kind":"tanMedium","purpose":"login","media":["Handy privat","Handy Firma"]}'
		answer
		sleep 2
		echo '{"type":"ask","id":4,"kind":"tan","purpose":"login","prompt":"Bitte geben Sie die TAN aus der SMS an '"$value"' ein."}'
		answer
	fi
	echo '{"type":"notice","text":"Wartungsarbeiten am 14.11.2026 von 1 bis 5 Uhr."}'
	case "$cmd" in *'"user":"langtext"'*)
		echo '{"type":"accounts","accounts":[{"number":"1234567890","product":"Tagesgeld","kind":"10","owner":"Erika Mustermann","currency":"EUR"}]}'
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;;
	*'"user":"kreditkarte"'*)
		echo '{"type":"accounts","accounts":[{"number":"202051","iban":"DE02120300000000202051","bic":"BYLADEM1001","product":"Girokonto","kind":"1","owner":"Erika Mustermann","currency":"EUR"},{"number":"1234567890123456","product":"Visa Card","kind":"50","owner":"Erika Mustermann","currency":"EUR"}]}'
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;;
	*'"user":"karteohnejobs"'*)
		echo '{"type":"accounts","accounts":[{"number":"1234567890123456","product":"Visa Card","kind":"50","owner":"Erika Mustermann","currency":"EUR"}]}'
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;;
	*'"user":"unterkonten"'*)
		echo '{"type":"accounts","accounts":[{"number":"9","subnumber":"01","product":"Sparkonto","kind":"10","currency":"EUR"},{"number":"9","subnumber":"02","product":"Sparkonto Plus","kind":"10","currency":"EUR"}]}'
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;;
	*'"user":"ohneiban"'*)
		echo '{"type":"accounts","accounts":[{"number":"0000202051","product":"Girokonto","kind":"1","owner":"Erika Mustermann","currency":"EUR"},{"number":"1234567890","product":"Tagesgeld","kind":"10","owner":"Erika Mustermann","currency":"EUR"},{"number":"7654321","product":"Depot","kind":"30","owner":"Erika Mustermann","currency":"EUR"}]}'
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;;
	*'"user":"depot"'* | *'"user":"depotkauf"'*)
		echo '{"type":"accounts","accounts":[{"number":"202051","iban":"DE02120300000000202051","bic":"BYLADEM1001","product":"Girokonto","kind":"1","owner":"Erika Mustermann","currency":"EUR"},{"number":"7654321","product":"Depot","kind":"30","owner":"Erika Mustermann","currency":"EUR"},{"number":"7654325","product":"Leeres Depot","kind":"30","owner":"Erika Mustermann","currency":"EUR"},{"number":"7654324","product":"Fondsdepot","kind":"30","owner":"Erika Mustermann","currency":"EUR"}]}'
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;; esac
	echo '{"type":"accounts","accounts":[{"number":"202051","iban":"DE02120300000000202051","bic":"BYLADEM1001","product":"Girokonto","kind":"1","owner":"Erika Mustermann","currency":"EUR"},{"number":"1234567890","product":"Tagesgeld","kind":"10","owner":"Erika Mustermann","currency":"EUR"},{"number":"4711","product":"Kreditkarte","kind":"50","currency":"EUR"}]}'
	echo '{"type":"state","data":"MA=="}'
	;;
*'"type":"refresh"'*)
	runs=$(field state | base64 -D 2>/dev/null)
	echo "$pin"
	answer
	case "$cmd" in *'"user":"wartung"'*)
		echo '{"type":"notice","text":"Wegen Wartungsarbeiten ist das Online-Banking bis 5 Uhr nicht erreichbar."}'
		echo '{"type":"failed","code":"9800","text":"Dialog abgebrochen"}'
		exit 0
	;;
	*'"user":"gesperrt"'*)
		echo "$blocked"
		exit 0
	;;
	*'"user":"deaktiviert"'*)
		echo "$deactivated"
		exit 0
	;;
	*'"user":"erneuern"'*)
		echo "$renew"
		exit 0
	;;
	*'"user":"ingsperre"'*)
		echo "$renew"
		exit 0
	;;
	*'"user":"ohnetan"'*)
		echo '{"type":"failed","kind":"noTANMethod","code":"9955","text":"Ein-Schritt-TAN-Verfahren nicht zugelassen"}'
		exit 0
	;;
	*'"user":"karteohnejobs"'*)
		# The card allows no job that the helper knows, as a DKB card without the card statement would.
		echo '{"type":"accountFailed","account":"1234567890123456","kind":"noJobs","text":"The FinTS server of the bank offers neither the balance nor the transactions of this account."}'
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;;
	*'"user":"ersetzt"'*)
		echo '{"type":"failed","kind":"loginReplaced","code":"9940","text":"Bitte melden Sie sich im Online-Banking an oder kontaktieren den Support."}'
		exit 0
	;;
	*'"user":"falschetan"'*)
		echo '{"type":"ask","id":2,"kind":"tan","purpose":"login","prompt":"Bitte geben Sie die TAN aus der SMS ein."}'
		answer
		echo '{"type":"failed","code":"9941","text":"TAN ungültig"}'
		exit 0
	;;
	*'"user":"abgelehnt"'*)
		echo '{"type":"ask","id":2,"kind":"approve","purpose":"login","prompt":"Bitte bestätigen Sie die Anmeldung in Ihrer App.","method":"pushTAN"}'
		sleep "${MONETEN_FAKE_APPROVAL_SECONDS:-3}"
		echo '{"type":"withdraw","id":2}'
		echo '{"type":"failed","kind":"approvalDeclined","code":"9941","text":"Freigabe abgelehnt"}'
		exit 0
	;;
	*'"user":"historie"'*)
		# The full history of "Girokonto" needs a TAN for older transactions. A canceled TAN brings the last 90 days.
		giro=$(printf '%s\n' "$cmd" | grep -o '{[^{}]*"id":"DE02120300000000202051"[^{}]*}')
		case "$giro" in
		*'"from":"'*) from="\"$(day 90)\"" ;;
		*)
			echo '{"type":"ask","id":2,"kind":"tan","purpose":"download","prompt":"Bitte geben Sie die TAN für den Abruf der Umsätze ein.","history":true}'
			read -r line || exit 0
			case "$line" in
			*'"type":"cancel"'*) exit 0 ;;
			*'"skip":true'*) from="\"$(day 90)\"" ;;
			*) from=null ;;
			esac
		;;
		esac
		echo "{\"type\":\"result\",\"account\":\"DE02120300000000202051\",\"balance\":{\"amount\":\"2340.15\",\"currency\":\"EUR\",\"date\":\"$(day 0)\"},\"transactions\":{\"from\":$from,\"rows\":[{\"booked\":\"$(day 9)\",\"value\":\"$(day 9)\",\"amount\":\"3200.00\",\"currency\":\"EUR\",\"name\":\"Beispiel GmbH\",\"purpose\":\"Gehalt November\",\"pending\":false}]},\"errors\":[]}"
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;;
	*'"user":"langtext"'*)
		notice=$(i=1; while [ $i -le 100 ]; do printf 'Zeile %s: Neue Bedingungen für das Online-Banking ab 01.01.2027.\\n' $i; i=$((i + 1)); done)
		echo "{\"type\":\"result\",\"account\":\"1234567890\",\"transactions\":{\"from\":\"$(day 90)\",\"rows\":[{\"booked\":\"$(day 6)\",\"value\":\"$(day 6)\",\"amount\":\"500.00\",\"currency\":\"EUR\",\"name\":\"Erika Mustermann\",\"purpose\":\"Sparen\",\"pending\":false}]},\"errors\":[{\"code\":\"9210\",\"text\":\"Saldo nicht verfügbar\"}]}"
		printf '%s\n' "{\"type\":\"notice\",\"text\":\"$notice\"}"
		echo '{"type":"state","data":"MA=="}'
		exit 0
	;; esac
	case "$cmd" in *'"id":"DE02120300000000202051"'* | *'"id":"1234567890"'*) ;; *'"id":"4711"'*)
		echo '{"type":"failed","code":"Erika Mustermann","text":"Dialog abgebrochen"}'
		exit 0
	;; esac
	echo '{"type":"notice","text":"Wartungsarbeiten am 14.11.2026 von 1 bis 5 Uhr."}'
	echo '{"type":"progress","done":0,"of":3}'
	sleep 3
	case "$cmd" in *'"id":"DE02120300000000202051"'*)
		# Without a first day the request asks for the full history, which starts 30 days ago.
		giro=$(printf '%s\n' "$cmd" | grep -o '{[^{}]*"id":"DE02120300000000202051"[^{}]*}')
		case "$giro" in
		*'"from":"'*) from="\"$(day 90)\""; oldest= ;;
		*) from=null; oldest="{\"booked\":\"$(day 30)\",\"value\":\"$(day 30)\",\"amount\":\"-9.90\",\"currency\":\"EUR\",\"name\":\"Musterbank\",\"purpose\":\"Kontoführung\",\"pending\":false}," ;;
		esac
		extra=
		case "$cmd" in *'"user":"neu"'*)
			sign=; [ $(( ${runs:-0} % 2 )) = 1 ] && sign=-
			extra=",{\"booked\":\"$(day 0)\",\"value\":\"$(day 0)\",\"amount\":\"${sign}25.00\",\"currency\":\"EUR\",\"name\":\"Max Mustermann\",\"purpose\":\"Umbuchung ${runs:-0}\",\"pending\":false}"
		;; esac
		echo "{\"type\":\"result\",\"account\":\"DE02120300000000202051\",\"balance\":{\"amount\":\"2340.15\",\"currency\":\"EUR\",\"date\":\"$(day 0)\"},\"transactions\":{\"from\":$from,\"rows\":[$oldest{\"booked\":\"$(day 9)\",\"value\":\"$(day 9)\",\"amount\":\"3200.00\",\"currency\":\"EUR\",\"name\":\"Beispiel GmbH\",\"iban\":\"DE02120300000000202051\",\"purpose\":\"Gehalt November\",\"bookingText\":\"GUTSCHRIFT\",\"pending\":false},{\"booked\":\"$(day 4)\",\"value\":\"$(day 4)\",\"amount\":\"-950.00\",\"currency\":\"EUR\",\"name\":\"Wohnbau Musterstadt eG\",\"purpose\":\"Miete\",\"endToEnd\":\"MIETE-2026-11\",\"bookingText\":\"DAUERAUFTRAG\",\"deviatingParty\":\"Hausverwaltung Beispiel\",\"pending\":false},{\"booked\":\"$(day 1)\",\"value\":\"$(day 1)\",\"amount\":\"-42.50\",\"currency\":\"EUR\",\"name\":\"Tankstelle Beispiel\",\"purpose\":\"Kartenzahlung\",\"pending\":true}$extra]},\"errors\":[]}"
	;; esac
	echo '{"type":"progress","done":1,"of":3}'
	case "$cmd" in *'"id":"1234567890"'*)
		if [ "$runs" = 1 ]; then
			echo '{"type":"accountFailed","account":"1234567890","code":"9010","text":"Zugang vorübergehend gesperrt"}'
		else
			echo "{\"type\":\"result\",\"account\":\"1234567890\",\"balance\":{\"amount\":\"5012.40\",\"currency\":\"EUR\",\"date\":\"$(day 0)\"},\"transactions\":{\"from\":\"$(day 90)\",\"rows\":[{\"booked\":\"$(day 6)\",\"value\":\"$(day 6)\",\"amount\":\"500.00\",\"currency\":\"EUR\",\"name\":\"Erika Mustermann\",\"purpose\":\"Sparen\",\"pending\":false}]},\"errors\":[]}"
		fi
	;; esac
	echo '{"type":"progress","done":2,"of":3}'
	case "$cmd" in *'"id":"1234567890123456"'*)
		echo "{\"type\":\"result\",\"account\":\"1234567890123456\",\"balance\":{\"amount\":\"-1234.56\",\"currency\":\"EUR\",\"date\":\"$(day 1)\"},\"transactions\":{\"from\":\"$(day 90)\",\"rows\":[{\"booked\":\"$(day 3)\",\"value\":\"$(day 4)\",\"amount\":\"-19.90\",\"currency\":\"EUR\",\"name\":\"Streaming Beispiel\",\"purpose\":\"Streaming Beispiel / Musterstadt\",\"bookingText\":\"Kreditkartenzahlung\",\"originalAmount\":\"21.49\",\"originalCurrency\":\"USD\",\"pending\":false}]},\"errors\":[]}"
	;; esac
	case "$cmd" in *'"id":"4711"'*)
		echo "{\"type\":\"result\",\"account\":\"4711\",\"balance\":{\"amount\":\"-120.00\",\"currency\":\"EUR\",\"date\":\"$(day 0)\"},\"errors\":[]}"
	;; esac
	case "$cmd" in *'"id":"7654321"'*)
		units=40; worth=1000.00; paid=20.00
		case "$cmd" in *'"user":"depotkauf"'*) [ $(( ${runs:-0} % 2 )) = 1 ] && { units=45; worth=1125.00; paid=21.00; } ;; esac
		echo '{"type":"result","account":"7654321","balance":{"amount":"8879.16","currency":"EUR","date":"'"$(day 1)"'"},"errors":[],"securities":true,"holdings":['\
'{"name":"Musterwerke AG","isin":"DE0001234567","wkn":"123456","quantity":"'"$units"'","price":{"amount":"25.00","currency":"EUR","day":"'"$(day 1)"'"},"value":{"amount":"'"$worth"'","currency":"EUR"},"purchase":{"amount":"'"$paid"'","currency":"EUR","day":"2024-03-01"},"cfi":"ESVUFR"},'\
'{"name":"Beispiel Welt ETF","isin":"LU0000000002","quantity":"12.3456","price":{"amount":"101.25","currency":"EUR","day":"'"$(day 1)"'"},"value":{"amount":"1249.99","currency":"EUR"},"cfi":"CEOGLS"},'\
'{"name":"MUSTER INC.        DL-,01","isin":"US0000000003","quantity":"15","currency":"USD","price":{"amount":"120.50","currency":"USD","day":"'"$(day 2)"'"},"value":{"amount":"1666.67","currency":"EUR"},"purchase":{"amount":"95.146858","currency":"USD","day":"2023-06-15"},"rate":{"base":"EUR","quoted":"USD","rate":"1.0845"}},'\
'{"name":"Anleihe Musterland 2030","isin":"DE0000000004","quantity":"5000","nominal":true,"currency":"EUR","price":{"amount":"98.5","currency":"%","day":"'"$(day 1)"'"},"value":{"amount":"4925.00","currency":"EUR"},"accrued":{"amount":"37.50","currency":"EUR"},"purchase":{"amount":"97","currency":"%"},"cfi":"DBFTFB"}]}'
	;; esac
	case "$cmd" in *'"id":"7654325"'*)
		echo '{"type":"result","account":"7654325","balance":{"amount":"0","currency":"EUR","date":"'"$(day 0)"'"},"errors":[],"securities":true,"holdings":[]}'
	;; esac
	case "$cmd" in *'"id":"7654324"'*)
		echo '{"type":"accountFailed","account":"7654324","kind":"unsupported","text":"Moneten can'"'"'t read this securities account at this bank yet."}'
	;; esac
	echo "{\"type\":\"state\",\"data\":\"$(printf '%s' $(( ${runs:-0} + 1 )) | base64)\"}"
	;;
esac
