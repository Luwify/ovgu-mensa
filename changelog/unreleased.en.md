Changed:
- The card screen has its colours back: the balance sits in a card in the colour scheme's accent, the amount in strong text. An older value is marked with "Last known" and the time ("As of today 14:54") instead of being greyed out; after a scan the label disappears and the amount lights up briefly. "Statistics" is a button in the accent colour, with open questions shown as a number on it.
- Top-ups in the "Spending and top-ups" chart now have a light fill instead of only an outline, in the legend too. They are easier to see and still distinct from the solid spending bars, in every colour scheme and with "High contrast".
- The app asks for fewer permissions: library parts it never uses (including wake lock and foreground service) are removed. Notifications, reminders and updates work as before.

Fixed:
- On Android 17 the balance popup no longer opened when the card was held to the phone with the app closed: the system no longer passed the card to the app. The popup appears again.
- From Android 16 the system asks once whether Mensa MD may be opened via NFC ("Allow apps to read NFC tags"). While that is off, the card screen explains the popup and "Turn on" goes straight to the "Launch via NFC" setting; "No thanks" hides the hint. Settings > "Card" shows whether the popup is on, with a way to the setting.
