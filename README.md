# EventPass (offline)

Event guest list, manual payment approval, QR tickets (PDF) and entry scanning. Everything runs on the phone: no Firebase, no internet, no accounts.

## Build the APK with GitHub
```
git init -b main
git add .
git commit -m "EventPass offline"
gh repo create EventPassOffline --private --source=. --push
gh workflow run "Build APK"
gh run watch
gh run download -n EventPass-debug-apk
```
Install `app-debug.apk` on your phone (allow "install unknown apps").

## Using it
1. Open the app, create a PIN.
2. More > Event settings: name, date, venue, prices like `General=500` and `VIP=1000`, optional logo > Save.
3. Guests > + Add guest: name, contact number, parent contact, emergency number, address, age, pass category, passes, notes. A unique QR ticket (image + PDF) is created the moment you save. Or use More > Import guests from CSV.
4. On the guest screen tap WhatsApp / Instagram / Share to send the ticket image to anyone. Cancel, refund or regenerate a ticket from the same screen.
5. At the entrance use the Scan tab. Green = allowed, amber = already used, red = invalid or unpaid. Manual lookup works with the EP-/TK- ID.

## Important
- Data lives only on this phone. If you uninstall the app or clear its data, it's gone. Export a CSV from Stats regularly.
- Scanning checks the database on this phone, so scan with the same phone that approved the tickets.
- Forgot the PIN? The only fix is clearing app data (which erases the guests).
- QR codes hold a random 256-bit token; only its hash is stored. Redemption is a single database transaction, so a ticket can't be used more times than its passes.
