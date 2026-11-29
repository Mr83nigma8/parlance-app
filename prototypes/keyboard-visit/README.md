# Keyboard visit-mode prototype

A throwaway test app that answers one question before the real X Keyboard is built: can Parlance pop in to insert a reply and then hand the user straight back to their usual keyboard, smoothly, on real phones?

- Three fixed **sample** replies, not AI. The app has no internet permission and never logs or stores anything typed.
- Tapping a reply inserts it, then switches back to the previous keyboard (or shows the keyboard picker if Android can't switch back).
- In password, one-time-code and "don't learn" fields it shows "Not available in this field" and inserts nothing.
- Package `app.parlance.prototype.keyboard`, signed with the test key, so it installs next to the main app.

## Test script for the owner

1. On your phone, open the [prototype-keyboard-latest release](https://github.com/Mr83nigma8/parlance-app/releases/tag/prototype-keyboard-latest), tap **Parlance-Keyboard-Test.apk** and install it.
2. Open **Parlance Keyboard Test**, tap **Open keyboard settings** and turn the keyboard on (Android shows its standard warning for any keyboard).
3. In the app's **Try it here** box, switch to the test keyboard (the **Switch keyboard** button, or your keyboard's globe or switch key), tap a sample reply, and check your usual keyboard comes straight back.
4. Repeat in a real messaging app (Messages or WhatsApp, for example), then try the app's password box.
5. Send Claude: your phone model and Android version; whether the text appeared; whether your keyboard came back on its own or the picker appeared; anything that looked wrong, felt slow or was hidden behind the navigation bar.

Delete the app when you're done; it isn't part of the product.
